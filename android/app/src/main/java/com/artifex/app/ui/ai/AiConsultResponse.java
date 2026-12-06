package com.artifex.app.ui.ai;

import java.util.List;

public class AiConsultResponse {
    private String source;
    private String modelUsed;
    private String title;
    private String summary;
    private String compatibilityNote;
    private long budget;
    private double totalPrice;
    private boolean withinBudget;
    private String fallbackReason;
    private List<RecommendedProductItem> recommendedProducts;

    public String getSource() {
        return source;
    }

    public String getModelUsed() {
        return modelUsed;
    }

    public String getTitle() {
        return title;
    }

    public String getSummary() {
        return summary;
    }

    public String getCompatibilityNote() {
        return compatibilityNote;
    }

    public long getBudget() {
        return budget;
    }

    public double getTotalPrice() {
        return totalPrice;
    }

    public boolean isWithinBudget() {
        return withinBudget;
    }

    public String getFallbackReason() {
        return fallbackReason;
    }

    public List<RecommendedProductItem> getRecommendedProducts() {
        return recommendedProducts;
    }

    public static class RecommendedProductItem {
        private long id;
        private String name;
        private String categoryName;
        private double price;
        private int stock;
        private String imageUrl;
        private String description;

        public long getId() {
            return id;
        }

        public String getName() {
            return name;
        }

        public String getCategoryName() {
            return categoryName;
        }

        public double getPrice() {
            return price;
        }

        public int getStock() {
            return stock;
        }

        public String getImageUrl() {
            return imageUrl;
        }

        public String getDescription() {
            return description;
        }
    }
}
