package com.arthmatic.shumelahire.repository.dynamo.items;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.*;

import java.util.List;

/**
 * DynamoDB item for the Requisition entity.
 *
 * Table keys:
 *   PK:  TENANT#{tenantId}
 *   SK:  REQUISITION#{id}
 *
 * GSI1 (status + createdAt sort):
 *   GSI1PK: REQ_STATUS#{tenantId}#{status}
 *   GSI1SK: REQUISITION#{createdAt}
 *
 * GSI2 (FK lookup — created by):
 *   GSI2PK: REQ_CREATOR#{tenantId}#{createdBy}
 *   GSI2SK: REQUISITION#{id}
 *
 * GSI6 (date range — creation date):
 *   GSI6PK: REQ_DATE#{tenantId}
 *   GSI6SK: REQUISITION#{createdAt}
 */
@DynamoDbBean
public class RequisitionItem {

    private String pk;
    private String sk;
    private String gsi1pk;
    private String gsi1sk;
    private String gsi2pk;
    private String gsi2sk;
    private String gsi6pk;
    private String gsi6sk;

    // Entity fields
    private String id;
    private String tenantId;
    private String jobTitle;
    private String department;
    private String location;
    private String employmentType;

    private String contractType;
    private String salaryMin;
    private String salaryMax;
    private String description;
    private String justification;
    private String status;
    private String createdBy;
    private String hiringManagerId;
    // Stored as a native DynamoDB list, following JobPostingItem/ReportScheduleItem — no JSON encoding.
    private List<String> assignedRecruiterIds;
    private List<String> teamMemberIds;
    private String pendingApproverId;
    private String hrApproverId;
    private String executiveApproverId;
    private String jobProfileDocumentKey;
    private String jobProfileDocumentFilename;
    private String jobProfileId;
    private String jobProfileVersionNumber;
    private String jobGrade;
    private String occupationalLevel;
    private String contractDuration;
    private String requiredCheckTypes;
    private String enforceCheckCompletion;
    private String parallelApproval;
    private String timeToHireTargetWorkingDays;
    private String requiredReferenceCheckCount;
    private String enforcePsychometricCompletion;
    private String enforceDelinquentCheckCompletion;
    private String approvedAt;
    private String filledAt;
    private String kpiWarningIssuedAt;
    private String preferredApplicationId;
    private String preferredCandidateJustification;
    private String preferredCandidateMarkedBy;
    private String preferredCandidateMarkedAt;
    private String signOffStatus;
    private String signOffStage;
    /** Sign-off chain history, serialised as JSON — register #122. */
    private String signOffHistoryJson;
    private String createdAt;
    private String updatedAt;
    /** Approval chain history, serialised as JSON. Null on records predating delegation routing. */
    private String approvalHistoryJson;
    /** Leadership/technical/behavioural competencies, serialised as JSON — register #45. */
    private String competenciesJson;

    // ── Table keys ───────────────────────────────────────────────────────────

    @DynamoDbPartitionKey
    @DynamoDbAttribute("PK")
    public String getPk() { return pk; }
    public void setPk(String pk) { this.pk = pk; }

    @DynamoDbSortKey
    @DynamoDbAttribute("SK")
    public String getSk() { return sk; }
    public void setSk(String sk) { this.sk = sk; }

    // ── GSI1: Status query, sorted by createdAt ─────────────────────────────

    @DynamoDbSecondaryPartitionKey(indexNames = "GSI1")
    @DynamoDbAttribute("GSI1PK")
    public String getGsi1pk() { return gsi1pk; }
    public void setGsi1pk(String gsi1pk) { this.gsi1pk = gsi1pk; }

    @DynamoDbSecondarySortKey(indexNames = "GSI1")
    @DynamoDbAttribute("GSI1SK")
    public String getGsi1sk() { return gsi1sk; }
    public void setGsi1sk(String gsi1sk) { this.gsi1sk = gsi1sk; }

    // ── GSI2: FK lookup — created by ────────────────────────────────────────

    @DynamoDbSecondaryPartitionKey(indexNames = "GSI2")
    @DynamoDbAttribute("GSI2PK")
    public String getGsi2pk() { return gsi2pk; }
    public void setGsi2pk(String gsi2pk) { this.gsi2pk = gsi2pk; }

    @DynamoDbSecondarySortKey(indexNames = "GSI2")
    @DynamoDbAttribute("GSI2SK")
    public String getGsi2sk() { return gsi2sk; }
    public void setGsi2sk(String gsi2sk) { this.gsi2sk = gsi2sk; }

    // ── GSI6: Date range — creation date ────────────────────────────────────

    @DynamoDbSecondaryPartitionKey(indexNames = "GSI6")
    @DynamoDbAttribute("GSI6PK")
    public String getGsi6pk() { return gsi6pk; }
    public void setGsi6pk(String gsi6pk) { this.gsi6pk = gsi6pk; }

    @DynamoDbSecondarySortKey(indexNames = "GSI6")
    @DynamoDbAttribute("GSI6SK")
    public String getGsi6sk() { return gsi6sk; }
    public void setGsi6sk(String gsi6sk) { this.gsi6sk = gsi6sk; }

    // ── Entity fields ────────────────────────────────────────────────────────

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }

    public String getJobTitle() { return jobTitle; }
    public void setJobTitle(String jobTitle) { this.jobTitle = jobTitle; }

    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public String getEmploymentType() { return employmentType; }
    public void setEmploymentType(String employmentType) { this.employmentType = employmentType; }

    public String getContractType() { return contractType; }
    public void setContractType(String contractType) { this.contractType = contractType; }

    public String getSalaryMin() { return salaryMin; }
    public void setSalaryMin(String salaryMin) { this.salaryMin = salaryMin; }

    public String getSalaryMax() { return salaryMax; }
    public void setSalaryMax(String salaryMax) { this.salaryMax = salaryMax; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getJustification() { return justification; }
    public void setJustification(String justification) { this.justification = justification; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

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

    public String getJobProfileVersionNumber() { return jobProfileVersionNumber; }
    public void setJobProfileVersionNumber(String jobProfileVersionNumber) { this.jobProfileVersionNumber = jobProfileVersionNumber; }

    public String getJobGrade() { return jobGrade; }
    public void setJobGrade(String jobGrade) { this.jobGrade = jobGrade; }

    public String getOccupationalLevel() { return occupationalLevel; }
    public void setOccupationalLevel(String occupationalLevel) { this.occupationalLevel = occupationalLevel; }

    public String getContractDuration() { return contractDuration; }
    public void setContractDuration(String contractDuration) { this.contractDuration = contractDuration; }

    public String getRequiredCheckTypes() { return requiredCheckTypes; }
    public void setRequiredCheckTypes(String requiredCheckTypes) { this.requiredCheckTypes = requiredCheckTypes; }

    public String getEnforceCheckCompletion() { return enforceCheckCompletion; }
    public void setEnforceCheckCompletion(String enforceCheckCompletion) { this.enforceCheckCompletion = enforceCheckCompletion; }

    public String getParallelApproval() { return parallelApproval; }
    public void setParallelApproval(String parallelApproval) { this.parallelApproval = parallelApproval; }

    public String getTimeToHireTargetWorkingDays() { return timeToHireTargetWorkingDays; }
    public void setTimeToHireTargetWorkingDays(String timeToHireTargetWorkingDays) { this.timeToHireTargetWorkingDays = timeToHireTargetWorkingDays; }

    public String getRequiredReferenceCheckCount() { return requiredReferenceCheckCount; }
    public void setRequiredReferenceCheckCount(String requiredReferenceCheckCount) { this.requiredReferenceCheckCount = requiredReferenceCheckCount; }

    public String getEnforcePsychometricCompletion() { return enforcePsychometricCompletion; }
    public void setEnforcePsychometricCompletion(String enforcePsychometricCompletion) { this.enforcePsychometricCompletion = enforcePsychometricCompletion; }

    public String getEnforceDelinquentCheckCompletion() { return enforceDelinquentCheckCompletion; }
    public void setEnforceDelinquentCheckCompletion(String enforceDelinquentCheckCompletion) { this.enforceDelinquentCheckCompletion = enforceDelinquentCheckCompletion; }

    public String getApprovedAt() { return approvedAt; }
    public void setApprovedAt(String approvedAt) { this.approvedAt = approvedAt; }

    public String getFilledAt() { return filledAt; }
    public void setFilledAt(String filledAt) { this.filledAt = filledAt; }

    public String getKpiWarningIssuedAt() { return kpiWarningIssuedAt; }
    public void setKpiWarningIssuedAt(String kpiWarningIssuedAt) { this.kpiWarningIssuedAt = kpiWarningIssuedAt; }

    public String getPreferredApplicationId() { return preferredApplicationId; }
    public void setPreferredApplicationId(String preferredApplicationId) { this.preferredApplicationId = preferredApplicationId; }

    public String getPreferredCandidateJustification() { return preferredCandidateJustification; }
    public void setPreferredCandidateJustification(String preferredCandidateJustification) { this.preferredCandidateJustification = preferredCandidateJustification; }

    public String getPreferredCandidateMarkedBy() { return preferredCandidateMarkedBy; }
    public void setPreferredCandidateMarkedBy(String preferredCandidateMarkedBy) { this.preferredCandidateMarkedBy = preferredCandidateMarkedBy; }

    public String getPreferredCandidateMarkedAt() { return preferredCandidateMarkedAt; }
    public void setPreferredCandidateMarkedAt(String preferredCandidateMarkedAt) { this.preferredCandidateMarkedAt = preferredCandidateMarkedAt; }

    public String getSignOffStatus() { return signOffStatus; }
    public void setSignOffStatus(String signOffStatus) { this.signOffStatus = signOffStatus; }

    public String getSignOffStage() { return signOffStage; }
    public void setSignOffStage(String signOffStage) { this.signOffStage = signOffStage; }

    @DynamoDbAttribute("signOffHistoryJson")
    public String getSignOffHistoryJson() { return signOffHistoryJson; }
    public void setSignOffHistoryJson(String signOffHistoryJson) { this.signOffHistoryJson = signOffHistoryJson; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }

    @DynamoDbAttribute("approvalHistoryJson")
    public String getApprovalHistoryJson() { return approvalHistoryJson; }
    public void setApprovalHistoryJson(String approvalHistoryJson) { this.approvalHistoryJson = approvalHistoryJson; }

    @DynamoDbAttribute("competenciesJson")
    public String getCompetenciesJson() { return competenciesJson; }
    public void setCompetenciesJson(String competenciesJson) { this.competenciesJson = competenciesJson; }
}
