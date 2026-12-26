package com.arthmatic.shumelahire.service.scoring;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Pins the real IDC "TA Integrated Matrix" template's fixed 4-tier recommendation band. */
class RecommendationBandTest {

    @Test
    @DisplayName("0-39% is Not Recommended")
    void notRecommended() {
        assertThat(RecommendationBand.fromOverallScorePercent(0)).isEqualTo(RecommendationBand.NOT_RECOMMENDED);
        assertThat(RecommendationBand.fromOverallScorePercent(39.9)).isEqualTo(RecommendationBand.NOT_RECOMMENDED);
    }

    @Test
    @DisplayName("40-59% is Recommended with Reservation")
    void recommendedWithReservation() {
        assertThat(RecommendationBand.fromOverallScorePercent(40)).isEqualTo(RecommendationBand.RECOMMENDED_WITH_RESERVATION);
        assertThat(RecommendationBand.fromOverallScorePercent(59.9)).isEqualTo(RecommendationBand.RECOMMENDED_WITH_RESERVATION);
    }

    @Test
    @DisplayName("60-79% is Recommended")
    void recommended() {
        assertThat(RecommendationBand.fromOverallScorePercent(60)).isEqualTo(RecommendationBand.RECOMMENDED);
        assertThat(RecommendationBand.fromOverallScorePercent(79.9)).isEqualTo(RecommendationBand.RECOMMENDED);
    }

    @Test
    @DisplayName("80-100% is Strongly Recommended")
    void stronglyRecommended() {
        assertThat(RecommendationBand.fromOverallScorePercent(80)).isEqualTo(RecommendationBand.STRONGLY_RECOMMENDED);
        assertThat(RecommendationBand.fromOverallScorePercent(100)).isEqualTo(RecommendationBand.STRONGLY_RECOMMENDED);
    }
}
