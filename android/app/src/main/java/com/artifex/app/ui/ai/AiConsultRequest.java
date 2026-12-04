package com.artifex.app.ui.ai;

public class AiConsultRequest {
    private long budget;
    private String usage;
    private String note;

    public AiConsultRequest(long budget, String usage, String note) {
        this.budget = budget;
        this.usage = usage;
        this.note = note;
    }

    public long getBudget() {
        return budget;
    }

    public String getUsage() {
        return usage;
    }

    public String getNote() {
        return note;
    }
}
