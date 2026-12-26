package com.arthmatic.shumelahire.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * Tracks an actual psychometric assessment against an application — register #57's follow-up.
 * {@link ConsentRequest} (consentType {@code PSYCHOMETRIC_ASSESSMENT}) only ever tracked whether
 * the candidate had consented; nothing recorded whether the assessment itself happened, let
 * alone its outcome. This is linked to, not a duplicate of, that consent step: scheduling
 * refuses until the linked consent is signed.
 * <p>
 * No pass/fail threshold — no psychometric provider or instrument has been named for this
 * engagement, and reports are read as prose in practice, not benchmarked against a cutoff. A
 * report file plus a short free-text recommendation is the core result; {@link #score} is an
 * optional 1-5 manual rating, filed alongside the recommendation for requisitions that need a
 * numeric Assessments input into {@code CandidateComparisonService}'s weighted Overall Score —
 * the same manual, read-the-report-and-rate convention the real IDC "TA Integrated Matrix"
 * template uses, not an automated benchmark.
 */
public class PsychometricAssessment extends TenantAwareEntity {

    private String id;

    @JsonIgnore
    @NotNull(message = "Application is required")
    private Application application;

    /** The {@code ConsentRequest} (consentType PSYCHOMETRIC_ASSESSMENT) this is gated on, if any. */
    private String consentRequestId;

    private PsychometricAssessmentStatus status = PsychometricAssessmentStatus.PENDING_CONSENT;

    private LocalDateTime scheduledAt;

    private LocalDateTime completedAt;

    private String reportDocumentKey;

    private String reportDocumentFilename;

    private String recommendation;

    /** Optional 1-5 manual rating, set when the report is filed. Null for assessments completed
     *  before this field existed, and for any assessment still in progress. */
    private Integer score;

    @NotNull(message = "Requester is required")
    private String requestedBy;

    private String completedBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public PsychometricAssessment() {
        this.createdAt = LocalDateTime.now();
    }

    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public Application getApplication() { return application; }
    public void setApplication(Application application) { this.application = application; }

    public String getConsentRequestId() { return consentRequestId; }
    public void setConsentRequestId(String consentRequestId) { this.consentRequestId = consentRequestId; }

    public PsychometricAssessmentStatus getStatus() { return status; }
    public void setStatus(PsychometricAssessmentStatus status) { this.status = status; }

    public LocalDateTime getScheduledAt() { return scheduledAt; }
    public void setScheduledAt(LocalDateTime scheduledAt) { this.scheduledAt = scheduledAt; }

    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }

    public String getReportDocumentKey() { return reportDocumentKey; }
    public void setReportDocumentKey(String reportDocumentKey) { this.reportDocumentKey = reportDocumentKey; }

    public String getReportDocumentFilename() { return reportDocumentFilename; }
    public void setReportDocumentFilename(String reportDocumentFilename) { this.reportDocumentFilename = reportDocumentFilename; }

    public String getRecommendation() { return recommendation; }
    public void setRecommendation(String recommendation) { this.recommendation = recommendation; }

    public Integer getScore() { return score; }
    public void setScore(Integer score) { this.score = score; }

    public String getRequestedBy() { return requestedBy; }
    public void setRequestedBy(String requestedBy) { this.requestedBy = requestedBy; }

    public String getCompletedBy() { return completedBy; }
    public void setCompletedBy(String completedBy) { this.completedBy = completedBy; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
