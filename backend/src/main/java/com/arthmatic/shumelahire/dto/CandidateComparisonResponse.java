package com.arthmatic.shumelahire.dto;

import com.arthmatic.shumelahire.service.scoring.RecommendationBand;
import com.arthmatic.shumelahire.service.scoring.RequisitionBand;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Side-by-side candidate comparison for one requisition — the real IDC "TA Integrated Matrix"
 * template's "Totals" sheet, translated into ShumelaHire's own data. Only candidates with at
 * least one {@code Interview} record are included, matching what was actually asked for: "all the
 * candidates that were interviewed for a certain requisition."
 */
public class CandidateComparisonResponse {

    private String requisitionId;
    private String jobTitle;
    private RequisitionBand band;
    private double qualificationsWeight;
    private double experienceWeight;
    private double assessmentsWeight;
    private double interviewWeight;

    /** True when {@code Requisition.occupationalLevel} is unset, so the band above (and its
     *  weights) fell back to {@code STANDARD} rather than being read off a real value. */
    private boolean bandWeightingDefaulted;

    private List<CandidateRow> candidates;

    private String preferredApplicationId;
    private String preferredCandidateJustification;
    private String preferredCandidateMarkedBy;
    private LocalDateTime preferredCandidateMarkedAt;

    /** One category's contribution to a candidate's Overall Score. {@code rawValue} is on the
     *  category's own native scale (0-100 for Qualifications/Experience, 1-5 for Assessments and
     *  Interview) so the UI can show something a reviewer recognises, not just a normalised
     *  fraction. Null/{@code available=false} when that category has no data yet for this
     *  candidate — never a fabricated zero. */
    public record CategoryScore(Double rawValue, String rawScale, double weight, boolean available,
                                 String unavailableReason) {
    }

    public record CandidateRow(String applicationId, String candidateName,
                                String gender, String race, String disabilityStatus,
                                CategoryScore qualifications, CategoryScore experience,
                                CategoryScore assessments, CategoryScore interview,
                                Double overallScorePercent, RecommendationBand recommendationBand,
                                double scoredWeightFraction, boolean preferred) {
    }

    public String getRequisitionId() { return requisitionId; }
    public void setRequisitionId(String requisitionId) { this.requisitionId = requisitionId; }

    public String getJobTitle() { return jobTitle; }
    public void setJobTitle(String jobTitle) { this.jobTitle = jobTitle; }

    public RequisitionBand getBand() { return band; }
    public void setBand(RequisitionBand band) { this.band = band; }

    public double getQualificationsWeight() { return qualificationsWeight; }
    public void setQualificationsWeight(double qualificationsWeight) { this.qualificationsWeight = qualificationsWeight; }

    public double getExperienceWeight() { return experienceWeight; }
    public void setExperienceWeight(double experienceWeight) { this.experienceWeight = experienceWeight; }

    public double getAssessmentsWeight() { return assessmentsWeight; }
    public void setAssessmentsWeight(double assessmentsWeight) { this.assessmentsWeight = assessmentsWeight; }

    public double getInterviewWeight() { return interviewWeight; }
    public void setInterviewWeight(double interviewWeight) { this.interviewWeight = interviewWeight; }

    public boolean isBandWeightingDefaulted() { return bandWeightingDefaulted; }
    public void setBandWeightingDefaulted(boolean bandWeightingDefaulted) { this.bandWeightingDefaulted = bandWeightingDefaulted; }

    public List<CandidateRow> getCandidates() { return candidates; }
    public void setCandidates(List<CandidateRow> candidates) { this.candidates = candidates; }

    public String getPreferredApplicationId() { return preferredApplicationId; }
    public void setPreferredApplicationId(String preferredApplicationId) { this.preferredApplicationId = preferredApplicationId; }

    public String getPreferredCandidateJustification() { return preferredCandidateJustification; }
    public void setPreferredCandidateJustification(String preferredCandidateJustification) { this.preferredCandidateJustification = preferredCandidateJustification; }

    public String getPreferredCandidateMarkedBy() { return preferredCandidateMarkedBy; }
    public void setPreferredCandidateMarkedBy(String preferredCandidateMarkedBy) { this.preferredCandidateMarkedBy = preferredCandidateMarkedBy; }

    public LocalDateTime getPreferredCandidateMarkedAt() { return preferredCandidateMarkedAt; }
    public void setPreferredCandidateMarkedAt(LocalDateTime preferredCandidateMarkedAt) { this.preferredCandidateMarkedAt = preferredCandidateMarkedAt; }
}
