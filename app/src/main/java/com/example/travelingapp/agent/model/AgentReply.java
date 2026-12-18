package com.example.travelingapp.agent.model;

import java.util.ArrayList;

/** Câu trả lời của trợ lý AI từ server (POST /agent/chat). */
public final class AgentReply {

    /** Nút gợi ý nhanh: label là chữ hiện trên nút, actionType là loại hành động. */
    public static final class Shortcut {
        public final String label;
        public final String actionType;

        public Shortcut(String label, String actionType) {
            this.label = label;
            this.actionType = actionType;
        }
    }

    public final String text;
    public final ArrayList<ActionCard> cards = new ArrayList<>();
    public final ArrayList<Shortcut> shortcuts = new ArrayList<>();
    public final String errorType;       // rỗng nếu không lỗi
    public final String retryPrompt;     // câu hỏi để bấm "Thử lại"

    public AgentReply(String text, String errorType, String retryPrompt) {
        this.text = text != null ? text : "";
        this.errorType = errorType != null ? errorType : "";
        this.retryPrompt = retryPrompt != null ? retryPrompt : "";
    }

    public boolean isError() {
        return !errorType.isEmpty();
    }
}
