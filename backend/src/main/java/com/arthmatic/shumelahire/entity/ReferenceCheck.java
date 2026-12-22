package com.arthmatic.shumelahire.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.List;

/**
 * An in-house reference check against an application — IDC does not use DOTS Africa's
 * {@code REFERENCE_CHECK} type at all (confirmed 21 Dec 2026), so this is the only
 * reference-check mechanism on this contract, not an alternative alongside one. Register #82.
 * <p>
 * Filled in one of two ways, both routing through {@code ReferenceCheckService}'s single shared
 * completion path so the two can never produce differently-shaped data: the referee themselves,
 * via an unauthenticated single-use token link ({@code completionMethod == SELF_SERVICE}), or a
 * staff member live during a phone call ({@code completionMethod == PHONE}).
 * <p>
 * Gates the pipeline's {@code REFERENCE_CHECK} stage — see
 * {@code ReferenceCheckService#enforceReferenceCheckCompletion} and
 * {@code Requisition#requiredReferenceCheckCount} — independently of, and in addition to, the
 * existing DOTS-mediated {@link BackgroundCheck} gate at the {@code BACKGROUND_CHECK} stage.
 */
public class ReferenceCheck extends TenantAwareEntity {

    private String id;

    @JsonIgnore
    @NotNull(message = "Application is required")
    private Application application;

    @NotNull(message = "Referee name is required")
    private String refereeName;

    @NotNull(message = "Referee email is required")
    private String refereeEmail;

    private String refereePhone;

    private String relationshipToApplicant;

    private ReferenceCheckStatus status = ReferenceCheckStatus.PENDING_SEND;

    private ReferenceCheckCompletionMethod completionMethod;

    /** Set only when {@code completionMethod == PHONE} — the staff member who recorded it. */
    private String completedByUserId;

    /** {@code SecureRandom}-backed opaque token for the public self-service link. Single-use —
     *  cleared (or the record moved past {@code SENT}) once consumed, so a replay 404s rather than
     *  re-rendering a stale form. Never exposed through any staff-facing endpoint or serializer. */
    @JsonIgnore
    private String accessToken;

    private LocalDateTime tokenExpiresAt;

    @NotNull(message = "Requester is required")
    private String requestedBy;

    private LocalDateTime requestedAt;

    private LocalDateTime sentAt;

    private LocalDateTime completedAt;

    /** Set once a no-response reminder has actually gone out — the reminder sweep's idempotency
     *  marker, same single-fire shape as {@code RequisitionKpiWarningService}'s warning flag. Null
     *  means either not yet due, or due but the send failed (left null on purpose, so the next
     *  sweep retries rather than silently giving up). */
    private LocalDateTime lastReminderSentAt;

    private List<ReferenceCheckResponse> responses;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public ReferenceCheck() {
        this.createdAt = LocalDateTime.now();
        this.requestedAt = LocalDateTime.now();
    }

    public void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public Application getApplication() { return application; }
    public void setApplication(Application application) { this.application = application; }

    public String getRefereeName() { return refereeName; }
    public void setRefereeName(String refereeName) { this.refereeName = refereeName; }

    public String getRefereeEmail() { return refereeEmail; }
    public void setRefereeEmail(String refereeEmail) { this.refereeEmail = refereeEmail; }

    public String getRefereePhone() { return refereePhone; }
    public void setRefereePhone(String refereePhone) { this.refereePhone = refereePhone; }

    public String getRelationshipToApplicant() { return relationshipToApplicant; }
    public void setRelationshipToApplicant(String relationshipToApplicant) { this.relationshipToApplicant = relationshipToApplicant; }

    public ReferenceCheckStatus getStatus() { return status; }
    public void setStatus(ReferenceCheckStatus status) { this.status = status; }

    public ReferenceCheckCompletionMethod getCompletionMethod() { return completionMethod; }
    public void setCompletionMethod(ReferenceCheckCompletionMethod completionMethod) { this.completionMethod = completionMethod; }

    public String getCompletedByUserId() { return completedByUserId; }
    public void setCompletedByUserId(String completedByUserId) { this.completedByUserId = completedByUserId; }

    public String getAccessToken() { return accessToken; }
    public void setAccessToken(String accessToken) { this.accessToken = accessToken; }

    public LocalDateTime getTokenExpiresAt() { return tokenExpiresAt; }
    public void setTokenExpiresAt(LocalDateTime tokenExpiresAt) { this.tokenExpiresAt = tokenExpiresAt; }

    public String getRequestedBy() { return requestedBy; }
    public void setRequestedBy(String requestedBy) { this.requestedBy = requestedBy; }

    public LocalDateTime getRequestedAt() { return requestedAt; }
    public void setRequestedAt(LocalDateTime requestedAt) { this.requestedAt = requestedAt; }

    public LocalDateTime getSentAt() { return sentAt; }
    public void setSentAt(LocalDateTime sentAt) { this.sentAt = sentAt; }

    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }

    public LocalDateTime getLastReminderSentAt() { return lastReminderSentAt; }
    public void setLastReminderSentAt(LocalDateTime lastReminderSentAt) { this.lastReminderSentAt = lastReminderSentAt; }

    public List<ReferenceCheckResponse> getResponses() { return responses; }
    public void setResponses(List<ReferenceCheckResponse> responses) { this.responses = responses; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
