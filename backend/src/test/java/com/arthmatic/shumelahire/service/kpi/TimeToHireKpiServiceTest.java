package com.arthmatic.shumelahire.service.kpi;

import com.arthmatic.shumelahire.dto.TimeToHireKpiSummaryResponse;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.RequisitionKpiBucket;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.service.common.WorkingDayCalculator;
import com.arthmatic.shumelahire.service.leave.PublicHolidayService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Register #40: one case per bucket, plus the cases the register's own four-bucket spec leaves
 * unlabelled on purpose (not yet approved, filled within target, rejected after approval) — see
 * {@link RequisitionKpiBucket}'s javadoc.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TimeToHireKpiServiceTest {

    @Mock
    private RequisitionDataRepository requisitionRepository;

    @Mock
    private PublicHolidayService publicHolidayService;

    private TimeToHireKpiService service;

    @BeforeEach
    void setUp() {
        WorkingDayCalculator calculator = new WorkingDayCalculator();
        ReflectionTestUtils.setField(calculator, "publicHolidayService", publicHolidayService);
        when(publicHolidayService.isPublicHoliday(any())).thenReturn(false);

        service = new TimeToHireKpiService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "workingDayCalculator", calculator);
    }

    private Requisition requisition(String id, RequisitionStatus status, Integer target,
                                     LocalDateTime approvedAt, LocalDateTime filledAt) {
        Requisition r = new Requisition();
        r.setId(id);
        r.setJobTitle("Risk Manager");
        r.setDepartment("Enterprise Risk Management");
        r.setStatus(status);
        r.setTimeToHireTargetWorkingDays(target);
        r.setApprovedAt(approvedAt);
        r.setFilledAt(filledAt);
        return r;
    }

    @Test
    @DisplayName("No target recorded -> NO_KPI_APPLIED, regardless of status")
    void noTargetIsNoKpiApplied() {
        Requisition r = requisition("r1", RequisitionStatus.APPROVED, null,
                LocalDateTime.now().minusDays(10), null);

        assertEquals(RequisitionKpiBucket.NO_KPI_APPLIED, service.classify(r));
    }

    @Test
    @DisplayName("Approved recently, well within target -> ON_TRACK")
    void withinTargetIsOnTrack() {
        // Monday approved, today (say Wednesday the same week) — a handful of working days, well under 45.
        Requisition r = requisition("r2", RequisitionStatus.APPROVED, 45,
                LocalDateTime.now().minusDays(3), null);

        assertEquals(RequisitionKpiBucket.ON_TRACK, service.classify(r));
    }

    @Test
    @DisplayName("Approved long ago, still open, past target -> ACTIVE_AND_MISSED")
    void pastTargetStillOpenIsActiveAndMissed() {
        Requisition r = requisition("r3", RequisitionStatus.APPROVED, 45,
                LocalDateTime.now().minusDays(120), null);

        assertEquals(RequisitionKpiBucket.ACTIVE_AND_MISSED, service.classify(r));
    }

    @Test
    @DisplayName("Filled after exceeding target -> CLOSED_AFTER_MISSING")
    void filledAfterMissingTargetIsClosedAfterMissing() {
        LocalDateTime approvedAt = LocalDateTime.now().minusDays(120);
        LocalDateTime filledAt = LocalDateTime.now().minusDays(1);
        Requisition r = requisition("r4", RequisitionStatus.APPROVED, 45, approvedAt, filledAt);

        assertEquals(RequisitionKpiBucket.CLOSED_AFTER_MISSING, service.classify(r));
    }

    @Test
    @DisplayName("Filled within target fits none of the four named buckets, as specced")
    void filledWithinTargetHasNoBucket() {
        LocalDateTime approvedAt = LocalDateTime.now().minusDays(3);
        LocalDateTime filledAt = LocalDateTime.now().minusDays(1);
        Requisition r = requisition("r5", RequisitionStatus.APPROVED, 45, approvedAt, filledAt);

        assertNull(service.classify(r));
    }

    @Test
    @DisplayName("Not yet approved fits none of the four buckets — the clock hasn't started")
    void notYetApprovedHasNoBucket() {
        Requisition r = requisition("r6", RequisitionStatus.PENDING_HR_APPROVAL, 45, null, null);

        assertNull(service.classify(r));
    }

    @Test
    @DisplayName("Rejected after approval fits none of the four buckets")
    void rejectedAfterApprovalHasNoBucket() {
        Requisition r = requisition("r7", RequisitionStatus.REJECTED, 45,
                LocalDateTime.now().minusDays(10), null);

        assertNull(service.classify(r));
    }

    @Test
    @DisplayName("summary() counts and lists every bucket, and reports the unbucketed remainder honestly")
    void summaryCountsAndListsEveryBucket() {
        Requisition onTrack = requisition("r1", RequisitionStatus.APPROVED, 45, LocalDateTime.now().minusDays(3), null);
        Requisition missed = requisition("r2", RequisitionStatus.APPROVED, 45, LocalDateTime.now().minusDays(120), null);
        Requisition closedMissed = requisition("r3", RequisitionStatus.APPROVED, 45,
                LocalDateTime.now().minusDays(120), LocalDateTime.now().minusDays(1));
        Requisition noKpi = requisition("r4", RequisitionStatus.APPROVED, null, LocalDateTime.now().minusDays(10), null);
        Requisition notYetApproved = requisition("r5", RequisitionStatus.DRAFT, 45, null, null);

        for (RequisitionStatus status : RequisitionStatus.values()) {
            when(requisitionRepository.findByStatusOrderByCreatedAtDesc(status)).thenReturn(List.of());
        }
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.APPROVED))
                .thenReturn(List.of(onTrack, missed, closedMissed, noKpi));
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.DRAFT))
                .thenReturn(List.of(notYetApproved));

        TimeToHireKpiSummaryResponse summary = service.summary();

        assertEquals(1, summary.getCountsByBucket().get("ON_TRACK"));
        assertEquals(1, summary.getCountsByBucket().get("ACTIVE_AND_MISSED"));
        assertEquals(1, summary.getCountsByBucket().get("CLOSED_AFTER_MISSING"));
        assertEquals(1, summary.getCountsByBucket().get("NO_KPI_APPLIED"));
        assertEquals(5, summary.getTotalConsidered());
        assertEquals(1, summary.getUnbucketed(), "the DRAFT requisition fits none of the four buckets");
        assertEquals("r1", summary.getItemsByBucket().get("ON_TRACK").get(0).getId());
    }
}
