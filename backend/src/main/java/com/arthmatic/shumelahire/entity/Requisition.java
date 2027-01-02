package com.arthmatic.shumelahire.entity;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

public class Requisition extends TenantAwareEntity {

    private String id;

    private String jobTitle;

    private String department;

    private String location;

    private EmploymentType employmentType;

    /**
     * How long the engagement lasts — "Permanent", "Fixed Term Contract (24 months)", "Graduate".
     *
     * <p>A different question from {@link #employmentType}, which is hours: a post can be full-time
     * AND fixed-term for 24 months. They were one field until register #144, and the strain shows in
     * production — CONTRACT appears in employmentType because tenure had nowhere else to go, and
     * JobAdTemplate carries a third spelling ("Fixed-term Contract") as free text.
     *
     * <p>A String rather than an enum, backed by the CONTRACT_TYPE reference list: IDC's nine values
     * are seven durations of fixed term, which no product-wide enum can enumerate for every tenant.
     */
    private String contractType;

    private BigDecimal salaryMin;

    private BigDecimal salaryMax;

    private String description;

    private String justification;

    private RequisitionStatus status = RequisitionStatus.DRAFT;

    private String createdBy;

    /** User id of the hiring manager this requisition is assigned to, if any. */
    private String hiringManagerId;

    /**
     * Named recruiter(s) responsible for this requisition — register item #48. Metadata only: it
     * does not narrow {@code RequisitionAccess}, which already treats {@code RECRUITER} as a
     * blanket staff role (any recruiter can already see/act on any requisition). This exists so
     * cover and notifications (see {@code RequisitionKpiWarningService}) can reach a named person
     * instead of only a role broadcast. An open list rather than three fixed slots — TalentLink's
     * "Recruiter 1/2/3" UI has three boxes, but nothing requires the data model to cap at three.
     */
    private List<String> assignedRecruiterIds;

    /**
     * Everyone working on this requisition besides its recruiters. Grants no access. HR
     * Administrators named here are told when there is work for them; see RequisitionTeamNotifier.
     */
    private List<String> teamMemberIds;

    /**
     * User id a pending approval stage is currently assigned to, if any — register item #41.
     * Null until a {@code forward} call assigns it; routing before that is by role (every user
     * holding the pending stage's role is notified) rather than by a single person, since there is
     * no "who's responsible" assignment rule to pick one of several role-holders from. Cleared
     * whenever the pending stage changes — on {@code submit} (new chain, new stage) and on
     * {@code approve}/{@code reject} (the stage it was assigned for has just ended) — since an
     * assignment made during one stage says nothing about who should handle the next one.
     */
    private String pendingApproverId;

    /**
     * The HR Manager who approves this requisition at the HR stage. Defaults to the department's
     * designated HR Manager when the requisition is created, can be changed on the form while it is
     * a DRAFT, and moves with a {@code forward} during the HR stage. Unlike
     * {@link #pendingApproverId} it is not cleared between stages: it names who owns the HR
     * decision, not who holds the stage currently open. Null means any HR Manager may approve.
     */
    private String hrApproverId;

    /**
     * The Executive who approves this requisition's preferred candidate at the sign-off chain's
     * APPROVED_BY stage ({@link com.arthmatic.shumelahire.entity.SignOffStage}) — register #125.
     * No department-default resolution the way {@link #hrApproverId} has; set manually on the form
     * or reassigned via the sign-off chain itself. Null means any Executive may approve.
     */
    private String executiveApproverId;

    /**
     * Storage key and original filename of an uploaded job profile document, if one has been
     * attached. One file per requisition — no version history asked for, so two strings rather
     * than a document-attachment subsystem.
     */
    private String jobProfileDocumentKey;

    private String jobProfileDocumentFilename;

    /**
     * Pinned at the moment this requisition is built from a library entry (see
     * {@code JobProfile}/{@code JobProfileVersion}) — not retroactively updated if the library
     * entry is later edited, so the requisition always reflects what it was actually built from.
     */
    private String jobProfileId;

    private Integer jobProfileVersionNumber;

    /** Carried over from the picked {@code JobProfileVersion} when a requisition is built from a
     *  library entry (see {@code JobProfile}) — plain requisition-authored fields otherwise. */
    private String jobGrade;

    private String occupationalLevel;

    /** No source field on {@code JobProfileVersion} to carry this from — always requisition-authored. */
    private String contractDuration;

    /**
     * Leadership/technical/behavioural competencies — register #45. When built from a job profile,
     * {@code BEHAVIOURAL} entries are pre-populated from that profile's UCF competency list
     * client-side (the mechanically-checkable half); {@code LEADERSHIP}/{@code TECHNICAL} have no
     * job-profile-side source today and are always requisition-authored.
     */
    private List<RequisitionCompetency> competencies;

    /**
     * What must be verified before a candidate may progress past Background Check, for any Job
     * Posting raised from this requisition. JSON array of check type codes, same convention as the
     * (read-only, inherited) copy a Job Posting carries.
     */
    private String requiredCheckTypes;

    private Boolean enforceCheckCompletion = false;

    /**
     * How many in-house {@code ReferenceCheck} records (register #82) must show {@code COMPLETED}
     * before a candidate may progress out of the {@code REFERENCE_CHECK} pipeline stage. IDC does
     * not use DOTS Africa's {@code REFERENCE_CHECK} type at all, so this is an independent gate
     * from {@link #requiredCheckTypes}/{@link #enforceCheckCompletion} above, not a variant of it —
     * both are enforced together, never instead of each other.
     * <p>
     * {@code null} on an unset/pre-existing requisition resolves to a default of 2 at the point of
     * enforcement ({@code ReferenceCheckService.enforceReferenceCheckCompletion}), the same
     * null-means-"use the default" convention {@link #timeToHireTargetWorkingDays} already uses —
     * not stored as 2 here, so a record predating this field is distinguishable from one that was
     * explicitly set to 2.
     */
    private Integer requiredReferenceCheckCount;

    /**
     * Whether a candidate must have a {@code COMPLETED} psychometric assessment on file before
     * progressing out of the {@code REFERENCE_CHECK}/{@code BACKGROUND_CHECK} group — register
     * #84. Gates on completion only, not on the content of the assessment's free-text
     * {@code recommendation} field, which has no pass/fail structure to read.
     */
    private Boolean enforcePsychometricCompletion = false;

    /**
     * Whether a candidate must have a delinquent-register check recorded (and clear) before
     * progressing — register #84. Independent of this flag: a match always blocks, the same
     * asymmetry {@link #enforceCheckCompletion}'s DOTS gate already has for an adverse finding.
     * This flag only controls whether the check is required to have been run at all.
     */
    private Boolean enforceDelinquentCheckCompletion = false;

    /**
     * No longer used: it chose between asking HR and an Executive one after the other or at once,
     * and HR approval is now final. Kept so stored requisitions still load.
     */
    private Boolean parallelApproval = false;

    /**
     * Working days allowed from approval to every position being filled — register item #40.
     * Set at creation (defaulting to 45) and editable like any other DRAFT field; carried as-is
     * from then on, not resolved from a role-type/config lookup. {@code null} means no KPI target
     * applies (e.g. a requisition from before this field existed).
     */
    private Integer timeToHireTargetWorkingDays = 45;

    /**
     * When this requisition first entered {@link RequisitionStatus#APPROVED} — the KPI clock's
     * start, per the register's own framing ("job-approval to all positions filled"). Deliberately
     * not {@code updatedAt}: that field moves on edits made after approval (e.g.
     * {@code updateVerificationRequirements()}), which would silently restart the clock.
     */
    private LocalDateTime approvedAt;

    /** When {@link com.arthmatic.shumelahire.service.RequisitionService#markFilled} was called. */
    private LocalDateTime filledAt;

    /** Set once the day-30 KPI warning has fired, so the sweep that sets it never fires twice. */
    private LocalDateTime kpiWarningIssuedAt;

    /**
     * The application a Hiring Manager/HR has marked preferred after reviewing
     * {@code CandidateComparisonService}'s side-by-side comparison — the one piece of decision
     * state ShumelaHire never had before. Settable only through that dedicated action, alongside a
     * required {@link #preferredCandidateJustification}; does not itself advance any pipeline
     * stage. Null until the decision is made, and clearable back to null if reconsidered.
     */
    private String preferredApplicationId;

    private String preferredCandidateJustification;

    private String preferredCandidateMarkedBy;

    private LocalDateTime preferredCandidateMarkedAt;

    /**
     * The formal multi-party sign-off chain on the preferred candidate — register #122, mirroring
     * the real IDC appointment memo's RECOMMENDED BY / SUPPORTED BY / APPROVED BY block. A
     * separate, deliberately-later governance step on top of {@link #preferredApplicationId}:
     * marking a candidate preferred does not start this chain, someone with authority to do so
     * must explicitly start it (see {@code PreferredCandidateSignOffService}).
     */
    private SignOffStatus signOffStatus = SignOffStatus.NOT_STARTED;

    /** Which stage is currently pending; null when not started or finished. */
    private SignOffStage signOffStage;

    private List<SignOffHistoryEntry> signOffHistory = new ArrayList<>();

    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime updatedAt = LocalDateTime.now();

    /**
     * Ordered record of every submit / approve / reject action taken against this requisition.
     * Drives the approval timeline; empty until the requisition is first submitted.
     */
    private List<RequisitionApproval> approvalHistory = new ArrayList<>();

    public enum RequisitionStatus {
        DRAFT,
        SUBMITTED,
        PENDING_HR_APPROVAL,
        APPROVED,
        REJECTED
    }

    public void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    // Getters and Setters
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getJobTitle() { return jobTitle; }
    public void setJobTitle(String jobTitle) { this.jobTitle = jobTitle; }

    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public EmploymentType getEmploymentType() { return employmentType; }
    public void setEmploymentType(EmploymentType employmentType) { this.employmentType = employmentType; }

    public String getContractType() { return contractType; }
    public void setContractType(String contractType) { this.contractType = contractType; }

    public BigDecimal getSalaryMin() { return salaryMin; }
    public void setSalaryMin(BigDecimal salaryMin) { this.salaryMin = salaryMin; }

    public BigDecimal getSalaryMax() { return salaryMax; }
    public void setSalaryMax(BigDecimal salaryMax) { this.salaryMax = salaryMax; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getJustification() { return justification; }
    public void setJustification(String justification) { this.justification = justification; }

    public RequisitionStatus getStatus() { return status; }
    public void setStatus(RequisitionStatus status) { this.status = status; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }

    public String getHiringManagerId() { return hiringManagerId; }
    public void setHiringManagerId(String hiringManagerId) { this.hiringManagerId = hiringManagerId; }

    public List<String> getAssignedRecruiterIds() { return assignedRecruiterIds; }
    public void setAssignedRecruiterIds(List<String> assignedRecruiterIds) { this.assignedRecruiterIds = assignedRecruiterIds; }

    public List<String> getTeamMemberIds() { return teamMemberIds; }
    public void setTeamMemberIds(List<String> teamMemberIds) { this.teamMemberIds = teamMemberIds; }

    public String getPendingApproverId() { return pendingApproverId; }
    public void setPendingApproverId(String pendingApproverId) { this.pendingApproverId = pendingApproverId; }
    public String getHrApproverId() { return hrApproverId; }
    public void setHrApproverId(String hrApproverId) { this.hrApproverId = hrApproverId; }

    public String getExecutiveApproverId() { return executiveApproverId; }
    public void setExecutiveApproverId(String executiveApproverId) { this.executiveApproverId = executiveApproverId; }

    public String getJobProfileDocumentKey() { return jobProfileDocumentKey; }
    public void setJobProfileDocumentKey(String jobProfileDocumentKey) { this.jobProfileDocumentKey = jobProfileDocumentKey; }

    public String getJobProfileDocumentFilename() { return jobProfileDocumentFilename; }
    public void setJobProfileDocumentFilename(String jobProfileDocumentFilename) { this.jobProfileDocumentFilename = jobProfileDocumentFilename; }

    public String getJobProfileId() { return jobProfileId; }
    public void setJobProfileId(String jobProfileId) { this.jobProfileId = jobProfileId; }

    public Integer getJobProfileVersionNumber() { return jobProfileVersionNumber; }
    public void setJobProfileVersionNumber(Integer jobProfileVersionNumber) { this.jobProfileVersionNumber = jobProfileVersionNumber; }

    public String getJobGrade() { return jobGrade; }
    public void setJobGrade(String jobGrade) { this.jobGrade = jobGrade; }

    public String getOccupationalLevel() { return occupationalLevel; }
    public void setOccupationalLevel(String occupationalLevel) { this.occupationalLevel = occupationalLevel; }

    public String getContractDuration() { return contractDuration; }
    public void setContractDuration(String contractDuration) { this.contractDuration = contractDuration; }

    public List<RequisitionCompetency> getCompetencies() { return competencies; }
    public void setCompetencies(List<RequisitionCompetency> competencies) { this.competencies = competencies; }

    public String getRequiredCheckTypes() { return requiredCheckTypes; }
    public void setRequiredCheckTypes(String requiredCheckTypes) { this.requiredCheckTypes = requiredCheckTypes; }

    public Boolean getEnforceCheckCompletion() { return enforceCheckCompletion; }
    public void setEnforceCheckCompletion(Boolean enforceCheckCompletion) { this.enforceCheckCompletion = enforceCheckCompletion; }

    public Integer getRequiredReferenceCheckCount() { return requiredReferenceCheckCount; }
    public void setRequiredReferenceCheckCount(Integer requiredReferenceCheckCount) { this.requiredReferenceCheckCount = requiredReferenceCheckCount; }

    public Boolean getEnforcePsychometricCompletion() { return enforcePsychometricCompletion; }
    public void setEnforcePsychometricCompletion(Boolean enforcePsychometricCompletion) { this.enforcePsychometricCompletion = enforcePsychometricCompletion; }

    public Boolean getEnforceDelinquentCheckCompletion() { return enforceDelinquentCheckCompletion; }
    public void setEnforceDelinquentCheckCompletion(Boolean enforceDelinquentCheckCompletion) { this.enforceDelinquentCheckCompletion = enforceDelinquentCheckCompletion; }

    public Boolean getParallelApproval() { return parallelApproval; }
    public void setParallelApproval(Boolean parallelApproval) { this.parallelApproval = parallelApproval; }

    public Integer getTimeToHireTargetWorkingDays() { return timeToHireTargetWorkingDays; }
    public void setTimeToHireTargetWorkingDays(Integer timeToHireTargetWorkingDays) { this.timeToHireTargetWorkingDays = timeToHireTargetWorkingDays; }

    public LocalDateTime getApprovedAt() { return approvedAt; }
    public void setApprovedAt(LocalDateTime approvedAt) { this.approvedAt = approvedAt; }

    public LocalDateTime getFilledAt() { return filledAt; }
    public void setFilledAt(LocalDateTime filledAt) { this.filledAt = filledAt; }

    public LocalDateTime getKpiWarningIssuedAt() { return kpiWarningIssuedAt; }
    public void setKpiWarningIssuedAt(LocalDateTime kpiWarningIssuedAt) { this.kpiWarningIssuedAt = kpiWarningIssuedAt; }

    public String getPreferredApplicationId() { return preferredApplicationId; }
    public void setPreferredApplicationId(String preferredApplicationId) { this.preferredApplicationId = preferredApplicationId; }

    public String getPreferredCandidateJustification() { return preferredCandidateJustification; }
    public void setPreferredCandidateJustification(String preferredCandidateJustification) { this.preferredCandidateJustification = preferredCandidateJustification; }

    public String getPreferredCandidateMarkedBy() { return preferredCandidateMarkedBy; }
    public void setPreferredCandidateMarkedBy(String preferredCandidateMarkedBy) { this.preferredCandidateMarkedBy = preferredCandidateMarkedBy; }

    public LocalDateTime getPreferredCandidateMarkedAt() { return preferredCandidateMarkedAt; }
    public void setPreferredCandidateMarkedAt(LocalDateTime preferredCandidateMarkedAt) { this.preferredCandidateMarkedAt = preferredCandidateMarkedAt; }

    public SignOffStatus getSignOffStatus() { return signOffStatus; }
    public void setSignOffStatus(SignOffStatus signOffStatus) { this.signOffStatus = signOffStatus; }

    public SignOffStage getSignOffStage() { return signOffStage; }
    public void setSignOffStage(SignOffStage signOffStage) { this.signOffStage = signOffStage; }

    public List<SignOffHistoryEntry> getSignOffHistory() { return signOffHistory; }
    public void setSignOffHistory(List<SignOffHistoryEntry> signOffHistory) {
        this.signOffHistory = signOffHistory != null ? signOffHistory : new ArrayList<>();
    }

    /** Append a step to the sign-off history, tolerating a null list on legacy records. */
    public void recordSignOff(SignOffHistoryEntry entry) {
        if (this.signOffHistory == null) {
            this.signOffHistory = new ArrayList<>();
        }
        this.signOffHistory.add(entry);
    }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    public List<RequisitionApproval> getApprovalHistory() { return approvalHistory; }
    public void setApprovalHistory(List<RequisitionApproval> approvalHistory) {
        this.approvalHistory = approvalHistory != null ? approvalHistory : new ArrayList<>();
    }

    /** Append a step to the approval history, tolerating a null list on legacy records. */
    public void recordApproval(RequisitionApproval approval) {
        if (this.approvalHistory == null) {
            this.approvalHistory = new ArrayList<>();
        }
        this.approvalHistory.add(approval);
    }
}
