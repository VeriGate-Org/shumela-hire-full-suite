package com.arthmatic.shumelahire.repository.dynamo.items;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.*;

/**
 * DynamoDB item for the JobProfileVersion entity.
 *
 * Table keys:
 *   PK:  TENANT#{tenantId}
 *   SK:  JOBPROFILEVERSION#{id}
 *
 * GSI1 (all versions of one profile — fetch-all-then-sort-in-memory on versionNumber, same
 * convention as DynamoEmployeeDocumentRepository.findLatestByEmployeeAndType):
 *   GSI1PK: JOBPROFILEVERSION_PROFILE#{tenantId}#{jobProfileId}
 *   GSI1SK: JOBPROFILEVERSION#{versionNumber}
 */
@DynamoDbBean
public class JobProfileVersionItem {

    private String pk;
    private String sk;
    private String gsi1pk;
    private String gsi1sk;

    private String id;
    private String tenantId;
    private String jobProfileId;
    private String versionNumber;
    private String title;
    private String department;
    private String description;
    private String requirements;
    private String responsibilities;
    private String qualifications;
    private String reportingTo;
    private String division;
    private String managesOthers;
    private String occupationalLevel;
    private String jobFamily;
    private String jobGrade;
    private String levelOfWork;
    private String criticalCoreScarceRole;
    private String jobAnalyst;
    private String subjectMatterExperts;
    private String assessmentBatteryAndNorm;
    private String keyPerformanceAreasJson;
    private String basicRequirementsJson;
    private String ucfCompetencyProfileJson;
    private String changedByUserId;
    private String changedByName;
    private String changeReason;
    private String createdAt;

    @DynamoDbPartitionKey
    @DynamoDbAttribute("PK")
    public String getPk() { return pk; }
    public void setPk(String pk) { this.pk = pk; }

    @DynamoDbSortKey
    @DynamoDbAttribute("SK")
    public String getSk() { return sk; }
    public void setSk(String sk) { this.sk = sk; }

    @DynamoDbSecondaryPartitionKey(indexNames = "GSI1")
    @DynamoDbAttribute("GSI1PK")
    public String getGsi1pk() { return gsi1pk; }
    public void setGsi1pk(String gsi1pk) { this.gsi1pk = gsi1pk; }

    @DynamoDbSecondarySortKey(indexNames = "GSI1")
    @DynamoDbAttribute("GSI1SK")
    public String getGsi1sk() { return gsi1sk; }
    public void setGsi1sk(String gsi1sk) { this.gsi1sk = gsi1sk; }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }

    public String getJobProfileId() { return jobProfileId; }
    public void setJobProfileId(String jobProfileId) { this.jobProfileId = jobProfileId; }

    public String getVersionNumber() { return versionNumber; }
    public void setVersionNumber(String versionNumber) { this.versionNumber = versionNumber; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getRequirements() { return requirements; }
    public void setRequirements(String requirements) { this.requirements = requirements; }

    public String getResponsibilities() { return responsibilities; }
    public void setResponsibilities(String responsibilities) { this.responsibilities = responsibilities; }

    public String getQualifications() { return qualifications; }
    public void setQualifications(String qualifications) { this.qualifications = qualifications; }

    public String getReportingTo() { return reportingTo; }
    public void setReportingTo(String reportingTo) { this.reportingTo = reportingTo; }

    public String getDivision() { return division; }
    public void setDivision(String division) { this.division = division; }

    public String getManagesOthers() { return managesOthers; }
    public void setManagesOthers(String managesOthers) { this.managesOthers = managesOthers; }

    public String getOccupationalLevel() { return occupationalLevel; }
    public void setOccupationalLevel(String occupationalLevel) { this.occupationalLevel = occupationalLevel; }

    public String getJobFamily() { return jobFamily; }
    public void setJobFamily(String jobFamily) { this.jobFamily = jobFamily; }

    public String getJobGrade() { return jobGrade; }
    public void setJobGrade(String jobGrade) { this.jobGrade = jobGrade; }

    public String getLevelOfWork() { return levelOfWork; }
    public void setLevelOfWork(String levelOfWork) { this.levelOfWork = levelOfWork; }

    public String getCriticalCoreScarceRole() { return criticalCoreScarceRole; }
    public void setCriticalCoreScarceRole(String criticalCoreScarceRole) { this.criticalCoreScarceRole = criticalCoreScarceRole; }

    public String getJobAnalyst() { return jobAnalyst; }
    public void setJobAnalyst(String jobAnalyst) { this.jobAnalyst = jobAnalyst; }

    public String getSubjectMatterExperts() { return subjectMatterExperts; }
    public void setSubjectMatterExperts(String subjectMatterExperts) { this.subjectMatterExperts = subjectMatterExperts; }

    public String getAssessmentBatteryAndNorm() { return assessmentBatteryAndNorm; }
    public void setAssessmentBatteryAndNorm(String assessmentBatteryAndNorm) { this.assessmentBatteryAndNorm = assessmentBatteryAndNorm; }

    public String getKeyPerformanceAreasJson() { return keyPerformanceAreasJson; }
    public void setKeyPerformanceAreasJson(String keyPerformanceAreasJson) { this.keyPerformanceAreasJson = keyPerformanceAreasJson; }

    public String getBasicRequirementsJson() { return basicRequirementsJson; }
    public void setBasicRequirementsJson(String basicRequirementsJson) { this.basicRequirementsJson = basicRequirementsJson; }

    public String getUcfCompetencyProfileJson() { return ucfCompetencyProfileJson; }
    public void setUcfCompetencyProfileJson(String ucfCompetencyProfileJson) { this.ucfCompetencyProfileJson = ucfCompetencyProfileJson; }

    public String getChangedByUserId() { return changedByUserId; }
    public void setChangedByUserId(String changedByUserId) { this.changedByUserId = changedByUserId; }

    public String getChangedByName() { return changedByName; }
    public void setChangedByName(String changedByName) { this.changedByName = changedByName; }

    public String getChangeReason() { return changeReason; }
    public void setChangeReason(String changeReason) { this.changeReason = changeReason; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
}
