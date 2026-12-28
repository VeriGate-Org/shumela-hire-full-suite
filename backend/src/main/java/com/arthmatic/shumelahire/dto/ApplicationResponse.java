package com.arthmatic.shumelahire.dto;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

public class ApplicationResponse {
    
    private String id;
    private String applicantId;
    private String applicantName;
    private String applicantEmail;
    private String jobAdId;
    private String jobTitle;
    private String department;
    /**
     * Resolved Application.jobPostingId -> JobPosting.requisitionId by the caller (see
     * ApplicationService#hydrateRequisitionIds) — not set by this constructor, since a null
     * JobPosting association here is the common case, not an exceptional one, and resolving it
     * per-response would be an N+1 lookup across a 200-row search result.
     */
    private String requisitionId;
    private ApplicationStatus status;

    /**
     * The application this one duplicates, when it has been closed as a duplicate.
     *
     * <p>Register #136. Needed on the wire so the record page can tell a duplicate from an ordinary
     * rejection — they share a status, and only the pipeline stage and this link distinguish them.
     * Null for everything else, which is the signal the "Undo" affordance keys on.
     */
    private String duplicateOfApplicationId;
    private String statusDisplayName;
    private String statusCssClass;
    private String coverLetter;
    private String applicationSource;
    private String referralSource;
    /** What the candidate is shown instead of the id, e.g. APP-2026-7F3K9QX2. */
    private String referenceNumber;
    // The job, as far as the candidate needs it — filled in from the posting/advert.
    private String location;
    private String employmentType;
    private String jobDescription;
    private String requirements;
    private String benefits;
    private java.time.LocalDate closingDate;
    private LocalDateTime submittedAt;
    private LocalDateTime withdrawnAt;
    private String withdrawalReason;
    private String screeningNotes;
    private String interviewFeedback;
    private Integer rating;
    private String rejectionReason;
    private String offerDetails;
    private LocalDateTime startDate;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
    private LocalDateTime lastViewedAt;
    private String lastViewedByName;
    private List<DocumentResponse> applicationDocuments;
    private long daysFromSubmission;
    private boolean canBeWithdrawn;
    private boolean isActive;

    /**
     * The statuses this application may actually move to, from
     * {@link ApplicationStatus#canTransitionTo}.
     *
     * <p>Sent so a screen can offer only the controls that will work. The alternative — the page
     * knowing the transition table — means two copies of a rule that will drift, and the copy that
     * loses is the one the user is looking at.
     *
     * <p>Empty for a terminal status, which is not a display quirk but the substantive fact:
     * <b>rejection, withdrawal, a declined offer and a hire cannot be undone through this API.</b>
     * The rejection dialog on the detail page has been telling users the opposite.
     */
    private List<String> allowedTransitions;

    /**
     * Whether {@code OfferService.createOffer} would currently accept an offer for this
     * application — not set by this constructor (it has no bean access to
     * {@code ApplicationLifecycleGuard}); the caller sets it afterward with the same check the
     * write path enforces. Defaults false so a caller that forgets to set it hides the control
     * rather than offering one that fails every time.
     */
    private boolean canCreateOffer;

    /**
     * Whether {@code InterviewService.createInterview} would currently accept a new interview for
     * this application — same shape as {@code canCreateOffer} above, same reason: a frontend that
     * mirrored this range itself (as the Pipeline board's own local booleans already do, for its
     * own narrower purpose) is a second copy that can drift from the one the write path actually
     * enforces. Defaults false for the same reason {@code canCreateOffer} does.
     */
    private boolean canScheduleInterview;

    // Constructors
    public ApplicationResponse() {}
    
    public ApplicationResponse(Application application) {
        this.id = application.getId();
        com.arthmatic.shumelahire.entity.Applicant applicant = application.getApplicant();
        this.applicantId = applicant != null ? applicant.getId() : null;
        this.applicantName = applicant != null ? applicant.getFullName() : null;
        this.applicantEmail = applicant != null ? applicant.getEmail() : null;
        this.jobAdId = application.getJobPosting() != null ? application.getJobPosting().getId() : application.getJobPostingId();
        this.jobTitle = application.getJobTitle();
        this.department = application.getDepartment();
        this.status = application.getStatus();
        this.duplicateOfApplicationId = application.getDuplicateOfApplicationId();
        this.statusDisplayName = application.getStatusDisplayName();
        this.statusCssClass = application.getStatus().getCssClass();
        this.coverLetter = application.getCoverLetter();
        this.applicationSource = application.getApplicationSource();
        this.referralSource = application.getReferralSource();
        this.referenceNumber = com.arthmatic.shumelahire.service.ApplicationReference.of(application.getId(),
                application.getSubmittedAt() != null ? application.getSubmittedAt() : application.getCreatedAt());
        this.submittedAt = application.getSubmittedAt();
        this.withdrawnAt = application.getWithdrawnAt();
        this.withdrawalReason = application.getWithdrawalReason();
        this.screeningNotes = application.getScreeningNotes();
        this.interviewFeedback = application.getInterviewFeedback();
        this.rating = application.getRating();
        this.rejectionReason = application.getRejectionReason();
        this.offerDetails = application.getOfferDetails();
        this.startDate = application.getStartDate();
        this.createdAt = application.getCreatedAt();
        this.updatedAt = application.getUpdatedAt();
        this.lastViewedAt = application.getLastViewedAt();
        this.lastViewedByName = application.getLastViewedByName();
        this.daysFromSubmission = application.getDaysFromSubmission();
        this.canBeWithdrawn = application.canBeWithdrawn();
        this.isActive = application.isActive();
        // No null guard on the status: it is field-initialised to SUBMITTED and getStatusDisplayName
        // above already dereferences it, so a null status cannot reach this line.
        this.allowedTransitions = Arrays.stream(ApplicationStatus.values())
                .filter(candidate -> application.getStatus().canTransitionTo(candidate))
                .map(ApplicationStatus::name)
                .collect(Collectors.toList());
        
        if (application.getApplicationDocuments() != null) {
            this.applicationDocuments = application.getApplicationDocuments().stream()
                    .map(DocumentResponse::fromEntity)
                    .collect(Collectors.toList());
        }
    }
    
    // Static factory method
    public static ApplicationResponse fromEntity(Application application) {
        return new ApplicationResponse(application);
    }
    
    // Getters and Setters
    public String getId() {
        return id;
    }
    
    public void setId(String id) {
        this.id = id;
    }
    
    public String getApplicantId() {
        return applicantId;
    }
    
    public void setApplicantId(String applicantId) {
        this.applicantId = applicantId;
    }
    
    public String getApplicantName() {
        return applicantName;
    }
    
    public void setApplicantName(String applicantName) {
        this.applicantName = applicantName;
    }
    
    public String getApplicantEmail() {
        return applicantEmail;
    }
    
    public void setApplicantEmail(String applicantEmail) {
        this.applicantEmail = applicantEmail;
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

    public String getRequisitionId() {
        return requisitionId;
    }

    public void setRequisitionId(String requisitionId) {
        this.requisitionId = requisitionId;
    }
    
    public String getDuplicateOfApplicationId() {
        return duplicateOfApplicationId;
    }

    public void setDuplicateOfApplicationId(String duplicateOfApplicationId) {
        this.duplicateOfApplicationId = duplicateOfApplicationId;
    }

    public ApplicationStatus getStatus() {
        return status;
    }
    
    public void setStatus(ApplicationStatus status) {
        this.status = status;
    }
    
    public String getStatusDisplayName() {
        return statusDisplayName;
    }
    
    public void setStatusDisplayName(String statusDisplayName) {
        this.statusDisplayName = statusDisplayName;
    }
    
    public String getStatusCssClass() {
        return statusCssClass;
    }
    
    public void setStatusCssClass(String statusCssClass) {
        this.statusCssClass = statusCssClass;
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
    
    public LocalDateTime getSubmittedAt() {
        return submittedAt;
    }
    
    public void setSubmittedAt(LocalDateTime submittedAt) {
        this.submittedAt = submittedAt;
    }
    
    public LocalDateTime getWithdrawnAt() {
        return withdrawnAt;
    }
    
    public void setWithdrawnAt(LocalDateTime withdrawnAt) {
        this.withdrawnAt = withdrawnAt;
    }
    
    public String getWithdrawalReason() {
        return withdrawalReason;
    }
    
    public void setWithdrawalReason(String withdrawalReason) {
        this.withdrawalReason = withdrawalReason;
    }
    
    public String getScreeningNotes() {
        return screeningNotes;
    }
    
    public void setScreeningNotes(String screeningNotes) {
        this.screeningNotes = screeningNotes;
    }
    
    public String getInterviewFeedback() {
        return interviewFeedback;
    }
    
    public void setInterviewFeedback(String interviewFeedback) {
        this.interviewFeedback = interviewFeedback;
    }
    
    public Integer getRating() {
        return rating;
    }
    
    public void setRating(Integer rating) {
        this.rating = rating;
    }
    
    public String getRejectionReason() {
        return rejectionReason;
    }
    
    public void setRejectionReason(String rejectionReason) {
        this.rejectionReason = rejectionReason;
    }
    
    public String getOfferDetails() {
        return offerDetails;
    }
    
    public void setOfferDetails(String offerDetails) {
        this.offerDetails = offerDetails;
    }
    
    public LocalDateTime getStartDate() {
        return startDate;
    }
    
    public void setStartDate(LocalDateTime startDate) {
        this.startDate = startDate;
    }
    
    public LocalDateTime getCreatedAt() {
        return createdAt;
    }
    
    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
    
    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }
    
    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }

    public LocalDateTime getLastViewedAt() {
        return lastViewedAt;
    }

    public void setLastViewedAt(LocalDateTime lastViewedAt) {
        this.lastViewedAt = lastViewedAt;
    }

    public String getLastViewedByName() {
        return lastViewedByName;
    }

    public void setLastViewedByName(String lastViewedByName) {
        this.lastViewedByName = lastViewedByName;
    }

    public List<DocumentResponse> getApplicationDocuments() {
        return applicationDocuments;
    }
    
    public void setApplicationDocuments(List<DocumentResponse> applicationDocuments) {
        this.applicationDocuments = applicationDocuments;
    }
    
    public long getDaysFromSubmission() {
        return daysFromSubmission;
    }
    
    public void setDaysFromSubmission(long daysFromSubmission) {
        this.daysFromSubmission = daysFromSubmission;
    }
    
    public List<String> getAllowedTransitions() {
        return allowedTransitions;
    }

    public void setAllowedTransitions(List<String> allowedTransitions) {
        this.allowedTransitions = allowedTransitions;
    }

    public boolean isCanBeWithdrawn() {
        return canBeWithdrawn;
    }
    
    public void setCanBeWithdrawn(boolean canBeWithdrawn) {
        this.canBeWithdrawn = canBeWithdrawn;
    }
    
    public boolean isActive() {
        return isActive;
    }

    public void setActive(boolean active) {
        isActive = active;
    }

    public boolean isCanCreateOffer() {
        return canCreateOffer;
    }

    public void setCanCreateOffer(boolean canCreateOffer) {
        this.canCreateOffer = canCreateOffer;
    }

    public boolean isCanScheduleInterview() {
        return canScheduleInterview;
    }

    public void setCanScheduleInterview(boolean canScheduleInterview) {
        this.canScheduleInterview = canScheduleInterview;
    }

    public String getReferralSource() { return referralSource; }
    public void setReferralSource(String referralSource) { this.referralSource = referralSource; }

    public String getReferenceNumber() { return referenceNumber; }
    public void setReferenceNumber(String referenceNumber) { this.referenceNumber = referenceNumber; }
    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }
    public String getEmploymentType() { return employmentType; }
    public void setEmploymentType(String employmentType) { this.employmentType = employmentType; }
    public String getJobDescription() { return jobDescription; }
    public void setJobDescription(String jobDescription) { this.jobDescription = jobDescription; }
    public String getRequirements() { return requirements; }
    public void setRequirements(String requirements) { this.requirements = requirements; }
    public String getBenefits() { return benefits; }
    public void setBenefits(String benefits) { this.benefits = benefits; }
    public java.time.LocalDate getClosingDate() { return closingDate; }
    public void setClosingDate(java.time.LocalDate closingDate) { this.closingDate = closingDate; }
}