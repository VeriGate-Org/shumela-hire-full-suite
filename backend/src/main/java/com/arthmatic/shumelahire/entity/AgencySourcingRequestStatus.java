package com.arthmatic.shumelahire.entity;

public enum AgencySourcingRequestStatus {
    SENT("Sent"),
    RESPONDED("Responded"),
    CLOSED("Closed");

    private final String displayName;

    AgencySourcingRequestStatus(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() { return displayName; }
}
