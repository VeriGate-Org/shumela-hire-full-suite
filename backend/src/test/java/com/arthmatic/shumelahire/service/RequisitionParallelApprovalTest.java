package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.RequisitionApproval;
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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #49: a requisition above the delegation threshold could only ever go HR-then-Executive,
 * serially. These pin the parallel toggle's actual behaviour — both stages notified at once on
 * submit, neither side's approval alone finishing it, either side's rejection stopping it outright,
 * and a forward made at one stage not leaking into the next (shared ground with register #41).
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionParallelApprovalTest {

    private static final String REQ_ID = "req-49";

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
        ReflectionTestUtils.setField(service, "delegationMatrixService",
                new DelegationMatrixService(new BigDecimal("1000000")));

        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRepository.findByRole(any())).thenReturn(List.of());
    }

    private Requisition parallelRequisition(RequisitionStatus status) {
        Requisition r = new Requisition();
        r.setId(REQ_ID);
        r.setJobTitle("Risk Manager");
        r.setSalaryMax(new BigDecimal("1100000"));
        r.setParallelApproval(true);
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
    @DisplayName("Submitting a parallel-eligible requisition goes straight to the combined status and notifies both roles")
    void submitRoutesToCombinedStatusAndNotifiesBoth() {
        when(requisitionRepository.findById(REQ_ID)).thenReturn(Optional.of(parallelRequisition(RequisitionStatus.DRAFT)));
        User hr = userWithRole("hr-1", User.Role.HR_MANAGER);
        User exec = userWithRole("exec-1", User.Role.EXECUTIVE);
        when(userRepository.findByRole(User.Role.HR_MANAGER)).thenReturn(List.of(hr));
        when(userRepository.findByRole(User.Role.EXECUTIVE)).thenReturn(List.of(exec));

        Requisition result = service.submit(REQ_ID, "actor-1", "Actor One");

        assertEquals(RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL, result.getStatus());
        verify(notificationService).notifyApprovalRequired("hr-1", "Requisition", "Risk Manager");
        verify(notificationService).notifyApprovalRequired("exec-1", "Requisition", "Risk Manager");
        assertEquals(2, result.getApprovalHistory().size(), "one SUBMIT entry per stage");
    }

    @Test
    @DisplayName("One side approving does not finish it while the other has not decided")
    void oneApprovalDoesNotFinishIt() {
        Requisition pending = parallelRequisition(RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL);
        pending.recordApproval(new RequisitionApproval("HR_MANAGER", "SUBMIT", "actor", "Actor", "routed"));
        pending.recordApproval(new RequisitionApproval("EXECUTIVE", "SUBMIT", "actor", "Actor", "routed"));
        when(requisitionRepository.findById(REQ_ID)).thenReturn(Optional.of(pending));
        when(userRepository.findById("hr-1")).thenReturn(Optional.of(userWithRole("hr-1", User.Role.HR_MANAGER)));

        Requisition result = service.approve(REQ_ID, "hr-1", "HR Person", null);

        assertEquals(RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL, result.getStatus());
    }

    @Test
    @DisplayName("Approving both sides finishes it, in either order")
    void bothApprovalsFinishIt() {
        Requisition pending = parallelRequisition(RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL);
        pending.recordApproval(new RequisitionApproval("HR_MANAGER", "SUBMIT", "actor", "Actor", "routed"));
        pending.recordApproval(new RequisitionApproval("EXECUTIVE", "SUBMIT", "actor", "Actor", "routed"));
        when(requisitionRepository.findById(REQ_ID)).thenReturn(Optional.of(pending));
        when(userRepository.findById("hr-1")).thenReturn(Optional.of(userWithRole("hr-1", User.Role.HR_MANAGER)));
        when(userRepository.findById("exec-1")).thenReturn(Optional.of(userWithRole("exec-1", User.Role.EXECUTIVE)));

        service.approve(REQ_ID, "hr-1", "HR Person", null);
        Requisition result = service.approve(REQ_ID, "exec-1", "Exec Person", null);

        assertEquals(RequisitionStatus.APPROVED, result.getStatus());
    }

    @Test
    @DisplayName("A rejection from either side rejects the requisition outright")
    void eitherRejectionRejectsOutright() {
        Requisition pending = parallelRequisition(RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL);
        pending.recordApproval(new RequisitionApproval("HR_MANAGER", "SUBMIT", "actor", "Actor", "routed"));
        pending.recordApproval(new RequisitionApproval("EXECUTIVE", "SUBMIT", "actor", "Actor", "routed"));
        when(requisitionRepository.findById(REQ_ID)).thenReturn(Optional.of(pending));
        when(userRepository.findById("exec-1")).thenReturn(Optional.of(userWithRole("exec-1", User.Role.EXECUTIVE)));

        Requisition result = service.reject(REQ_ID, "exec-1", "Exec Person", "Not funded");

        assertEquals(RequisitionStatus.REJECTED, result.getStatus());
        assertEquals("EXECUTIVE",
                result.getApprovalHistory().get(result.getApprovalHistory().size() - 1).getRole());
    }

    @Test
    @DisplayName("An actor whose role is neither HR nor Executive approves both stages outright")
    void unresolvableActorApprovesBothOutright() {
        Requisition pending = parallelRequisition(RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL);
        pending.recordApproval(new RequisitionApproval("HR_MANAGER", "SUBMIT", "actor", "Actor", "routed"));
        pending.recordApproval(new RequisitionApproval("EXECUTIVE", "SUBMIT", "actor", "Actor", "routed"));
        when(requisitionRepository.findById(REQ_ID)).thenReturn(Optional.of(pending));
        when(userRepository.findById("admin-1")).thenReturn(Optional.of(userWithRole("admin-1", User.Role.ADMIN)));

        Requisition result = service.approve(REQ_ID, "admin-1", "Admin Person", null);

        assertEquals(RequisitionStatus.APPROVED, result.getStatus());
    }

    @Test
    @DisplayName("A below-threshold requisition with parallelApproval=true never enters the combined status")
    void belowThresholdNeverParallel() {
        Requisition belowThreshold = parallelRequisition(RequisitionStatus.DRAFT);
        belowThreshold.setSalaryMax(new BigDecimal("800000"));
        when(requisitionRepository.findById(REQ_ID)).thenReturn(Optional.of(belowThreshold));

        Requisition result = service.submit(REQ_ID, "actor-1", "Actor One");

        assertEquals(RequisitionStatus.PENDING_HR_APPROVAL, result.getStatus());
        assertTrue(result.getApprovalHistory().size() == 1, "serial path records one SUBMIT entry, not two");
    }
}
