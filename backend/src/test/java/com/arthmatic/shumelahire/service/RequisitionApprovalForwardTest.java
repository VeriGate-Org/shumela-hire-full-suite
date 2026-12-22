package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #41: a requisition stuck in approval had no way to nudge the approver or hand the
 * decision to someone else — the only recourse was to ask around outside the system. Covers
 * notify-on-submit/stage-advance, {@code resendApprovalNotification}, {@code eligibleApprovers}
 * and {@code forwardApproval}, including that a forward's assignment is scoped to the stage it
 * was made during and does not leak into the next one.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionApprovalForwardTest {

    private static final String REQ_ID = "req-41";

    @Mock
    private RequisitionDataRepository requisitionRepository;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private UserDataRepository userRepository;

    @Mock
    private NotificationService notificationService;

    private RequisitionService service;

    @BeforeEach
    void setUp() {
        service = new RequisitionService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        ReflectionTestUtils.setField(service, "teamNotifier", org.mockito.Mockito.mock(RequisitionTeamNotifier.class));
        ReflectionTestUtils.setField(service, "delegationMatrixService",
                new DelegationMatrixService());

        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(inv -> inv.getArgument(0));
    }

    private Requisition requisition(String salaryMax, RequisitionStatus status) {
        Requisition r = new Requisition();
        r.setId(REQ_ID);
        r.setJobTitle("Risk Manager");
        r.setSalaryMax(new BigDecimal(salaryMax));
        r.setStatus(status);
        return r;
    }

    private User userWithRole(String id, User.Role role) {
        User u = new User();
        u.setId(id);
        u.setUsername(id);
        u.setRole(role);
        return u;
    }

    @Test
    @DisplayName("Submitting notifies every HR manager when no approver has been forwarded")
    void submitBroadcastsToHrManagers() {
        when(requisitionRepository.findById(REQ_ID))
                .thenReturn(Optional.of(requisition("800000", RequisitionStatus.DRAFT)));
        User hr1 = userWithRole("hr-1", User.Role.HR_MANAGER);
        User hr2 = userWithRole("hr-2", User.Role.HR_MANAGER);
        when(userRepository.findByRole(User.Role.HR_MANAGER)).thenReturn(List.of(hr1, hr2));

        service.submit(REQ_ID, "actor-1", "Actor One");

        verify(notificationService).notifyApprovalRequired("hr-1", "Requisition", "Risk Manager");
        verify(notificationService).notifyApprovalRequired("hr-2", "Requisition", "Risk Manager");
    }

    @Test
    @DisplayName("A requisition that terminates at APPROVED sends no further approval notification")
    void finalApprovalSendsNoMoreNotifications() {
        when(requisitionRepository.findById(REQ_ID))
                .thenReturn(Optional.of(requisition("800000", RequisitionStatus.PENDING_HR_APPROVAL)));

        Requisition result = service.approve(REQ_ID, "hr-actor", "HR Person", null);

        assertEquals(RequisitionStatus.APPROVED, result.getStatus());
        verify(notificationService, never()).notifyApprovalRequired(any(), any(), any());
    }

    @Test
    @DisplayName("resendApprovalNotification re-notifies without changing status, and records a RESEND step")
    void resendNotifiesWithoutChangingStatus() {
        Requisition req = requisition("800000", RequisitionStatus.PENDING_HR_APPROVAL);
        when(requisitionRepository.findById(REQ_ID)).thenReturn(Optional.of(req));
        User hr = userWithRole("hr-1", User.Role.HR_MANAGER);
        when(userRepository.findByRole(User.Role.HR_MANAGER)).thenReturn(List.of(hr));

        Requisition result = service.resendApprovalNotification(REQ_ID, "actor-1", "Actor One");

        assertEquals(RequisitionStatus.PENDING_HR_APPROVAL, result.getStatus());
        verify(notificationService).notifyApprovalRequired("hr-1", "Requisition", "Risk Manager");
        assertEquals("RESEND", result.getApprovalHistory().get(result.getApprovalHistory().size() - 1).getAction());
    }

    @Test
    @DisplayName("resendApprovalNotification refuses when the requisition is not awaiting approval")
    void resendRefusedWhenNotPending() {
        when(requisitionRepository.findById(REQ_ID))
                .thenReturn(Optional.of(requisition("800000", RequisitionStatus.APPROVED)));

        assertThrows(IllegalStateException.class,
                () -> service.resendApprovalNotification(REQ_ID, "actor-1", "Actor One"));
    }

    @Test
    @DisplayName("eligibleApprovers is empty when the requisition is not awaiting approval")
    void eligibleApproversEmptyWhenNotPending() {
        when(requisitionRepository.findById(REQ_ID))
                .thenReturn(Optional.of(requisition("800000", RequisitionStatus.DRAFT)));

        assertTrue(service.eligibleApprovers(REQ_ID).isEmpty());
    }

    @Test
    @DisplayName("forwardApproval assigns the stage to a specific approver and notifies only them")
    void forwardAssignsAndNotifiesOnlyTheNewApprover() {
        when(requisitionRepository.findById(REQ_ID))
                .thenReturn(Optional.of(requisition("800000", RequisitionStatus.PENDING_HR_APPROVAL)));
        User hr = userWithRole("hr-2", User.Role.HR_MANAGER);
        when(userRepository.findById("hr-2")).thenReturn(Optional.of(hr));

        Requisition result = service.forwardApproval(REQ_ID, "hr-2", "actor-1", "Actor One", "Please pick this up");

        assertEquals("hr-2", result.getPendingApproverId());
        verify(notificationService).notifyApprovalRequired("hr-2", "Requisition", "Risk Manager");
        verify(userRepository, never()).findByRole(any());
        assertEquals("FORWARD", result.getApprovalHistory().get(result.getApprovalHistory().size() - 1).getAction());
    }

    @Test
    @DisplayName("forwardApproval rejects a user who does not hold the pending stage's role")
    void forwardRejectsMismatchedRole() {
        when(requisitionRepository.findById(REQ_ID))
                .thenReturn(Optional.of(requisition("800000", RequisitionStatus.PENDING_HR_APPROVAL)));
        User wrongRole = userWithRole("recruiter-1", User.Role.RECRUITER);
        when(userRepository.findById("recruiter-1")).thenReturn(Optional.of(wrongRole));

        assertThrows(IllegalArgumentException.class,
                () -> service.forwardApproval(REQ_ID, "recruiter-1", "actor-1", "Actor One", null));
    }

    @Test
    @DisplayName("forwardApproval refuses when the requisition is not awaiting approval")
    void forwardRefusedWhenNotPending() {
        when(requisitionRepository.findById(REQ_ID))
                .thenReturn(Optional.of(requisition("800000", RequisitionStatus.APPROVED)));

        assertThrows(IllegalStateException.class,
                () -> service.forwardApproval(REQ_ID, "hr-2", "actor-1", "Actor One", null));
    }

    @Test
    @DisplayName("eligibleApprovers lists HR Managers, whatever the band")
    void eligibleApproversAreHrManagers() {
        when(requisitionRepository.findById(REQ_ID))
                .thenReturn(Optional.of(requisition("1100000", RequisitionStatus.PENDING_HR_APPROVAL)));
        User hr = userWithRole("hr-1", User.Role.HR_MANAGER);
        when(userRepository.findByRole(User.Role.HR_MANAGER)).thenReturn(List.of(hr));

        assertEquals(List.of(hr), service.eligibleApprovers(REQ_ID));
    }

    @Test
    @DisplayName("HR approval is final above R1m too: no Executive is asked, and a forward is cleared")
    void hrApprovalIsFinalForAnyBand() {
        Requisition req = requisition("1100000", RequisitionStatus.PENDING_HR_APPROVAL);
        req.setPendingApproverId("hr-2");
        when(requisitionRepository.findById(REQ_ID)).thenReturn(Optional.of(req));

        Requisition result = service.approve(REQ_ID, "hr-2", "HR Person", null);

        assertEquals(RequisitionStatus.APPROVED, result.getStatus());
        assertNull(result.getPendingApproverId());
        verify(userRepository, never()).findByRole(User.Role.EXECUTIVE);
        verify(notificationService, never()).notifyApprovalRequired(any(), any(), any());
    }
}
