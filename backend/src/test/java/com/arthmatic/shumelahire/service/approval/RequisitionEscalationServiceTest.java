package com.arthmatic.shumelahire.service.approval;

import com.arthmatic.shumelahire.entity.NotificationPriority;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.RequisitionApproval;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.AuditLogService;
import com.arthmatic.shumelahire.service.NotificationService;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * The 28 Oct 2026 demo showed a requisition stuck 128 days on executive approval with nothing
 * reacting to it — verified this session that no mechanism anywhere could have. These cases pin
 * the real behaviour: a stale requisition escalates once, not on every sweep, and every HR_MANAGER
 * is notified.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionEscalationServiceTest {

    @Mock
    private RequisitionDataRepository requisitionRepository;

    @Mock
    private UserDataRepository userRepository;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private NotificationService notificationService;

    private RequisitionEscalationService service;

    @BeforeEach
    void setUp() {
        service = new RequisitionEscalationService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        ReflectionTestUtils.setField(service, "escalationThresholdDays", 3);

        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Requisition requisition(String id, LocalDateTime updatedAt) {
        Requisition requisition = new Requisition();
        requisition.setId(id);
        requisition.setJobTitle("Dealmaker");
        requisition.setDepartment("Corporate Finance");
        requisition.setStatus(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL);
        requisition.setUpdatedAt(updatedAt);
        return requisition;
    }

    private User hrManager(String id) {
        User user = new User();
        user.setId(id);
        return user;
    }

    @Test
    @DisplayName("a requisition stale past the threshold is escalated: history entry, audit log, and notification per HR manager")
    void escalatesAStaleRequisition() {
        Requisition stale = requisition("req-1", LocalDateTime.now().minusDays(5));
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL))
                .thenReturn(List.of(stale));
        when(userRepository.findByRole(User.Role.HR_MANAGER))
                .thenReturn(List.of(hrManager("hr-1"), hrManager("hr-2")));

        service.escalateStalePendingExecutiveApprovals();

        assertEquals(1, stale.getApprovalHistory().size());
        RequisitionApproval entry = stale.getApprovalHistory().get(0);
        assertEquals("ESCALATE", entry.getAction());
        assertEquals("HC_TEAM", entry.getRole());

        verify(requisitionRepository).save(stale);
        verify(auditLogService).saveLog(eq("SYSTEM"), eq("REQUISITION_ESCALATED"), eq("REQUISITION"), eq("req-1"), anyString());
        verify(notificationService).sendInternalNotification(eq("hr-1"), anyString(), anyString(),
                eq(NotificationType.REQUISITION_ESCALATED), eq(NotificationPriority.HIGH));
        verify(notificationService).sendInternalNotification(eq("hr-2"), anyString(), anyString(),
                eq(NotificationType.REQUISITION_ESCALATED), eq(NotificationPriority.HIGH));
    }

    @Test
    @DisplayName("a requisition within the threshold is left alone")
    void leavesARecentRequisitionAlone() {
        Requisition recent = requisition("req-2", LocalDateTime.now().minusDays(1));
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL))
                .thenReturn(List.of(recent));

        service.escalateStalePendingExecutiveApprovals();

        assertTrue(recent.getApprovalHistory().isEmpty());
        verify(requisitionRepository, never()).save(any());
        verifyNoInteractions(notificationService);
    }

    @Test
    @DisplayName("a requisition already escalated is not escalated again on the next sweep")
    void doesNotEscalateTwice() {
        Requisition alreadyEscalated = requisition("req-3", LocalDateTime.now().minusDays(10));
        alreadyEscalated.recordApproval(new RequisitionApproval(
                "HC_TEAM", "ESCALATE", "SYSTEM", "System", "first escalation"));
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL))
                .thenReturn(List.of(alreadyEscalated));

        service.escalateStalePendingExecutiveApprovals();

        assertEquals(1, alreadyEscalated.getApprovalHistory().size());
        verify(requisitionRepository, never()).save(any());
        verifyNoInteractions(notificationService);
    }

    @Test
    @DisplayName("a requisition with no updatedAt is left alone rather than treated as infinitely stale")
    void leavesARequisitionWithNoUpdatedAtAlone() {
        Requisition noTimestamp = requisition("req-4", null);
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL))
                .thenReturn(List.of(noTimestamp));

        service.escalateStalePendingExecutiveApprovals();

        assertTrue(noTimestamp.getApprovalHistory().isEmpty());
        verify(requisitionRepository, never()).save(any());
    }

    @Test
    @DisplayName("register #49: a stale parallel-pending requisition escalates too, not only the serial executive stage")
    void escalatesAStaleParallelPendingRequisition() {
        Requisition stale = requisition("req-5", LocalDateTime.now().minusDays(5));
        stale.setStatus(RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL);
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL))
                .thenReturn(List.of());
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(
                RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL))
                .thenReturn(List.of(stale));
        when(userRepository.findByRole(User.Role.HR_MANAGER)).thenReturn(List.of(hrManager("hr-1")));

        service.escalateStalePendingExecutiveApprovals();

        assertEquals(1, stale.getApprovalHistory().size());
        assertEquals("ESCALATE", stale.getApprovalHistory().get(0).getAction());
        verify(requisitionRepository).save(stale);
    }
}
