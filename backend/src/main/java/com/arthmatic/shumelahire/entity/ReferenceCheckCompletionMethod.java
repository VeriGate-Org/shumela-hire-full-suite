package com.arthmatic.shumelahire.entity;

/**
 * How a {@link ReferenceCheck} was actually filled in — the referee themselves via the
 * self-service link, or a staff member live during a phone call. Both write identically-shaped
 * {@link ReferenceCheckResponse} data through {@code ReferenceCheckService}'s one shared
 * completion path; this field is recorded for audit/display only, never branches behaviour.
 */
public enum ReferenceCheckCompletionMethod {
    SELF_SERVICE,
    PHONE
}
