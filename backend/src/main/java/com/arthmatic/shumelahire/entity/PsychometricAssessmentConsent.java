package com.arthmatic.shumelahire.entity;

import com.fasterxml.jackson.annotation.JsonIgnore;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * Consent to run a psychometric assessment on a candidate — the one piece of the psychometric
 * assessment ask (28 Oct 2026 brief, 5.4) that is buildable without IDC's input. Integration with
 * SHL or the second head-level-and-up partner is explicitly out of scope here: no {@code provider},
 * {@code externalScreeningId} or {@code resultsJson} field exists, because which partner, and how
 * deep the integration goes, is still an open question for IDC to answer.
 *
 * <p>Modelled on {@link BackgroundCheck}'s consent pair ({@code consentObtained}/
 * {@code consentObtainedAt}) — the closest existing analog for "consent captured before an
 * external assessment runs."
 *
 * @deprecated Superseded by {@link ConsentRequest} with {@code consentType=PSYCHOMETRIC_ASSESSMENT}
 * (register item #57), which sends the consent form for real e-signature instead of only
 * recording a staff-asserted boolean. Retained so existing tests don't break; do not add new
 * callers.
 */
@Deprecated
public class PsychometricAssessmentConsent extends TenantAwareEntity {

    private String id;

    @JsonIgnore
    @NotNull(message = "Application is required")
    private Application application;

    private String candidateName;

    private String candidateEmail;

    /** Free text — no provider/assessment-type enum yet, since the actual integration is undecided. */
    private String assessmentType;

    private PsychometricConsentStatus status = PsychometricConsentStatus.PENDING_CONSENT;

    private Boolean consentObtained = false;

    private LocalDateTime consentObtainedAt;

    @NotNull(message = "Requester is required")
    private String requestedBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public PsychometricAssessmentConsent() {
        this.createdAt = LocalDateTime.now();
    }

    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public Application getApplication() { return application; }
    public void setApplication(Application application) { this.application = application; }

    public String getCandidateName() { return candidateName; }
    public void setCandidateName(String candidateName) { this.candidateName = candidateName; }

    public String getCandidateEmail() { return candidateEmail; }
    public void setCandidateEmail(String candidateEmail) { this.candidateEmail = candidateEmail; }

    public String getAssessmentType() { return assessmentType; }
    public void setAssessmentType(String assessmentType) { this.assessmentType = assessmentType; }

    public PsychometricConsentStatus getStatus() { return status; }
    public void setStatus(PsychometricConsentStatus status) { this.status = status; }

    public Boolean getConsentObtained() { return consentObtained; }
    public void setConsentObtained(Boolean consentObtained) { this.consentObtained = consentObtained; }

    public LocalDateTime getConsentObtainedAt() { return consentObtainedAt; }
    public void setConsentObtainedAt(LocalDateTime consentObtainedAt) { this.consentObtainedAt = consentObtainedAt; }

    public String getRequestedBy() { return requestedBy; }
    public void setRequestedBy(String requestedBy) { this.requestedBy = requestedBy; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
