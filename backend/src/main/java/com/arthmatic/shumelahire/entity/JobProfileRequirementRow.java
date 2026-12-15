package com.arthmatic.shumelahire.entity;

/**
 * One row in one of the five fixed "Basic Requirements for the Role" sub-tables on a
 * {@link JobProfileVersion}. Modeled as one flat list tagged with {@link #category} (mirrors
 * {@link JobProfileKpaEntry}'s flat-list shape) rather than five separate list fields.
 */
public class JobProfileRequirementRow {

    public enum RequirementCategory {
        FORMAL_QUALIFICATION, PROFESSIONAL_BODY_REGISTRATION, WORK_EXPERIENCE,
        JOB_RELATED_KNOWLEDGE, JOB_RELATED_SKILLS
    }

    public enum Rating { ESSENTIAL, DESIRABLE }

    private RequirementCategory category;

    private String text;

    private Rating rating;

    private Integer sortOrder = 0;

    public RequirementCategory getCategory() { return category; }
    public void setCategory(RequirementCategory category) { this.category = category; }

    public String getText() { return text; }
    public void setText(String text) { this.text = text; }

    public Rating getRating() { return rating; }
    public void setRating(Rating rating) { this.rating = rating; }

    public Integer getSortOrder() { return sortOrder; }
    public void setSortOrder(Integer sortOrder) { this.sortOrder = sortOrder; }
}
