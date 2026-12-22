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

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** Who can be on a requisition's team, and that the team can still change after submission. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RequisitionTeamTest {

    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private UserDataRepository userRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private RequisitionTeamNotifier teamNotifier;
    @Mock private NotificationService notificationService;

    private RequisitionService service;

    @BeforeEach
    void setUp() {
        service = new RequisitionService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "userRepository", userRepository);
        ReflectionTestUtils.setField(service, "auditLogService", auditLogService);
        ReflectionTestUtils.setField(service, "teamNotifier", teamNotifier);
        ReflectionTestUtils.setField(service, "notificationService", notificationService);
        ReflectionTestUtils.setField(service, "delegationMatrixService", new DelegationMatrixService());
        ReflectionTestUtils.setField(service, "htmlSanitizerService", new HtmlSanitizerService());
        when(requisitionRepository.save(any(Requisition.class))).thenAnswer(inv -> inv.getArgument(0));
        user("hr-admin", User.Role.HR_ADMINISTRATOR);
        user("line", User.Role.LINE_MANAGER);
        user("employee", User.Role.EMPLOYEE);
        user("applicant", User.Role.APPLICANT);
    }

    private User user(String id, User.Role role) {
        User u = new User();
        u.setId(id);
        u.setUsername(id);
        u.setFirstName(id);
        u.setRole(role);
        when(userRepository.findById(id)).thenReturn(Optional.of(u));
        return u;
    }

    private Requisition stored(RequisitionStatus status, List<String> team) {
        Requisition r = new Requisition();
        r.setId("req-1");
        r.setJobTitle("Dealmaker");
        r.setStatus(status);
        r.setTeamMemberIds(team);
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(r));
        return r;
    }

    @Test
    @DisplayName("Raising and editing a requisition keep the team, without duplicates")
    void createAndUpdateKeepTheTeam() {
        Requisition raised = new Requisition();
        raised.setJobTitle("Dealmaker");
        raised.setTeamMemberIds(List.of("hr-admin", "line", "hr-admin"));
        assertEquals(List.of("hr-admin", "line"), service.create(raised).getTeamMemberIds());

        stored(RequisitionStatus.DRAFT, null);
        Requisition edit = new Requisition();
        edit.setTeamMemberIds(List.of("line"));
        assertEquals(List.of("line"), service.update("req-1", edit, "hr-1").getTeamMemberIds());
    }

    @Test
    @DisplayName("Employees, applicants, disabled and unknown accounts cannot be added")
    void refusesPeopleWhoDoNotBelong() {
        user("disabled", User.Role.HR_ADMINISTRATOR).setEnabled(false);
        stored(RequisitionStatus.APPROVED, null);
        for (String id : List.of("employee", "applicant", "disabled", "ghost")) {
            IllegalArgumentException e = assertThrows(IllegalArgumentException.class,
                    () -> service.updateTeam("req-1", List.of("hr-admin", id), "hr-1"), id);
            assertTrue(e.getMessage().contains(id));
        }
        verify(requisitionRepository, never()).save(any());
    }

    @Test
    @DisplayName("Someone already on the team who has since left does not block the next change")
    void keepsLeavers() {
        user("line", User.Role.LINE_MANAGER).setEnabled(false);
        stored(RequisitionStatus.APPROVED, List.of("line", "ghost"));

        Requisition saved = service.updateTeam("req-1", List.of("line", "ghost", "hr-admin"), "hr-1");

        assertEquals(List.of("line", "ghost", "hr-admin"), saved.getTeamMemberIds());
    }

    @Test
    @DisplayName("After submission the team can change: only new people are passed on, and it is audited")
    void updateTeamAfterApproval() {
        stored(RequisitionStatus.APPROVED, List.of("line"));

        service.updateTeam("req-1", List.of("hr-admin"), "hr-1");

        verify(teamNotifier).membersAdded(any(), eq(List.of("hr-admin")));
        verify(auditLogService).saveLog(eq("hr-1"), eq("REQUISITION_TEAM_UPDATED"), eq("REQUISITION"), eq("req-1"),
                contains("added hr-admin; removed line"));
    }

    @Test
    @DisplayName("Saving the same team again changes and sends nothing")
    void sameTeamIsANoOp() {
        stored(RequisitionStatus.APPROVED, List.of("hr-admin"));
        service.updateTeam("req-1", List.of("hr-admin"), "hr-1");
        verify(requisitionRepository, never()).save(any());
        verifyNoInteractions(teamNotifier);
    }

    @Test
    @DisplayName("An emptied team is stored as none")
    void emptyTeam() {
        stored(RequisitionStatus.APPROVED, List.of("hr-admin"));
        assertNull(service.updateTeam("req-1", List.of(), "hr-1").getTeamMemberIds());
    }

    @Test
    @DisplayName("Approving tells the team; submitting and rejecting do not")
    void approvalTellsTheTeam() {
        user("hr-1", User.Role.HR_MANAGER);
        stored(RequisitionStatus.PENDING_HR_APPROVAL, List.of("hr-admin"));
        service.reject("req-1", "hr-1", "HR", null);
        verifyNoInteractions(teamNotifier);

        Requisition pending = stored(RequisitionStatus.PENDING_HR_APPROVAL, List.of("hr-admin"));
        service.approve("req-1", "hr-1", "HR", null);
        verify(teamNotifier).requisitionApproved(pending);
    }

    @Test
    @DisplayName("The picker offers staff only, by name")
    void candidates() {
        User zola = user("zola", User.Role.HR_ADMINISTRATOR);
        User anna = user("anna", User.Role.INTERVIEWER);
        User gone = user("gone", User.Role.RECRUITER);
        gone.setEnabled(false);
        List<User> everyone = List.of(zola, anna, gone,
                user("e", User.Role.EMPLOYEE), user("a", User.Role.APPLICANT), user("p", User.Role.PLATFORM_OWNER));
        when(userRepository.findAll()).thenReturn(everyone);
        assertEquals(List.of(anna, zola), service.teamCandidates());
    }
}
