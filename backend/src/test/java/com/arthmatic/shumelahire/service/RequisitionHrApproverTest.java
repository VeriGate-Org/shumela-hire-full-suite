package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Department;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.DepartmentDataRepository;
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
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Each requisition names the HR Manager who decides its HR stage. It defaults from the department's
 * designated HR Manager, can be changed while drafting, and moves with a forward. Only that HR
 * Manager may approve, reject or forward the HR stage; other HR Managers can still browse it.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionHrApproverTest {

    private static final String REQ_ID = "req-hr";

    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private DepartmentDataRepository departmentRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private UserDataRepository userRepository;
    @Mock private NotificationService notificationService;

    private RequisitionService service;
    private User hrFinance;
    private User hrOther;

    @BeforeEach
    void setUp() {
        service = new RequisitionService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "departmentRepository", departmentRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        ReflectionTestUtils.setField(service, "teamNotifier", org.mockito.Mockito.mock(RequisitionTeamNotifier.class));
        ReflectionTestUtils.setField(service, "delegationMatrixService",
                new DelegationMatrixService());
        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(inv -> inv.getArgument(0));

        hrFinance = user("hr-finance", User.Role.HR_MANAGER);
        hrOther = user("hr-other", User.Role.HR_MANAGER);
        user("recruiter-1", User.Role.RECRUITER);
        user("admin-1", User.Role.ADMIN);

        Department finance = new Department("Finance", "finance", null);
        finance.setHrManagerId("hr-finance");
        when(departmentRepository.findByName("Finance")).thenReturn(Optional.of(finance));
    }

    private User user(String id, User.Role role) {
        User u = new User();
        u.setId(id);
        u.setUsername(id);
        u.setFirstName(id);
        u.setLastName("");
        u.setRole(role);
        when(userRepository.findById(id)).thenReturn(Optional.of(u));
        return u;
    }

    private Requisition pendingHr(String hrApproverId) {
        Requisition r = new Requisition();
        r.setId(REQ_ID);
        r.setJobTitle("Analyst");
        r.setDepartment("Finance");
        r.setSalaryMax(new BigDecimal("500000"));
        r.setStatus(RequisitionStatus.PENDING_HR_APPROVAL);
        r.setHrApproverId(hrApproverId);
        when(requisitionRepository.findById(REQ_ID)).thenReturn(Optional.of(r));
        return r;
    }

    @Test
    @DisplayName("a new requisition takes its department's HR Manager as approver")
    void createDefaultsFromDepartment() {
        Requisition r = new Requisition();
        r.setJobTitle("Analyst");
        r.setDepartment("Finance");

        assertEquals("hr-finance", service.create(r).getHrApproverId());
    }

    @Test
    @DisplayName("the approver chosen on the form wins over the department default")
    void createKeepsTheChosenApprover() {
        Requisition r = new Requisition();
        r.setJobTitle("Analyst");
        r.setDepartment("Finance");
        r.setHrApproverId("hr-other");

        assertEquals("hr-other", service.create(r).getHrApproverId());
    }

    @Test
    @DisplayName("an approver who is not an HR Manager is refused")
    void createRefusesANonHrApprover() {
        Requisition r = new Requisition();
        r.setJobTitle("Analyst");
        r.setHrApproverId("recruiter-1");

        assertThrows(IllegalArgumentException.class, () -> service.create(r));
        verify(requisitionRepository, never()).save(any(Requisition.class));
    }

    @Test
    @DisplayName("a department with no HR Manager leaves the HR stage open to every HR Manager")
    void noDepartmentMappingLeavesItUnassigned() {
        Requisition r = new Requisition();
        r.setJobTitle("Analyst");
        r.setDepartment("Legal");
        when(departmentRepository.findByName("Legal")).thenReturn(Optional.empty());

        assertNull(service.create(r).getHrApproverId());
    }

    @Test
    @DisplayName("changing the approver on a draft is stored and audited")
    void draftEditChangesTheApprover() {
        Requisition existing = pendingHr("hr-finance");
        existing.setStatus(RequisitionStatus.DRAFT);
        Requisition edit = new Requisition();
        edit.setJobTitle("Analyst");
        edit.setDepartment("Finance");
        edit.setHrApproverId("hr-other");

        service.update(REQ_ID, edit, "recruiter-1");

        assertEquals("hr-other", existing.getHrApproverId());
        verify(auditLogService).saveLog(anyString(), eq("REQUISITION_UPDATED"), anyString(), anyString(),
                org.mockito.ArgumentMatchers.contains("HR approver"));
    }

    @Test
    @DisplayName("submitting notifies only the assigned HR Manager")
    void submitNotifiesOnlyTheAssignee() {
        Requisition r = pendingHr("hr-finance");
        r.setStatus(RequisitionStatus.DRAFT);
        when(userRepository.findByRole(User.Role.HR_MANAGER)).thenReturn(List.of(hrFinance, hrOther));

        service.submit(REQ_ID, "recruiter-1", "Recruiter");

        verify(notificationService).notifyApprovalRequired("hr-finance", "Requisition", "Analyst");
        verify(notificationService, never()).notifyApprovalRequired(eq("hr-other"), anyString(), anyString());
    }

    @Test
    @DisplayName("the assigned HR Manager can approve")
    void assigneeApproves() {
        Requisition r = pendingHr("hr-finance");

        service.approve(REQ_ID, "hr-finance", "HR Finance", null);

        assertEquals(RequisitionStatus.APPROVED, r.getStatus());
    }

    @Test
    @DisplayName("another HR Manager cannot approve, reject or forward it to themselves")
    void otherHrManagerIsRefused() {
        Requisition r = pendingHr("hr-finance");

        assertThrows(AccessDeniedException.class, () -> service.approve(REQ_ID, "hr-other", "HR Other", null));
        assertThrows(AccessDeniedException.class, () -> service.reject(REQ_ID, "hr-other", "HR Other", null));
        assertThrows(AccessDeniedException.class,
                () -> service.forwardApproval(REQ_ID, "hr-other", "hr-other", "HR Other", null));

        assertEquals(RequisitionStatus.PENDING_HR_APPROVAL, r.getStatus());
        assertEquals("hr-finance", r.getHrApproverId());
        verify(requisitionRepository, never()).save(any(Requisition.class));
    }

    @Test
    @DisplayName("an admin can still decide the HR stage")
    void adminCanDecide() {
        Requisition r = pendingHr("hr-finance");

        service.approve(REQ_ID, "admin-1", "Admin", null);

        assertEquals(RequisitionStatus.APPROVED, r.getStatus());
    }

    @Test
    @DisplayName("a recruiter forwarding for cover hands the HR decision to the new HR Manager")
    void recruiterForwardMovesTheAssignment() {
        Requisition r = pendingHr("hr-finance");

        service.forwardApproval(REQ_ID, "hr-other", "recruiter-1", "Recruiter", "Away until Monday");

        assertEquals("hr-other", r.getHrApproverId());
        verify(notificationService).notifyApprovalRequired("hr-other", "Requisition", "Analyst");
        assertThrows(AccessDeniedException.class, () -> service.approve(REQ_ID, "hr-finance", "HR Finance", null));
        service.approve(REQ_ID, "hr-other", "HR Other", null);
        assertEquals(RequisitionStatus.APPROVED, r.getStatus());
    }

    @Test
    @DisplayName("with no assignee, any HR Manager can approve, as before")
    void unassignedIsOpenToAnyHrManager() {
        Requisition r = pendingHr(null);

        service.approve(REQ_ID, "hr-other", "HR Other", null);

        assertEquals(RequisitionStatus.APPROVED, r.getStatus());
    }
}
