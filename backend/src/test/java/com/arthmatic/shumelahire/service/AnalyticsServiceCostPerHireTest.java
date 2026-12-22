package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.OfferStatus;
import com.arthmatic.shumelahire.entity.OfferType;
import com.arthmatic.shumelahire.entity.RecruitmentMetrics;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.RecruitmentMetricsDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #66: {@code calculateEfficiencyMetrics} used to persist a "cost_per_hire"
 * {@link RecruitmentMetrics} row every month with a flat R25,000 — not computed from any tenant
 * data — which then fed back into the live analytics dashboards via {@code findCurrentKPIs()}.
 * Pins that the metric is no longer written, while the rest of the daily calculation still runs.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AnalyticsServiceCostPerHireTest {

    @Mock private RecruitmentMetricsDataRepository metricsRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private InterviewDataRepository interviewRepository;
    @Mock private OfferDataRepository offerRepository;
    @Mock private AuditLogService auditLogService;

    @InjectMocks
    private AnalyticsService analyticsService;

    @BeforeEach
    void setUp() {
        when(metricsRepository.findByMetricNameAndMetricDateAndDepartment(any(), any(), any()))
                .thenReturn(Optional.empty());
        when(metricsRepository.save(any(RecruitmentMetrics.class)))
                .thenAnswer(i -> i.getArgument(0));

        when(applicationRepository.countBySubmittedAtBetween(any(), any())).thenReturn(3L);
        when(applicationRepository.countByStatusAndSubmittedAtBetween(any(), any(), any())).thenReturn(1L);
        when(applicationRepository.findBySubmittedAtBetween(any(), any())).thenReturn(Collections.emptyList());
        when(applicationRepository.findByStatusAndSubmittedAtBetween(any(), any(), any())).thenReturn(Collections.emptyList());
        when(applicationRepository.getPipelineDistribution()).thenReturn(Collections.emptyList());
        when(applicationRepository.findTransitionsByDateRange(any(), any())).thenReturn(Collections.emptyList());

        when(interviewRepository.countByScheduledAtBetween(any(), any())).thenReturn(0L);
        when(interviewRepository.findByScheduledAtBetween(any(), any())).thenReturn(Collections.emptyList());

        when(offerRepository.countByOfferSentAtBetween(any(), any())).thenReturn(0L);
        when(offerRepository.countByStatusAndDateRange(any(OfferStatus.class), any(), any())).thenReturn(0L);
        when(offerRepository.getAverageTimeToAcceptanceHours(any(), any())).thenReturn(null);
        when(offerRepository.findByOfferType(any(OfferType.class))).thenReturn(Collections.emptyList());
    }

    @Test
    void noLongerPersistsAFabricatedCostPerHireMetric() {
        // At least one hire this month — the condition that used to trigger the fake write.
        when(applicationRepository.countByStatusAndSubmittedAtBetween(
                org.mockito.ArgumentMatchers.eq(ApplicationStatus.HIRED), any(), any())).thenReturn(5L);
        when(applicationRepository.findByStatusAndSubmittedAtBetween(
                org.mockito.ArgumentMatchers.eq(ApplicationStatus.HIRED), any(), any()))
                .thenReturn(Collections.emptyList());

        analyticsService.calculateAndStoreMetrics(LocalDate.now(), "Human Capital");

        ArgumentCaptor<RecruitmentMetrics> captor = ArgumentCaptor.forClass(RecruitmentMetrics.class);
        verify(metricsRepository, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
        List<String> savedMetricNames = captor.getAllValues().stream()
                .map(RecruitmentMetrics::getMetricName)
                .toList();

        assertThat(savedMetricNames).doesNotContain("cost_per_hire");
        // Proves the run actually reached calculateEfficiencyMetrics rather than failing earlier.
        assertThat(savedMetricNames).contains("source_effectiveness_score");
    }
}
