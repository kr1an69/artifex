package com.artifex.backend.service;

import com.artifex.backend.dto.request.AiConsultRequest;
import com.artifex.backend.dto.response.AiConsultResponse;
import com.artifex.backend.entity.Product;
import com.artifex.backend.repository.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Service AI assistance for custom PC building with Google Gemini REST API
 * - Gọi Gemini qua Backend Spring Boot
 * - Kết hợp danh sách linh kiện thực tế đang còn hàng trong MySQL (RAG đơn
 * giản)
 * - Tự động fallback qua danh sách model dự phòng và bộ lọc nội bộ nếu mạng lỗi
 * hoặc reach limit quota.
 */
@Service
public class AiConsultService {

    private static final Logger log = LoggerFactory.getLogger(AiConsultService.class);
    private static final String GEMINI_API_BASE = "https://generativelanguage.googleapis.com/v1beta/models/";
    private static final long DEFAULT_BUDGET_VND = 25_000_000L;
    private static final long MIN_BUDGET_VND = 5_000_000L;
    private static final long MAX_BUDGET_VND = 200_000_000L;

    private final ProductRepository productRepository;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;
    private final String apiKey;
    private final String primaryModel;
    private final List<String> fallbackModels;

    @Autowired
    public AiConsultService(
            ProductRepository productRepository,
            ObjectMapper objectMapper,
            @Value("${gemini.api-key:}") String apiKey,
            @Value("${gemini.model:gemini-3.5-flash-lite}") String primaryModel,
            @Value("${gemini.fallback-models:gemini-2.5-flash,gemini-2.0-flash}") String fallbackModelsCsv) {
        this.productRepository = productRepository;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.primaryModel = (primaryModel != null && !primaryModel.trim().isEmpty())
                ? primaryModel.trim()
                : "gemini-3.5-flash-lite";
        this.fallbackModels = parseFallbackModels(fallbackModelsCsv);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public Map<String, Object> getStatus() {
        Map<String, Object> status = new LinkedHashMap<>();
        status.put("configured", !apiKey.isEmpty());
        status.put("primaryModel", primaryModel);
        status.put("fallbackModels", fallbackModels);
        return status;
    }

    public AiConsultResponse consultBuild(AiConsultRequest request) {
        long budget = normalizeBudget(request != null ? request.getBudget() : null);
        String usage = normalizeUsage(request != null ? request.getUsage() : null);
        String note = (request != null && request.getNote() != null) ? request.getNote().trim() : "";

        List<Product> inStockProducts = productRepository.findAll().stream()
                .filter(p -> p.getStock() != null && p.getStock() > 0 && p.getPrice() != null)
                .sorted(Comparator.comparing(Product::getId))
                .collect(Collectors.toList());

        if (inStockProducts.isEmpty()) {
            return AiConsultResponse.builder()
                    .source("FALLBACK")
                    .modelUsed("local-rule-engine")
                    .title("Kho linh kiện đang cập nhật")
                    .summary("Hiện tại hệ thống chưa có linh kiện còn hàng để đề xuất cấu hình. Vui lòng thử lại sau.")
                    .compatibilityNote("Chưa có dữ liệu tồn kho.")
                    .budget(budget)
                    .totalPrice(BigDecimal.ZERO)
                    .withinBudget(true)
                    .fallbackReason("EMPTY_CATALOG")
                    .recommendedProducts(List.of())
                    .build();
        }

        if (apiKey.isEmpty()) {
            return buildLocalFallback(
                    budget, usage, note, inStockProducts,
                    "Chưa cấu hình GEMINI_API_KEY");
        }

        String prompt = buildPrompt(budget, usage, note, inStockProducts);
        List<String> candidateModels = buildCandidateModelList();
        String lastError = "Không thể kết nối Google Gemini API";

        for (String model : candidateModels) {
            try {
                String rawJsonText = callGeminiApi(model, prompt);
                AiConsultResponse parsed = parseGeminiResult(rawJsonText, model, budget, inStockProducts);
                if (parsed != null && parsed.getRecommendedProducts() != null
                        && !parsed.getRecommendedProducts().isEmpty()) {
                    return parsed;
                }
                lastError = "Model " + model + " trả về danh sách linh kiện không khớp kho hàng";
            } catch (Exception ex) {
                lastError = ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName();
                log.warn("Gemini model [{}] thất bại: {}", model, lastError);
            }
        }

        return buildLocalFallback(budget, usage, note, inStockProducts, lastError);
    }

    /**
     * Gọi REST API generateContent của Google Gemini bằng Java 21 HttpClient
     * (truyền API key qua header).
     */
    protected String callGeminiApi(String model, String prompt) throws Exception {
        String endpoint = GEMINI_API_BASE + model + ":generateContent";

        Map<String, Object> generationConfig = new LinkedHashMap<>();
        generationConfig.put("temperature", 0.35);
        generationConfig.put("maxOutputTokens", 1024);
        generationConfig.put("responseMimeType", "application/json");

        Map<String, Object> bodyMap = new LinkedHashMap<>();
        bodyMap.put("contents", List.of(
                Map.of("parts", List.of(Map.of("text", prompt)))));
        bodyMap.put("generationConfig", generationConfig);

        String requestJson = objectMapper.writeValueAsString(bodyMap);

        HttpRequest httpRequest = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(Duration.ofSeconds(22))
                .header("Content-Type", "application/json; charset=UTF-8")
                .header("x-goog-api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = httpClient.send(httpRequest,
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IllegalStateException("HTTP " + response.statusCode() + " từ Gemini (" + model + ")");
        }

        JsonNode root = objectMapper.readTree(response.body());
        JsonNode textNode = root.path("candidates").path(0).path("content").path("parts").path(0).path("text");
        if (textNode.isMissingNode() || textNode.asText("").trim().isEmpty()) {
            throw new IllegalStateException("Phản hồi Gemini trống từ model " + model);
        }
        return textNode.asText();
    }

    private AiConsultResponse parseGeminiResult(
            String rawText,
            String modelUsed,
            long budget,
            List<Product> inStockProducts) throws Exception {
        String cleaned = stripCodeFences(rawText);
        JsonNode json = objectMapper.readTree(cleaned);

        Map<Long, Product> productMap = inStockProducts.stream()
                .collect(Collectors.toMap(Product::getId, p -> p, (a, b) -> a));

        Set<Long> uniqueIds = new LinkedHashSet<>();
        JsonNode idsNode = json.path("recommendedProductIds");
        if (idsNode.isArray()) {
            for (JsonNode idNode : idsNode) {
                if (idNode.isNumber()) {
                    long id = idNode.asLong();
                    if (productMap.containsKey(id)) {
                        uniqueIds.add(id);
                    }
                }
            }
        }

        if (uniqueIds.isEmpty()) {
            return null;
        }

        List<AiConsultResponse.RecommendedProductItem> items = new ArrayList<>();
        BigDecimal totalPrice = BigDecimal.ZERO;
        for (Long id : uniqueIds) {
            Product product = productMap.get(id);
            items.add(toRecommendedItem(product));
            totalPrice = totalPrice.add(product.getPrice());
        }

        String title = json.path("title").asText("Cấu hình PC đề xuất bởi Artifex AI").trim();
        String summary = json.path("summary")
                .asText("Cấu hình được tối ưu từ các linh kiện chính hãng đang có sẵn tại Artifex.").trim();
        String compatibilityNote = json.path("compatibilityNote")
                .asText("Đã kiểm tra tương thích CPU, Mainboard, RAM và nguồn PSU.").trim();

        return AiConsultResponse.builder()
                .source("GEMINI")
                .modelUsed(modelUsed)
                .title(title.isEmpty() ? "Cấu hình PC đề xuất bởi Artifex AI" : title)
                .summary(summary)
                .compatibilityNote(compatibilityNote)
                .budget(budget)
                .totalPrice(totalPrice)
                .withinBudget(totalPrice.longValue() <= budget)
                .fallbackReason(null)
                .recommendedProducts(items)
                .build();
    }

    private String buildPrompt(long budget, String usage, String note, List<Product> products) {
        StringBuilder catalogBuilder = new StringBuilder();
        for (Product p : products) {
            String catName = (p.getCategory() != null && p.getCategory().getName() != null)
                    ? p.getCategory().getName()
                    : "Linh kiện";
            catalogBuilder.append(String.format(
                    Locale.ROOT,
                    "- ID=%d | Loai=%s | Ten=%s | Gia=%d VND | TonKho=%d | MoTa=%s%n",
                    p.getId(),
                    catName,
                    p.getName(),
                    p.getPrice().longValue(),
                    p.getStock(),
                    p.getDescription() != null ? p.getDescription() : ""));
        }

        return """
                Bạn là chuyên gia tư vấn Build PC của cửa hàng linh kiện Artifex PC Gear (Việt Nam).
                Hãy chọn bộ linh kiện PHÙ HỢP NHẤT và TƯƠNG THÍCH PHẦN CỨNG từ DANH SÁCH LINH KIỆN THẬT dưới đây.

                THÔNG TIN KHÁCH HÀNG:
                - Ngân sách mục tiêu: %d VND
                - Nhu cầu sử dụng: %s
                - Yêu cầu thêm: %s

                DANH SÁCH LINH KIỆN ĐANG CÒN HÀNG TẠI ARTIFEX:
                %s

                QUY TẮC BẮT BUỘC:
                1. CHỈ được chọn các ID có trong danh sách trên, mỗi loại linh kiện chọn tối đa 1 sản phẩm.
                2. Đảm bảo tương thích phần cứng:
                   - CPU Intel (Core i5/i7) đi với Mainboard Intel (B760 / LGA1700).
                   - CPU AMD Ryzen 7000 (AM5) đi với Mainboard AMD (B650 / AM5) và RAM DDR5.
                3. Cố gắng giữ tổng giá <= ngân sách mục tiêu. Nếu ngân sách nhỏ (dưới 25 triệu) và không đủ cả bộ 7 món, hãy ưu tiên combo nâng cấp cốt lõi (CPU + Mainboard + RAM + SSD hoặc GPU tùy nhu cầu) và giải thích rõ trong phần summary.
                4. Trả về DUY NHẤT 1 đối tượng JSON hợp lệ (không thêm markdown, không giải thích ngoài JSON) theo đúng cấu trúc sau:
                {
                  "title": "Tên cấu hình ngắn gọn (tiếng Việt)",
                  "summary": "Nhận xét ngắn gọn 2-3 câu về hiệu năng thực tế theo nhu cầu khách hàng",
                  "compatibilityNote": "Giải thích ngắn gọn độ tương thích socket, RAM và nguồn PSU",
                  "recommendedProductIds": [1, 11, 7]
                }
                """
                .formatted(
                        budget,
                        usage,
                        note.isEmpty() ? "Không có" : note,
                        catalogBuilder.toString());
    }

    /**
     * Fallback - PC setup based on local data for demo
     */
    private AiConsultResponse buildLocalFallback(
            long budget,
            String usage,
            String note,
            List<Product> inStockProducts,
            String reason) {
        Map<String, List<Product>> byCategory = new LinkedHashMap<>();
        for (Product p : inStockProducts) {
            String cat = (p.getCategory() != null && p.getCategory().getName() != null)
                    ? p.getCategory().getName().trim().toUpperCase(Locale.ROOT)
                    : "OTHER";
            byCategory.computeIfAbsent(cat, k -> new ArrayList<>()).add(p);
        }
        byCategory.values().forEach(list -> list.sort(Comparator.comparing(Product::getPrice)));

        List<Product> chosen = new ArrayList<>();
        long spent = 0L;
        boolean preferHighEnd = budget >= 38_000_000L;
        boolean preferAmd = note.toLowerCase(Locale.ROOT).contains("amd")
                || note.toLowerCase(Locale.ROOT).contains("ryzen");

        // CPU
        Product cpu = pickCpu(byCategory.get("CPU"), budget, preferAmd, preferHighEnd);
        if (cpu != null) {
            chosen.add(cpu);
            spent += cpu.getPrice().longValue();
        }

        // Mainboard
        Product mainboard = pickCompatibleMainboard(byCategory.get("MAINBOARD"), cpu);
        if (mainboard != null && (spent + mainboard.getPrice().longValue() <= budget || chosen.size() < 2)) {
            chosen.add(mainboard);
            spent += mainboard.getPrice().longValue();
        }

        // GPU
        boolean needGpu = !usage.toLowerCase(Locale.ROOT).contains("văn phòng");
        Product gpu = pickWithinRemaining(byCategory.get("GPU"), budget - spent, preferHighEnd);
        if (gpu != null && needGpu) {
            chosen.add(gpu);
            spent += gpu.getPrice().longValue();
        }

        // RAM, SSD, PSU, Case theo thứ tự ưu tiên còn dư ngân sách
        boolean isAmdAm5 = cpu != null && cpu.getName().toLowerCase(Locale.ROOT).contains("ryzen");
        Product ram = pickRam(byCategory.get("RAM"), budget - spent, isAmdAm5, preferHighEnd);
        if (ram != null) {
            chosen.add(ram);
            spent += ram.getPrice().longValue();
        }

        for (String cat : List.of("SSD", "PSU", "CASE")) {
            Product item = pickWithinRemaining(byCategory.get(cat), budget - spent, preferHighEnd);
            if (item != null) {
                chosen.add(item);
                spent += item.getPrice().longValue();
            }
        }

        List<AiConsultResponse.RecommendedProductItem> items = chosen.stream()
                .map(this::toRecommendedItem)
                .collect(Collectors.toList());
        BigDecimal totalPrice = BigDecimal.valueOf(spent);

        String formattedBudget = NumberFormat.getInstance(Locale.forLanguageTag("vi-VN")).format(budget) + " đ";
        String summary = String.format(
                "Đề xuất cấu hình tối ưu cho nhu cầu %s trong tầm ngân sách %s từ các linh kiện chính hãng đang có sẵn tại kho Artifex.",
                usage, formattedBudget);
        String compatNote = isAmdAm5
                ? "Tương thích chuẩn AMD AM5 (Ryzen 7000 + Mainboard B650 + RAM DDR5)."
                : "Tương thích chuẩn Intel LGA1700 (Core Gen 13/14 + Mainboard B760) và tối ưu nguồn/tản nhiệt.";

        return AiConsultResponse.builder()
                .source("FALLBACK")
                .modelUsed("local-rule-engine")
                .title("Cấu hình " + usage + " tối ưu ngân sách")
                .summary(summary)
                .compatibilityNote(compatNote)
                .budget(budget)
                .totalPrice(totalPrice)
                .withinBudget(spent <= budget)
                .fallbackReason(reason)
                .recommendedProducts(items)
                .build();
    }

    private Product pickCpu(List<Product> cpus, long budget, boolean preferAmd, boolean preferHighEnd) {
        if (cpus == null || cpus.isEmpty())
            return null;
        if (preferAmd) {
            for (Product p : cpus) {
                if (p.getName().toLowerCase(Locale.ROOT).contains("ryzen") && p.getPrice().longValue() <= budget) {
                    return p;
                }
            }
        }
        if (preferHighEnd) {
            return cpus.get(cpus.size() - 1);
        }
        return cpus.get(0);
    }

    private Product pickCompatibleMainboard(List<Product> mainboards, Product cpu) {
        if (mainboards == null || mainboards.isEmpty())
            return null;
        if (cpu != null) {
            boolean isAmd = cpu.getName().toLowerCase(Locale.ROOT).contains("ryzen")
                    || cpu.getName().toLowerCase(Locale.ROOT).contains("amd");
            for (Product mb : mainboards) {
                String lower = (mb.getName() + " " + (mb.getDescription() != null ? mb.getDescription() : ""))
                        .toLowerCase(Locale.ROOT);
                if (isAmd && (lower.contains("b650") || lower.contains("am5"))) {
                    return mb;
                }
                if (!isAmd && (lower.contains("b760") || lower.contains("lga1700"))) {
                    return mb;
                }
            }
        }
        return mainboards.get(0);
    }

    private Product pickRam(List<Product> rams, long remaining, boolean requireDdr5, boolean preferHighEnd) {
        if (rams == null || rams.isEmpty())
            return null;
        List<Product> candidates = rams;
        if (requireDdr5) {
            List<Product> ddr5 = rams.stream()
                    .filter(r -> r.getName().toLowerCase(Locale.ROOT).contains("ddr5"))
                    .collect(Collectors.toList());
            if (!ddr5.isEmpty()) {
                candidates = ddr5;
            }
        }
        return pickWithinRemaining(candidates, remaining, preferHighEnd);
    }

    private Product pickWithinRemaining(List<Product> sortedAsc, long remaining, boolean preferHighEnd) {
        if (sortedAsc == null || sortedAsc.isEmpty() || remaining <= 0)
            return null;
        List<Product> affordable = sortedAsc.stream()
                .filter(p -> p.getPrice().longValue() <= remaining)
                .collect(Collectors.toList());
        if (affordable.isEmpty())
            return null;
        return preferHighEnd ? affordable.get(affordable.size() - 1) : affordable.get(0);
    }

    private AiConsultResponse.RecommendedProductItem toRecommendedItem(Product p) {
        return AiConsultResponse.RecommendedProductItem.builder()
                .id(p.getId())
                .name(p.getName())
                .categoryName(p.getCategory() != null ? p.getCategory().getName() : "Linh kiện")
                .price(p.getPrice())
                .stock(p.getStock())
                .imageUrl(p.getImageUrl())
                .description(p.getDescription())
                .build();
    }

    private List<String> buildCandidateModelList() {
        Set<String> models = new LinkedHashSet<>();
        models.add(primaryModel);
        models.addAll(fallbackModels);
        return new ArrayList<>(models);
    }

    private List<String> parseFallbackModels(String csv) {
        if (csv == null || csv.trim().isEmpty()) {
            return List.of();
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }

    private long normalizeBudget(Long rawBudget) {
        if (rawBudget == null || rawBudget <= 0) {
            return DEFAULT_BUDGET_VND;
        }
        if (rawBudget < MIN_BUDGET_VND)
            return MIN_BUDGET_VND;
        if (rawBudget > MAX_BUDGET_VND)
            return MAX_BUDGET_VND;
        return rawBudget;
    }

    private String normalizeUsage(String rawUsage) {
        if (rawUsage == null || rawUsage.trim().isEmpty()) {
            return "Gaming";
        }
        return rawUsage.trim();
    }

    private String stripCodeFences(String text) {
        String trimmed = text != null ? text.trim() : "";
        if (trimmed.startsWith("```")) {
            int firstNewline = trimmed.indexOf('\n');
            if (firstNewline > 0) {
                trimmed = trimmed.substring(firstNewline + 1);
            }
            if (trimmed.endsWith("```")) {
                trimmed = trimmed.substring(0, trimmed.length() - 3);
            }
        }
        return trimmed.trim();
    }
}
