package com.arthmatic.shumelahire.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * A candidate-facing consent form (IDC recruitment, psychometric assessment, or DOTS
 * background check — see {@link ConsentType}) sent for e-signature, or flagged to be handled
 * manually outside the system (e.g. an institution requiring a wet signature).
 * <p>
 * Supersedes {@link PsychometricAssessmentConsent} (register #30) — that entity only ever
 * captured a staff-asserted boolean with no document and no signature. This entity covers the
 * same case as {@code consentType == PSYCHOMETRIC_ASSESSMENT}, plus the two other consent types
 * named on the 15 Dec 2026 TalentLink continuation walkthrough (register #57).
 * <p>
 * Reuses the e-signature fields already proven on {@link Offer}/{@link EmployeeDocument} rather
 * than inventing a new shape.
 */
public class ConsentRequest extends TenantAwareEntity {

    private String id;

    @JsonIgnore
    @NotNull(message = "Application is required")
    private Application application;

    @NotNull(message = "Consent type is required")
    private ConsentType consentType;

    private String candidateName;

    private String candidateEmail;

    /** Free text — only meaningful when {@code consentType == PSYCHOMETRIC_ASSESSMENT}. */
    private String assessmentType;

    private ConsentRequestStatus status = ConsentRequestStatus.PENDING_SEND;

    @NotNull(message = "Requester is required")
    private String requestedBy;

    private LocalDateTime requestedAt;

    // E-signature fields — same shape as EmployeeDocument's, plus the provider name.
    private String eSignatureEnvelopeId;

    private String eSignatureProvider;

    private String eSignatureStatus;

    private LocalDateTime eSignatureSentAt;

    private LocalDateTime eSignatureCompletedAt;

    private String eSignatureSignerEmail;

    // Manual-handling carve-out.
    private Boolean handledManually = false;

    private String manualHandlingReason;

    private String manuallyCompletedBy;

    private LocalDateTime manuallyCompletedAt;

    private String manualCompletionNote;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public ConsentRequest() {
        this.createdAt = LocalDateTime.now();
        this.requestedAt = LocalDateTime.now();
    }

    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public Application getApplication() { return application; }
    public void setApplication(Application application) { this.application = application; }

    public ConsentType getConsentType() { return consentType; }
    public void setConsentType(ConsentType consentType) { this.consentType = consentType; }

    public String getCandidateName() { return candidateName; }
    public void setCandidateName(String candidateName) { this.candidateName = candidateName; }

    public String getCandidateEmail() { return candidateEmail; }
    public void setCandidateEmail(String candidateEmail) { this.candidateEmail = candidateEmail; }

    public String getAssessmentType() { return assessmentType; }
    public void setAssessmentType(String assessmentType) { this.assessmentType = assessmentType; }

    public ConsentRequestStatus getStatus() { return status; }
    public void setStatus(ConsentRequestStatus status) { this.status = status; }

    public String getRequestedBy() { return requestedBy; }
    public void setRequestedBy(String requestedBy) { this.requestedBy = requestedBy; }

    public LocalDateTime getRequestedAt() { return requestedAt; }
    public void setRequestedAt(LocalDateTime requestedAt) { this.requestedAt = requestedAt; }

    public String getESignatureEnvelopeId() { return eSignatureEnvelopeId; }
    public void setESignatureEnvelopeId(String eSignatureEnvelopeId) { this.eSignatureEnvelopeId = eSignatureEnvelopeId; }

    public String getESignatureProvider() { return eSignatureProvider; }
    public void setESignatureProvider(String eSignatureProvider) { this.eSignatureProvider = eSignatureProvider; }

    public String getESignatureStatus() { return eSignatureStatus; }
    public void setESignatureStatus(String eSignatureStatus) { this.eSignatureStatus = eSignatureStatus; }

    public LocalDateTime getESignatureSentAt() { return eSignatureSentAt; }
    public void setESignatureSentAt(LocalDateTime eSignatureSentAt) { this.eSignatureSentAt = eSignatureSentAt; }

    public LocalDateTime getESignatureCompletedAt() { return eSignatureCompletedAt; }
    public void setESignatureCompletedAt(LocalDateTime eSignatureCompletedAt) { this.eSignatureCompletedAt = eSignatureCompletedAt; }

    public String getESignatureSignerEmail() { return eSignatureSignerEmail; }
    public void setESignatureSignerEmail(String eSignatureSignerEmail) { this.eSignatureSignerEmail = eSignatureSignerEmail; }

    public Boolean getHandledManually() { return handledManually; }
    public void setHandledManually(Boolean handledManually) { this.handledManually = handledManually; }

    public String getManualHandlingReason() { return manualHandlingReason; }
    public void setManualHandlingReason(String manualHandlingReason) { this.manualHandlingReason = manualHandlingReason; }

    public String getManuallyCompletedBy() { return manuallyCompletedBy; }
    public void setManuallyCompletedBy(String manuallyCompletedBy) { this.manuallyCompletedBy = manuallyCompletedBy; }

    public LocalDateTime getManuallyCompletedAt() { return manuallyCompletedAt; }
    public void setManuallyCompletedAt(LocalDateTime manuallyCompletedAt) { this.manuallyCompletedAt = manuallyCompletedAt; }

    public String getManualCompletionNote() { return manualCompletionNote; }
    public void setManualCompletionNote(String manualCompletionNote) { this.manualCompletionNote = manualCompletionNote; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
