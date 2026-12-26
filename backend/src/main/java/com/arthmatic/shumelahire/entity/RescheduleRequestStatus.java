package com.arthmatic.shumelahire.entity;

/**
 * Where a reschedule request has got to — register #118.
 *
 * <p>{@code WITHDRAWN} is the requester's own exit. Without it, an interviewer whose clash
 * resolves itself has no way to close their request, and a coordinator has to decline something
 * nobody is asking for any more — which is how a worklist fills with noise and stops being read.
 */
public enum RescheduleRequestStatus {
    PENDING,
    ACCEPTED,
    DECLINED,
    WITHDRAWN;

    /** Only a pending request can be actioned or withdrawn. */
    public boolean isOpen() {
        return this == PENDING;
    }
}
