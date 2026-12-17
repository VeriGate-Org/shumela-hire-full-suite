package com.arthmatic.shumelahire.entity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

/**
 * A reusable, recruitment-scoped document — register item #56. Built up once, picked from
 * instead of re-uploaded from a local disk every time. Modeled field-for-field on
 * {@link CompanyDocument} (the closest existing reusable-library precedent), but under the
 * recruitment module rather than HR/admin — a {@code CompanyDocument} category doesn't fit an
 * interview guide, and {@code CompanyDocument}'s publish/acknowledge workflow doesn't apply here.
 * <p>
 * Always-latest versioning: uploading a new version replaces the file and bumps {@code version}
 * in place (same {@code id}) rather than creating a new library entry — every {@code Interview}
 * already pointing at this item's id picks up the new file, intentionally not pinned the way
 * {@code Requisition.jobProfileId}/{@code jobProfileVersionNumber} pin a Job Profile version.
 */
public class DocumentLibraryItem extends TenantAwareEntity {

    private String id;

    @NotBlank(message = "Title is required")
    private String title;

    private String description;

    @NotNull(message = "Category is required")
    private DocumentLibraryCategory category;

    @NotBlank(message = "Filename is required")
    private String filename;

    @NotBlank(message = "Storage key is required")
    private String storageKey;

    private Long fileSize;

    private String contentType;

    private Integer version = 1;

    private Boolean isActive = true;

    private String uploadedBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    public DocumentLibraryItem() {
        this.createdAt = LocalDateTime.now();
    }

    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public DocumentLibraryCategory getCategory() { return category; }
    public void setCategory(DocumentLibraryCategory category) { this.category = category; }

    public String getFilename() { return filename; }
    public void setFilename(String filename) { this.filename = filename; }

    public String getStorageKey() { return storageKey; }
    public void setStorageKey(String storageKey) { this.storageKey = storageKey; }

    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }

    public String getContentType() { return contentType; }
    public void setContentType(String contentType) { this.contentType = contentType; }

    public Integer getVersion() { return version; }
    public void setVersion(Integer version) { this.version = version; }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }

    public String getUploadedBy() { return uploadedBy; }
    public void setUploadedBy(String uploadedBy) { this.uploadedBy = uploadedBy; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
}
