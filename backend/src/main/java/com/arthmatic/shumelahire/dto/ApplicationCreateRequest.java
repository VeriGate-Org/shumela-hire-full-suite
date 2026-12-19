package com.arthmatic.shumelahire.dto;

import com.arthmatic.shumelahire.validation.ValidApplicationSource;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class ApplicationCreateRequest {

    /**
     * Who the application is for.
     *
     * <p>Deliberately <em>not</em> {@code @NotNull}. A candidate applying for themselves never sends
     * it — the public form posts only the job — and requiring it here rejected the request before
     * the controller could fill it in from the authenticated principal, which ended the entire
     * public application journey in a 400 with an empty body.</p>
     *
     * <p>{@code ApplicationController.resolveApplicantForSubmission} now supplies it: from the
     * principal for an applicant, from this field for staff capturing an application on someone's
     * behalf. It still cannot reach the service null — the controller throws if a staff caller
     * omits it.</p>
     */
    private String applicantId;

    @NotNull(message = "Job ad ID is required")
    private String jobAdId;

    private String jobTitle;

    private String department;

    @Size(max = 5000, message = "Cover letter must not exceed 5000 characters")
    private String coverLetter;

    // Validated against ApplicationSource itself rather than a regex repeating
    // its values. The regex admitted five of them and rejected the rest, so an
    // application genuinely sourced from PNet or LinkedIn could not be created
    // through the API at all — while seeded data used values the regex did not
    // admit either. Adding a value to the enum is now sufficient.
    @ValidApplicationSource
    private String applicationSource = "EXTERNAL";

    /** "How did you hear about us?" — set by the public application form. */
    @Size(max = 100, message = "Referral source must not exceed 100 characters")
    private String referralSource;

    /** When the candidate accepted the data privacy statement; set server-side, never from the payload. */
    @com.fasterxml.jackson.annotation.JsonIgnore
    private java.time.LocalDateTime privacyConsentAt;
    
    // Constructors
    public ApplicationCreateRequest() {}
    
    public ApplicationCreateRequest(String applicantId, String jobAdId, String coverLetter) {
        this.applicantId = applicantId;
        this.jobAdId = jobAdId;
        this.coverLetter = coverLetter;
    }
    
    // Getters and Setters
    public String getApplicantId() {
        return applicantId;
    }
    
    public void setApplicantId(String applicantId) {
        this.applicantId = applicantId;
    }
    
    public String getJobAdId() {
        return jobAdId;
    }
    
    public void setJobAdId(String jobAdId) {
        this.jobAdId = jobAdId;
    }
    
    public String getJobTitle() {
        return jobTitle;
    }
    
    public void setJobTitle(String jobTitle) {
        this.jobTitle = jobTitle;
    }
    
    public String getDepartment() {
        return department;
    }
    
    public void setDepartment(String department) {
        this.department = department;
    }
    
    public String getCoverLetter() {
        return coverLetter;
    }
    
    public void setCoverLetter(String coverLetter) {
        this.coverLetter = coverLetter;
    }
    
    public String getApplicationSource() {
        return applicationSource;
    }
    
    public void setApplicationSource(String applicationSource) {
        this.applicationSource = applicationSource;
    }

    public String getReferralSource() { return referralSource; }
    public void setReferralSource(String referralSource) { this.referralSource = referralSource; }

    public java.time.LocalDateTime getPrivacyConsentAt() { return privacyConsentAt; }
    public void setPrivacyConsentAt(java.time.LocalDateTime privacyConsentAt) { this.privacyConsentAt = privacyConsentAt; }
}