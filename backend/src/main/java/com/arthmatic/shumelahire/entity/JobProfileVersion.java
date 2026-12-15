package com.arthmatic.shumelahire.entity;

import java.time.LocalDateTime;
import java.util.List;

/**
 * One immutable content snapshot of a {@link JobProfile}. Every edit creates a new row at
 * {@code versionNumber + 1} rather than mutating an existing one — same append-only-by-new-row
 * pattern as {@code EmployeeDocument}'s versioning. The full history of these rows for one
 * profile *is* the audit trail: each already carries who changed it, when, and why, so there is
 * no separate change-log structure.
 */
public class JobProfileVersion extends TenantAwareEntity {

    private String id;

    private String jobProfileId;

    private Integer versionNumber;

    private String title;

    private String department;

    private String description;

    private String requirements;

    private String responsibilities;

    private String qualifications;

    private String reportingTo;

    private String division;

    private Boolean managesOthers;

    private String occupationalLevel;

    private String jobFamily;

    private String jobGrade;

    private String levelOfWork;

    private String criticalCoreScarceRole;

    private String jobAnalyst;

    private String subjectMatterExperts;

    private String assessmentBatteryAndNorm;

    private List<JobProfileKpaEntry> keyPerformanceAreas;

    private List<JobProfileRequirementRow> basicRequirements;

    private List<JobProfileCompetencyRating> ucfCompetencyProfile;

    private String changedByUserId;

    private String changedByName;

    private String changeReason;

    private LocalDateTime createdAt = LocalDateTime.now();

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getJobProfileId() { return jobProfileId; }
    public void setJobProfileId(String jobProfileId) { this.jobProfileId = jobProfileId; }

    public Integer getVersionNumber() { return versionNumber; }
    public void setVersionNumber(Integer versionNumber) { this.versionNumber = versionNumber; }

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

    public Boolean getManagesOthers() { return managesOthers; }
    public void setManagesOthers(Boolean managesOthers) { this.managesOthers = managesOthers; }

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

    public List<JobProfileKpaEntry> getKeyPerformanceAreas() { return keyPerformanceAreas; }
    public void setKeyPerformanceAreas(List<JobProfileKpaEntry> keyPerformanceAreas) { this.keyPerformanceAreas = keyPerformanceAreas; }

    public List<JobProfileRequirementRow> getBasicRequirements() { return basicRequirements; }
    public void setBasicRequirements(List<JobProfileRequirementRow> basicRequirements) { this.basicRequirements = basicRequirements; }

    public List<JobProfileCompetencyRating> getUcfCompetencyProfile() { return ucfCompetencyProfile; }
    public void setUcfCompetencyProfile(List<JobProfileCompetencyRating> ucfCompetencyProfile) { this.ucfCompetencyProfile = ucfCompetencyProfile; }

    public String getChangedByUserId() { return changedByUserId; }
    public void setChangedByUserId(String changedByUserId) { this.changedByUserId = changedByUserId; }

    public String getChangedByName() { return changedByName; }
    public void setChangedByName(String changedByName) { this.changedByName = changedByName; }

    public String getChangeReason() { return changeReason; }
    public void setChangeReason(String changeReason) { this.changeReason = changeReason; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
