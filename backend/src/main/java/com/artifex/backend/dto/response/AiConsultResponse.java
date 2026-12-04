package com.artifex.backend.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AiConsultResponse {
    /** "GEMINI" - Google Gemini API, "FALLBACK" - local database recommendation */
    private String source;
    /** model Gemini (or "local-rule-engine" when fallback) */
    private String modelUsed;
    private String title;
    private String summary;
    /** Notes check độ tương thích phần cứng (Socket, RAM, PSU...) */
    private String compatibilityNote;
    private Long budget;
    private BigDecimal totalPrice;
    private boolean withinBudget;
    /** fallback reason for debug */
    private String fallbackReason;
    private List<RecommendedProductItem> recommendedProducts;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class RecommendedProductItem {
        private Long id;
        private String name;
        private String categoryName;
        private BigDecimal price;
        private Integer stock;
        private String imageUrl;
        private String description;
    }
}
