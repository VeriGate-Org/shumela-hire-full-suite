package com.arthmatic.shumelahire.entity;

import java.time.LocalDateTime;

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

    public String getChangedByUserId() { return changedByUserId; }
    public void setChangedByUserId(String changedByUserId) { this.changedByUserId = changedByUserId; }

    public String getChangedByName() { return changedByName; }
    public void setChangedByName(String changedByName) { this.changedByName = changedByName; }

    public String getChangeReason() { return changeReason; }
    public void setChangeReason(String changeReason) { this.changeReason = changeReason; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
