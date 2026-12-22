package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewStatus;
import com.arthmatic.shumelahire.entity.InterviewType;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.PipelineTransition;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PerformanceAnalyticsServiceTest {

    @Mock
    private ApplicationDataRepository applicationRepository;

    @Mock
    private InterviewDataRepository interviewRepository;

    @Mock
    private ApplicantDataRepository applicantRepository;

    @InjectMocks
    private PerformanceAnalyticsService performanceAnalyticsService;

    @BeforeEach
    void setUp() {
    }

    @Test
    void getRecruitmentMetrics_ReturnsCompleteMetrics() {
        // Given — stub methods actually called by getRecruitmentMetrics
        when(applicationRepository.findHiredApplicationsWithDates()).thenReturn(Collections.emptyList());
        when(applicationRepository.count()).thenReturn(100L);
        when(applicationRepository.countByStatus(any(ApplicationStatus.class))).thenReturn(0L);
        when(applicationRepository.findApplicationsBySource()).thenReturn(Collections.emptyList());

        // When
        Map<String, Object> metrics = performanceAnalyticsService.getRecruitmentMetrics();

        // Then
        assertThat(metrics).isNotNull();
        assertThat(metrics).containsKeys("timeToHire", "conversionRates", "sourceEffectiveness", "costMetrics");
    }

    @Test
    void getInterviewPerformanceAnalytics_ReturnsAnalytics() {
        // Given
        when(interviewRepository.findByType(any(InterviewType.class))).thenReturn(Collections.emptyList());
        when(interviewRepository.findAll()).thenReturn(Collections.emptyList());
        when(interviewRepository.count()).thenReturn(0L);
        when(interviewRepository.findByStatus(any(InterviewStatus.class))).thenReturn(Collections.emptyList());

        // When
        Map<String, Object> analytics = performanceAnalyticsService.getInterviewPerformanceAnalytics();

        // Then
        assertThat(analytics).isNotNull();
        assertThat(analytics).containsKeys("passRatesByStage", "interviewerStats", "feedbackTrends", "schedulingMetrics");
    }

    @Test
    void getRecruitmentMetrics_WithEmptyData_ReturnsEmptyMetrics() {
        // Given
        when(applicationRepository.findHiredApplicationsWithDates()).thenReturn(Collections.emptyList());
        when(applicationRepository.count()).thenReturn(0L);
        when(applicationRepository.countByStatus(any(ApplicationStatus.class))).thenReturn(0L);
        when(applicationRepository.findApplicationsBySource()).thenReturn(Collections.emptyList());

        // When
        Map<String, Object> metrics = performanceAnalyticsService.getRecruitmentMetrics();

        // Then
        assertThat(metrics).isNotNull();
        assertThat(metrics).hasSize(4);
    }

    private PipelineTransition transition(PipelineStage fromStage, long hours) {
        PipelineTransition t = new PipelineTransition();
        t.setFromStage(fromStage);
        t.setDurationInPreviousStageHours(hours);
        return t;
    }

    @Test
    void identifyProcessBottlenecks_WithNoTransitionData_ReturnsEmptyHonestly() {
        // Register #67: no fabricated findings when there is nothing real to report.
        when(applicationRepository.findTransitionsByDateRange(any(), any())).thenReturn(Collections.emptyList());

        Map<String, Object> efficiency = performanceAnalyticsService.getRecruitmentEfficiencyMetrics();

        assertThat((List<?>) efficiency.get("bottlenecks")).isEmpty();
    }

    @Test
    void identifyProcessBottlenecks_RanksRealStagesByAverageDurationDescending() {
        when(applicationRepository.findTransitionsByDateRange(any(), any())).thenReturn(List.of(
                transition(PipelineStage.INITIAL_SCREENING, 24),   // 1 day
                transition(PipelineStage.INITIAL_SCREENING, 48),   // 2 days -> avg 1.5 days
                transition(PipelineStage.FIRST_INTERVIEW, 240)     // 10 days -> the real outlier
        ));

        Map<String, Object> efficiency = performanceAnalyticsService.getRecruitmentEfficiencyMetrics();
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> bottlenecks = (List<Map<String, Object>>) efficiency.get("bottlenecks");

        assertThat(bottlenecks).hasSize(2);
        assertThat(bottlenecks.get(0).get("stage")).isEqualTo(PipelineStage.FIRST_INTERVIEW.getDisplayName());
        assertThat(bottlenecks.get(0).get("averageDays")).isEqualTo(10.0);
        assertThat(bottlenecks.get(0).get("impact")).isEqualTo("High");
        assertThat(bottlenecks.get(1).get("stage")).isEqualTo(PipelineStage.INITIAL_SCREENING.getDisplayName());
        assertThat(bottlenecks.get(1).get("averageDays")).isEqualTo(1.5);
    }

    @Test
    void getRecruitmentMetrics_CostMetrics_NoLongerContainsFabricatedCostPerHire() {
        // Register #66: costMetrics used to carry costPerHire/totalCost/costByDepartment, all
        // derived from a flat hardcoded constant rather than any tenant data. Only the real count
        // (totalHires) should remain.
        when(applicationRepository.findHiredApplicationsWithDates()).thenReturn(Collections.emptyList());
        when(applicationRepository.count()).thenReturn(10L);
        when(applicationRepository.countByStatus(any(ApplicationStatus.class))).thenReturn(4L);
        when(applicationRepository.findApplicationsBySource()).thenReturn(Collections.emptyList());

        Map<String, Object> metrics = performanceAnalyticsService.getRecruitmentMetrics();
        @SuppressWarnings("unchecked")
        Map<String, Object> costMetrics = (Map<String, Object>) metrics.get("costMetrics");

        assertThat(costMetrics).containsKey("totalHires");
        assertThat(costMetrics).doesNotContainKeys("costPerHire", "totalCost", "costByDepartment");
    }

    @Test
    void performanceMetrics_ExecutionTime_IsOptimal() {
        // Given
        when(applicationRepository.findHiredApplicationsWithDates()).thenReturn(Collections.emptyList());
        when(applicationRepository.count()).thenReturn(1000L);
        when(applicationRepository.countByStatus(any(ApplicationStatus.class))).thenReturn(0L);
        when(applicationRepository.findApplicationsBySource()).thenReturn(Collections.emptyList());

        // When
        long startTime = System.currentTimeMillis();
        Map<String, Object> metrics = performanceAnalyticsService.getRecruitmentMetrics();
        long endTime = System.currentTimeMillis();
        long executionTime = endTime - startTime;

        // Then
        assertThat(metrics).isNotNull();
        assertThat(executionTime).isLessThan(1000L);
    }
}
