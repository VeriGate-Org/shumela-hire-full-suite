package com.arthmatic.shumelahire.entity;

import java.time.LocalDateTime;

/**
 * A single recorded step in a requisition's preferred-candidate sign-off chain — register #122.
 * Same shape and same reasoning as {@link RequisitionApproval}: persisted as JSON on the
 * requisition record (small, bounded, never read independently of its requisition), not its own
 * table item.
 */
public class SignOffHistoryEntry {

    /** Stage the action was taken at, e.g. RECOMMENDED_BY or SUPPORTED_BY. */
    private SignOffStage stage;

    private SignOffAction action;

    /** User id of the actor. */
    private String actorUserId;

    /** Display name of the actor, captured at the time so history survives user renames. */
    private String actorName;

    private LocalDateTime timestamp;

    private String comment;

    public SignOffHistoryEntry() {
    }

    public SignOffHistoryEntry(SignOffStage stage, SignOffAction action, String actorUserId, String actorName,
                                String comment) {
        this.stage = stage;
        this.action = action;
        this.actorUserId = actorUserId;
        this.actorName = actorName;
        this.comment = comment;
        this.timestamp = LocalDateTime.now();
    }

    public SignOffStage getStage() { return stage; }
    public void setStage(SignOffStage stage) { this.stage = stage; }

    public SignOffAction getAction() { return action; }
    public void setAction(SignOffAction action) { this.action = action; }

    public String getActorUserId() { return actorUserId; }
    public void setActorUserId(String actorUserId) { this.actorUserId = actorUserId; }

    public String getActorName() { return actorName; }
    public void setActorName(String actorName) { this.actorName = actorName; }

    public LocalDateTime getTimestamp() { return timestamp; }
    public void setTimestamp(LocalDateTime timestamp) { this.timestamp = timestamp; }

    public String getComment() { return comment; }
    public void setComment(String comment) { this.comment = comment; }
}
