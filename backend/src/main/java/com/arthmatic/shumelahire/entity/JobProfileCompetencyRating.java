package com.arthmatic.shumelahire.entity;

/**
 * One rating in the UCF Competency Profile (Behavioural) — a fixed 12-item standard behavioural
 * framework, not user-authored categories. {@link #competencyName} is a free string rather than an
 * enum so it matches the frontend's plain UCF_COMPETENCIES array instead of duplicating the same
 * 12-name list in two languages.
 */
public class JobProfileCompetencyRating {

    /** Distinct from {@link JobProfileRequirementRow.Rating} — "Important" is not "Desirable". */
    public enum Rating { ESSENTIAL, IMPORTANT }

    private String competencyName;

    private Rating rating;

    public String getCompetencyName() { return competencyName; }
    public void setCompetencyName(String competencyName) { this.competencyName = competencyName; }

    public Rating getRating() { return rating; }
    public void setRating(Rating rating) { this.rating = rating; }
}
