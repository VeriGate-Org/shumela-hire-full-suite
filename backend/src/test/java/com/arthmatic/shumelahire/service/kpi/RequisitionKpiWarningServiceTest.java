package com.arthmatic.shumelahire.service.kpi;

import com.arthmatic.shumelahire.entity.NotificationPriority;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.AuditLogService;
import com.arthmatic.shumelahire.service.NotificationService;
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

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #40: mirrors {@code RequisitionEscalationServiceTest} — fires once at the threshold,
 * never re-fires, and skips requisitions the warning does not apply to.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionKpiWarningServiceTest {

    @Mock
    private RequisitionDataRepository requisitionRepository;

    @Mock
    private UserDataRepository userRepository;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private NotificationService notificationService;

    @Mock
    private PublicHolidayService publicHolidayService;

    private RequisitionKpiWarningService service;

    @BeforeEach
    void setUp() {
        WorkingDayCalculator calculator = new WorkingDayCalculator();
        ReflectionTestUtils.setField(calculator, "publicHolidayService", publicHolidayService);
        when(publicHolidayService.isPublicHoliday(any())).thenReturn(false);

        service = new RequisitionKpiWarningService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        ReflectionTestUtils.setField(service, "workingDayCalculator", calculator);
        ReflectionTestUtils.setField(service, "warningDay", 30);

        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Requisition requisition(String id, LocalDateTime approvedAt) {
        Requisition r = new Requisition();
        r.setId(id);
        r.setJobTitle("Dealmaker");
        r.setDepartment("Corporate Finance");
        r.setStatus(RequisitionStatus.APPROVED);
        r.setApprovedAt(approvedAt);
        r.setTimeToHireTargetWorkingDays(45);
        return r;
    }

    private User hrManager(String id) {
        User u = new User();
        u.setId(id);
        return u;
    }

    @Test
    @DisplayName("A requisition open past the warning threshold is warned: marker set, audit entry, HR notified")
    void warnsAStaleRequisition() {
        Requisition stale = requisition("req-1", LocalDateTime.now().minusDays(50));
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.APPROVED))
                .thenReturn(List.of(stale));
        when(userRepository.findByRole(User.Role.HR_MANAGER)).thenReturn(List.of(hrManager("hr-1")));

        service.issueWarnings();

        assertNotNull(stale.getKpiWarningIssuedAt());
        verify(requisitionRepository).save(stale);
        verify(auditLogService).saveLog(eq("SYSTEM"), eq("REQUISITION_KPI_WARNING"), eq("REQUISITION"),
                eq("req-1"), anyString());
        verify(notificationService).sendInternalNotification(eq("hr-1"), anyString(), anyString(),
                eq(NotificationType.REQUISITION_KPI_WARNING), eq(NotificationPriority.HIGH));
    }

    @Test
    @DisplayName("The hiring manager is notified too, if one is named")
    void notifiesHiringManagerWhenNamed() {
        Requisition stale = requisition("req-2", LocalDateTime.now().minusDays(50));
        stale.setHiringManagerId("hm-1");
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.APPROVED))
                .thenReturn(List.of(stale));

        service.issueWarnings();

        verify(notificationService).sendInternalNotification(eq("hm-1"), anyString(), anyString(),
                eq(NotificationType.REQUISITION_KPI_WARNING), eq(NotificationPriority.HIGH));
    }

    @Test
    @DisplayName("Register #48: every assigned recruiter is notified too, alongside HR and the hiring manager")
    void notifiesEveryAssignedRecruiter() {
        Requisition stale = requisition("req-4", LocalDateTime.now().minusDays(50));
        stale.setAssignedRecruiterIds(List.of("recruiter-1", "recruiter-2"));
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.APPROVED))
                .thenReturn(List.of(stale));

        service.issueWarnings();

        verify(notificationService).sendInternalNotification(eq("recruiter-1"), anyString(), anyString(),
                eq(NotificationType.REQUISITION_KPI_WARNING), eq(NotificationPriority.HIGH));
        verify(notificationService).sendInternalNotification(eq("recruiter-2"), anyString(), anyString(),
                eq(NotificationType.REQUISITION_KPI_WARNING), eq(NotificationPriority.HIGH));
    }

    @Test
    @DisplayName("A requisition within the threshold is left alone")
    void leavesARecentRequisitionAlone() {
        Requisition recent = requisition("req-3", LocalDateTime.now().minusDays(2));
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.APPROVED))
                .thenReturn(List.of(recent));

        service.issueWarnings();

        assertNull(recent.getKpiWarningIssuedAt());
        verify(requisitionRepository, never()).save(any());
    }

    @Test
    @DisplayName("A requisition already warned is not warned again on the next sweep")
    void doesNotWarnTwice() {
        Requisition alreadyWarned = requisition("req-4", LocalDateTime.now().minusDays(50));
        alreadyWarned.setKpiWarningIssuedAt(LocalDateTime.now().minusDays(10));
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.APPROVED))
                .thenReturn(List.of(alreadyWarned));

        service.issueWarnings();

        verify(requisitionRepository, never()).save(any());
        verifyNoWarningSent();
    }

    @Test
    @DisplayName("A requisition already filled is not warned")
    void doesNotWarnAFilledRequisition() {
        Requisition filled = requisition("req-5", LocalDateTime.now().minusDays(50));
        filled.setFilledAt(LocalDateTime.now().minusDays(1));
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.APPROVED))
                .thenReturn(List.of(filled));

        service.issueWarnings();

        verify(requisitionRepository, never()).save(any());
    }

    @Test
    @DisplayName("A requisition with no KPI target is not warned")
    void doesNotWarnARequisitionWithNoTarget() {
        Requisition noTarget = requisition("req-6", LocalDateTime.now().minusDays(50));
        noTarget.setTimeToHireTargetWorkingDays(null);
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.APPROVED))
                .thenReturn(List.of(noTarget));

        service.issueWarnings();

        verify(requisitionRepository, never()).save(any());
    }

    private void verifyNoWarningSent() {
        verify(notificationService, never()).sendInternalNotification(
                anyString(), anyString(), anyString(), any(), any());
    }
}
