package com.arthmatic.shumelahire.service.scoring;

/**
 * Role-seniority band driving {@link CandidateComparisonService}'s category weights — the real
 * IDC "TA Integrated Matrix" template's S-Band/A-Band/P-Band/M-Band/Heads columns. S/A/P-Band
 * share identical weights in the source template, so they collapse into one {@code STANDARD}
 * band here rather than three indistinguishable entries.
 */
public enum RequisitionBand {
    STANDARD,
    MANAGEMENT,
    EXECUTIVE;

    /**
     * Resolved from {@code Requisition.occupationalLevel}'s free text, using the same
     * Employment-Equity-category vocabulary and {@code contains}-on-lowercase convention
     * {@link com.arthmatic.shumelahire.service.JobPostingService#experienceLevelFor} already
     * established for that same field. Anything unrecognised, or no level at all, is
     * {@code STANDARD} — the template's own most common case.
     */
    public static RequisitionBand fromOccupationalLevel(String occupationalLevel) {
        if (occupationalLevel == null) {
            return STANDARD;
        }
        String level = occupationalLevel.toLowerCase();
        if (level.contains("top")) return EXECUTIVE;
        if (level.contains("senior")) return MANAGEMENT;
        return STANDARD;
    }
}
