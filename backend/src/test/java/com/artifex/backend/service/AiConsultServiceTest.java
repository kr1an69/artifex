package com.artifex.backend.service;

import com.artifex.backend.dto.request.AiConsultRequest;
import com.artifex.backend.dto.response.AiConsultResponse;
import com.artifex.backend.entity.Category;
import com.artifex.backend.entity.Product;
import com.artifex.backend.repository.ProductRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Unit test cho AiConsultService (Trợ lý ảo Google Gemini Build PC).
 */
class AiConsultServiceTest {

    private ProductRepository productRepository;
    private ObjectMapper objectMapper;
    private List<Product> sampleCatalog;

    @BeforeEach
    void setup() {
        productRepository = mock(ProductRepository.class);
        objectMapper = new ObjectMapper();

        Category cpu = Category.builder().id(1L).name("CPU").build();
        Category gpu = Category.builder().id(2L).name("GPU").build();
        Category ram = Category.builder().id(3L).name("RAM").build();
        Category ssd = Category.builder().id(4L).name("SSD").build();
        Category mb = Category.builder().id(5L).name("Mainboard").build();
        Category psu = Category.builder().id(7L).name("PSU").build();

        sampleCatalog = List.of(
                Product.builder().id(1L).name("Intel Core i5-13600K").price(new BigDecimal("7890000")).stock(10).category(cpu).imageUrl("https://img/1").build(),
                Product.builder().id(2L).name("AMD Ryzen 7 7800X3D").price(new BigDecimal("10490000")).stock(10).category(cpu).imageUrl("https://img/2").build(),
                Product.builder().id(5L).name("ASUS Dual GeForce RTX 4060 Ti 8GB").price(new BigDecimal("10590000")).stock(10).category(gpu).imageUrl("https://img/5").build(),
                Product.builder().id(7L).name("Corsair Vengeance RGB DDR5 32GB").price(new BigDecimal("3190000")).stock(10).category(ram).imageUrl("https://img/7").build(),
                Product.builder().id(10L).name("Kingston NV2 1TB NVMe").price(new BigDecimal("1490000")).stock(10).category(ssd).imageUrl("https://img/10").build(),
                Product.builder().id(11L).name("ASUS ROG STRIX B760-F GAMING WIFI").price(new BigDecimal("5490000")).stock(10).category(mb).imageUrl("https://img/11").build(),
                Product.builder().id(12L).name("MSI MAG B650 TOMAHAWK WIFI").price(new BigDecimal("5190000")).stock(10).category(mb).imageUrl("https://img/12").build(),
                Product.builder().id(14L).name("Corsair RM850e 850W").price(new BigDecimal("3190000")).stock(10).category(psu).imageUrl("https://img/14").build()
        );
        when(productRepository.findAll()).thenReturn(sampleCatalog);
    }

    @Test
    void consultBuildParsesGeminiJsonAndIgnoresUnknownProductIds() {
        AiConsultService service = new AiConsultService(
                productRepository, objectMapper, "test-api-key", "gemini-3.5-flash-lite", "gemini-2.5-flash"
        ) {
            @Override
            protected String callGeminiApi(String model, String prompt) {
                return """
                        ```json
                        {
                          "title": "PC Gaming 2K Tối Ưu",
                          "summary": "Combo i5-13600K + RTX 4060 Ti chiến mượt mọi game eSports và AAA.",
                          "compatibilityNote": "Socket LGA1700 tương thích chuẩn B760.",
                          "recommendedProductIds": [1, 11, 5, 999]
                        }
                        ```
                        """;
            }
        };

        AiConsultResponse response = service.consultBuild(
                AiConsultRequest.builder().budget(25_000_000L).usage("Gaming").note("Ưu tiên Intel").build()
        );

        assertEquals("GEMINI", response.getSource());
        assertEquals("gemini-3.5-flash-lite", response.getModelUsed());
        assertEquals("PC Gaming 2K Tối Ưu", response.getTitle());
        assertNull(response.getFallbackReason());
        assertEquals(3, response.getRecommendedProducts().size());
        assertEquals(new BigDecimal("23970000"), response.getTotalPrice());
        assertTrue(response.isWithinBudget());
    }

    @Test
    void consultBuildRetriesFallbackModelWhenPrimaryFails() {
        AtomicInteger attempts = new AtomicInteger(0);
        AiConsultService service = new AiConsultService(
                productRepository, objectMapper, "test-api-key", "gemini-3.5-flash-lite", "gemini-2.5-flash"
        ) {
            @Override
            protected String callGeminiApi(String model, String prompt) {
                attempts.incrementAndGet();
                if ("gemini-3.5-flash-lite".equals(model)) {
                    throw new IllegalStateException("HTTP 404 từ Gemini");
                }
                return """
                        {
                          "title": "Combo AMD AM5 Gaming",
                          "summary": "Hiệu năng game đỉnh với Ryzen 7 7800X3D.",
                          "compatibilityNote": "Chuẩn AM5 + DDR5 tương thích hoàn toàn.",
                          "recommendedProductIds": [2, 12, 7]
                        }
                        """;
            }
        };

        AiConsultResponse response = service.consultBuild(
                AiConsultRequest.builder().budget(25_000_000L).usage("Gaming").note("Thích AMD").build()
        );

        assertEquals(2, attempts.get());
        assertEquals("GEMINI", response.getSource());
        assertEquals("gemini-2.5-flash", response.getModelUsed());
        assertEquals(3, response.getRecommendedProducts().size());
    }

    @Test
    void consultBuildUsesLocalFallbackWhenApiKeyMissing() {
        AiConsultService service = new AiConsultService(
                productRepository, objectMapper, "", "gemini-3.5-flash-lite", "gemini-2.5-flash"
        );

        AiConsultResponse response = service.consultBuild(
                AiConsultRequest.builder().budget(30_000_000L).usage("Gaming").note("Ưu tiên AMD").build()
        );

        assertEquals("FALLBACK", response.getSource());
        assertEquals("local-rule-engine", response.getModelUsed());
        assertNotNull(response.getFallbackReason());
        assertFalse(response.getRecommendedProducts().isEmpty());
        // Kiểm tra bộ fallback chọn đúng CPU AMD đi với Mainboard B650 AM5
        assertTrue(response.getRecommendedProducts().stream().anyMatch(p -> p.getId().equals(2L)));
        assertTrue(response.getRecommendedProducts().stream().anyMatch(p -> p.getId().equals(12L)));
    }

    @Test
    void consultBuildFallsBackSafelyWhenAllGeminiModelsFail() {
        AiConsultService service = new AiConsultService(
                productRepository, objectMapper, "test-api-key", "gemini-3.5-flash-lite", "gemini-2.5-flash"
        ) {
            @Override
            protected String callGeminiApi(String model, String prompt) {
                throw new IllegalStateException("HTTP 429 Too Many Requests");
            }
        };

        AiConsultResponse response = service.consultBuild(
                AiConsultRequest.builder().budget(25_000_000L).usage("Đồ họa").build()
        );

        assertEquals("FALLBACK", response.getSource());
        assertNotNull(response.getFallbackReason());
        assertTrue(response.getFallbackReason().contains("429"));
        assertFalse(response.getRecommendedProducts().isEmpty());
    }
}
