package com.arthmatic.shumelahire.service.scoring;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins the exact percentages read off the real IDC "TA Integrated Matrix" template's weighting
 * table, and the EE-category-to-band resolution {@code CandidateComparisonService} relies on.
 */
class RequisitionBandWeightsTest {

    @Test
    @DisplayName("S/A/P-Band (STANDARD): Qualifications 10 / Experience 25 / Assessments 20 / Interview 45")
    void standardBandWeights() {
        RequisitionBandWeights.Weights weights = RequisitionBandWeights.forBand(RequisitionBand.STANDARD);

        assertThat(weights.qualifications()).isEqualTo(0.10);
        assertThat(weights.experience()).isEqualTo(0.25);
        assertThat(weights.assessments()).isEqualTo(0.20);
        assertThat(weights.interview()).isEqualTo(0.45);
    }

    @Test
    @DisplayName("M-Band: Qualifications 10 / Experience 20 / Assessments 30 / Interview 40")
    void managementBandWeights() {
        RequisitionBandWeights.Weights weights = RequisitionBandWeights.forBand(RequisitionBand.MANAGEMENT);

        assertThat(weights.qualifications()).isEqualTo(0.10);
        assertThat(weights.experience()).isEqualTo(0.20);
        assertThat(weights.assessments()).isEqualTo(0.30);
        assertThat(weights.interview()).isEqualTo(0.40);
    }

    @Test
    @DisplayName("Heads: Qualifications 10 / Experience 20 / Assessments 40 / Interview 30")
    void executiveBandWeights() {
        RequisitionBandWeights.Weights weights = RequisitionBandWeights.forBand(RequisitionBand.EXECUTIVE);

        assertThat(weights.qualifications()).isEqualTo(0.10);
        assertThat(weights.experience()).isEqualTo(0.20);
        assertThat(weights.assessments()).isEqualTo(0.40);
        assertThat(weights.interview()).isEqualTo(0.30);
    }

    @Test
    @DisplayName("every band's four weights sum to exactly 1.0")
    void everyBandSumsToOne() {
        for (RequisitionBand band : RequisitionBand.values()) {
            RequisitionBandWeights.Weights weights = RequisitionBandWeights.forBand(band);
            double sum = weights.qualifications() + weights.experience() + weights.assessments() + weights.interview();
            assertThat(sum).isCloseTo(1.0, org.assertj.core.data.Offset.offset(0.0001));
        }
    }

    @Test
    @DisplayName("weights refuse to be constructed if they do not sum to 1.0")
    void weightsRefuseBadSum() {
        assertThrows(IllegalArgumentException.class,
                () -> new RequisitionBandWeights.Weights(0.10, 0.25, 0.20, 0.40));
    }

    @Test
    @DisplayName("occupational level resolves to EXECUTIVE for Top Management")
    void topManagementIsExecutive() {
        assertThat(RequisitionBand.fromOccupationalLevel("Top Management")).isEqualTo(RequisitionBand.EXECUTIVE);
    }

    @Test
    @DisplayName("occupational level resolves to MANAGEMENT for Senior Management")
    void seniorManagementIsManagement() {
        assertThat(RequisitionBand.fromOccupationalLevel("Senior Management")).isEqualTo(RequisitionBand.MANAGEMENT);
    }

    @Test
    @DisplayName("occupational level resolves to STANDARD for Professionally Qualified, and for null")
    void professionallyQualifiedAndNullAreStandard() {
        assertThat(RequisitionBand.fromOccupationalLevel("Professionally Qualified")).isEqualTo(RequisitionBand.STANDARD);
        assertThat(RequisitionBand.fromOccupationalLevel(null)).isEqualTo(RequisitionBand.STANDARD);
    }
}
