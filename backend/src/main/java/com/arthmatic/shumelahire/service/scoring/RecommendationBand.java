package com.arthmatic.shumelahire.service.scoring;

/**
 * The real IDC "TA Integrated Matrix" template's fixed 4-tier recommendation band, read directly
 * off a candidate's Overall Score percentage — from the template's "Totals" sheet.
 */
public enum RecommendationBand {
    NOT_RECOMMENDED("Not Recommended"),
    RECOMMENDED_WITH_RESERVATION("Recommended with Reservation"),
    RECOMMENDED("Recommended"),
    STRONGLY_RECOMMENDED("Strongly Recommended");

    private final String displayName;

    RecommendationBand(String displayName) {
        this.displayName = displayName;
    }

    public String getDisplayName() {
        return displayName;
    }

    /** {@code overallScorePercent} is 0-100. */
    public static RecommendationBand fromOverallScorePercent(double overallScorePercent) {
        if (overallScorePercent < 40) return NOT_RECOMMENDED;
        if (overallScorePercent < 60) return RECOMMENDED_WITH_RESERVATION;
        if (overallScorePercent < 80) return RECOMMENDED;
        return STRONGLY_RECOMMENDED;
    }
}
