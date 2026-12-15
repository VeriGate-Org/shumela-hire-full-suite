package com.arthmatic.shumelahire.entity;

import java.time.LocalDateTime;

/**
 * Header record for a reusable, versioned job-profile library entry. Content lives on
 * {@link JobProfileVersion} rows — this holds identity, ownership, and a pointer to the live
 * version, plus denormalized {@code title}/{@code department} so the library picker can render
 * without hydrating a version row per profile.
 *
 * <p>Distinct from {@code Requisition.jobProfileDocumentKey}/{@code jobProfileDocumentFilename},
 * which remains the "attach one ad-hoc file to this requisition" feature. This is the library a
 * requisition can instead be built *from*, via {@code Requisition.jobProfileId}.
 */
public class JobProfile extends TenantAwareEntity {

    private String id;

    private String title;

    private String department;

    /** Denormalized from the current version, same as title/department, for the library list's badge. */
    private String jobGrade;

    /** Pointer to the live {@link JobProfileVersion#getVersionNumber()}. */
    private Integer currentVersionNumber;

    private JobProfileStatus status = JobProfileStatus.ACTIVE;

    /** User id of the HCBP (HR_MANAGER/ADMIN) who owns this library entry. */
    private String ownerUserId;

    private String createdBy;

    private LocalDateTime createdAt = LocalDateTime.now();

    private LocalDateTime updatedAt = LocalDateTime.now();

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDepartment() { return department; }
    public void setDepartment(String department) { this.department = department; }

    public String getJobGrade() { return jobGrade; }
    public void setJobGrade(String jobGrade) { this.jobGrade = jobGrade; }

    public Integer getCurrentVersionNumber() { return currentVersionNumber; }
    public void setCurrentVersionNumber(Integer currentVersionNumber) { this.currentVersionNumber = currentVersionNumber; }

    public JobProfileStatus getStatus() { return status; }
    public void setStatus(JobProfileStatus status) { this.status = status; }

    public String getOwnerUserId() { return ownerUserId; }
    public void setOwnerUserId(String ownerUserId) { this.ownerUserId = ownerUserId; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
