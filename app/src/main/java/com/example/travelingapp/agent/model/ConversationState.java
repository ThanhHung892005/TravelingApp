package com.example.travelingapp.agent.model;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/**
 * Short-term in-memory session state for AgentChatActivity.
 * Keeps a bounded sliding window (6-10 messages, default 8), pending disambiguation state,
 * hydrated structured user facts, and durable preference memories.
 * Automatically resets whenever userId changes or clear() is called.
 */
public final class ConversationState {

    public static final int MIN_WINDOW = 6;
    public static final int DEFAULT_WINDOW = 8;
    public static final int MAX_WINDOW = 10;

    public enum Sender {
        USER,
        ASSISTANT,
        SYSTEM
    }

    public static final class TurnMessage {
        public final Sender sender;
        public final String text;
        public final ActionCard actionCard;
        public final long timestampMs;

        public TurnMessage(Sender sender, String text, ActionCard actionCard, long timestampMs) {
            this.sender = sender;
            this.text = text != null ? text : "";
            this.actionCard = actionCard;
            this.timestampMs = timestampMs;
        }
    }

    private final int maxMessages;
    private final Deque<TurnMessage> messages = new ArrayDeque<>();
    private final List<OrderSummary> pendingDisambiguationOrders = new ArrayList<>();
    private final List<UserMemoryFact> memoryFacts = new ArrayList<>();

    private int boundUserId = -1;
    private String boundUserName = "";
    private String boundRole = "";
    private boolean boundLocked = false;
    private int paidOrderCountSnapshot = 0;

    public ConversationState() {
        this(DEFAULT_WINDOW);
    }

    public ConversationState(int maxMessages) {
        this.maxMessages = Math.max(MIN_WINDOW, Math.min(MAX_WINDOW, maxMessages));
    }

    /**
     * Binds session to userId. If userId changed from a previous user, clears all state immediately.
     *
     * @return true if state was reset due to user switch.
     */
    public synchronized boolean bindUser(int userId, String userName, String role, boolean locked) {
        boolean switched = (boundUserId != -1 && boundUserId != userId);
        if (switched) {
            clearInternal();
        }
        this.boundUserId = userId;
        this.boundUserName = userName != null ? userName : "";
        this.boundRole = role != null ? role : "";
        this.boundLocked = locked;
        return switched;
    }

    public synchronized void clear() {
        clearInternal();
    }

    private void clearInternal() {
        messages.clear();
        pendingDisambiguationOrders.clear();
        memoryFacts.clear();
        boundUserId = -1;
        boundUserName = "";
        boundRole = "";
        boundLocked = false;
        paidOrderCountSnapshot = 0;
    }

    public synchronized void appendMessage(Sender sender, String text, ActionCard actionCard) {
        messages.addLast(new TurnMessage(sender, text, actionCard, System.currentTimeMillis()));
        while (messages.size() > maxMessages) {
            messages.removeFirst();
        }
    }

    public synchronized List<TurnMessage> getMessages() {
        return Collections.unmodifiableList(new ArrayList<>(messages));
    }

    public synchronized void setPendingDisambiguationOrders(List<OrderSummary> orders) {
        pendingDisambiguationOrders.clear();
        if (orders != null) {
            pendingDisambiguationOrders.addAll(orders);
        }
    }

    public synchronized List<OrderSummary> getPendingDisambiguationOrders() {
        return Collections.unmodifiableList(new ArrayList<>(pendingDisambiguationOrders));
    }

    public synchronized boolean isWaitingForOrderPick() {
        return !pendingDisambiguationOrders.isEmpty();
    }

    public synchronized void clearPendingDisambiguation() {
        pendingDisambiguationOrders.clear();
    }

    public synchronized void setMemoryFacts(List<UserMemoryFact> facts) {
        memoryFacts.clear();
        if (facts != null) {
            for (UserMemoryFact f : facts) {
                if (f != null && f.isValid()) {
                    memoryFacts.add(f);
                }
            }
        }
    }

    public synchronized List<UserMemoryFact> getMemoryFacts() {
        return Collections.unmodifiableList(new ArrayList<>(memoryFacts));
    }

    public synchronized int getBoundUserId() {
        return boundUserId;
    }

    public synchronized String getBoundUserName() {
        return boundUserName;
    }

    public synchronized String getBoundRole() {
        return boundRole;
    }

    public synchronized boolean isBoundLocked() {
        return boundLocked;
    }

    public synchronized int getPaidOrderCountSnapshot() {
        return paidOrderCountSnapshot;
    }

    public synchronized void setPaidOrderCountSnapshot(int count) {
        this.paidOrderCountSnapshot = Math.max(0, count);
    }

    public synchronized int getMaxMessages() {
        return maxMessages;
    }
}
