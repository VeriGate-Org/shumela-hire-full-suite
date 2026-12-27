package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.SignOffStateResponse;
import com.arthmatic.shumelahire.entity.PsychometricAssessment;
import com.arthmatic.shumelahire.entity.PsychometricAssessmentStatus;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.SignOffAction;
import com.arthmatic.shumelahire.entity.SignOffStage;
import com.arthmatic.shumelahire.entity.SignOffStatus;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The formal RECOMMENDED BY / SUPPORTED BY / APPROVED BY sign-off chain on a requisition's
 * preferred candidate — register #122, mirroring the real IDC appointment memo's sign-off block.
 */
@ExtendWith(MockitoExtension.class)
class PreferredCandidateSignOffServiceTest {

    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private UserDataRepository userRepository;
    @Mock private NotificationService notificationService;
    @Mock private AuditLogService auditLogService;
    @Mock private PsychometricAssessmentService psychometricAssessmentService;

    @InjectMocks
    private PreferredCandidateSignOffService service;

    private Requisition requisition;
    private User hiringManager;
    private User hrManager;
    private User executive;

    @BeforeEach
    void setUp() {
        requisition = new Requisition();
        requisition.setId("req-1");
        requisition.setJobTitle("Investment Analyst");
        requisition.setPreferredApplicationId("app-1");

        hiringManager = new User();
        hiringManager.setId("hm-1");
        hiringManager.setFirstName("Thabo");
        hiringManager.setLastName("HM");
        hiringManager.setRole(User.Role.HIRING_MANAGER);
        hiringManager.setEnabled(true);

        hrManager = new User();
        hrManager.setId("hr-1");
        hrManager.setFirstName("Jane");
        hrManager.setLastName("HR");
        hrManager.setRole(User.Role.HR_MANAGER);
        hrManager.setEnabled(true);

        executive = new User();
        executive.setId("exec-1");
        executive.setFirstName("Nomsa");
        executive.setLastName("Exec");
        executive.setRole(User.Role.EXECUTIVE);
        executive.setEnabled(true);

        lenient().when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));
        lenient().when(requisitionRepository.save(any(Requisition.class))).thenAnswer(invocation -> invocation.getArgument(0));
        lenient().when(userRepository.findByRole(any(User.Role.class))).thenReturn(List.of());
        lenient().when(psychometricAssessmentService.latestCompletedScoredAssessment(anyString())).thenReturn(Optional.empty());
    }

    @Test
    @DisplayName("starting sign-off requires a preferred candidate already marked")
    void startRequiresPreferredCandidate() {
        requisition.setPreferredApplicationId(null);

        assertThrows(IllegalStateException.class, () -> service.startSignOff("req-1", "hr-1", "Jane HR"));
    }

    @Test
    @DisplayName("starting sign-off sets status PENDING at the first stage and notifies hiring managers")
    void startSetsFirstStageAndNotifies() {
        when(userRepository.findByRole(User.Role.HIRING_MANAGER)).thenReturn(List.of(hiringManager));

        Requisition result = service.startSignOff("req-1", "hr-1", "Jane HR");

        assertThat(result.getSignOffStatus()).isEqualTo(SignOffStatus.PENDING);
        assertThat(result.getSignOffStage()).isEqualTo(SignOffStage.RECOMMENDED_BY);
        verify(notificationService).sendInternalNotification(org.mockito.ArgumentMatchers.eq("hm-1"),
                anyString(), anyString(), any(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("starting sign-off twice while already pending is rejected")
    void startRejectsWhenAlreadyPending() {
        requisition.setSignOffStatus(SignOffStatus.PENDING);
        requisition.setSignOffStage(SignOffStage.RECOMMENDED_BY);

        assertThrows(IllegalStateException.class, () -> service.startSignOff("req-1", "hr-1", "Jane HR"));
    }

    @Test
    @DisplayName("the full three-stage happy path ends in APPROVED without touching the preferred candidate")
    void happyPathEndsApproved() {
        when(userRepository.findById("hm-1")).thenReturn(Optional.of(hiringManager));
        when(userRepository.findById("hr-1")).thenReturn(Optional.of(hrManager));
        when(userRepository.findById("exec-1")).thenReturn(Optional.of(executive));

        service.startSignOff("req-1", "hr-admin-1", "Admin");

        Requisition afterRecommend = service.decide("req-1", SignOffAction.RECOMMEND, "hm-1", "Hiring Manager", "Strong fit");
        assertThat(afterRecommend.getSignOffStage()).isEqualTo(SignOffStage.SUPPORTED_BY);
        assertThat(afterRecommend.getSignOffHistory()).hasSize(1);

        Requisition afterSupport = service.decide("req-1", SignOffAction.SUPPORT, "hr-1", "HR Manager", null);
        assertThat(afterSupport.getSignOffStage()).isEqualTo(SignOffStage.APPROVED_BY);
        assertThat(afterSupport.getSignOffHistory()).hasSize(2);

        Requisition afterApprove = service.decide("req-1", SignOffAction.APPROVE, "exec-1", "Executive", "Approved");
        assertThat(afterApprove.getSignOffStatus()).isEqualTo(SignOffStatus.APPROVED);
        assertThat(afterApprove.getSignOffStage()).isNull();
        assertThat(afterApprove.getSignOffHistory()).hasSize(3);
        assertThat(afterApprove.getPreferredApplicationId()).isEqualTo("app-1");
    }

    @Test
    @DisplayName("an actor without the current stage's role is denied")
    void wrongRoleIsDenied() {
        requisition.setSignOffStatus(SignOffStatus.PENDING);
        requisition.setSignOffStage(SignOffStage.RECOMMENDED_BY);
        when(userRepository.findById("hr-1")).thenReturn(Optional.of(hrManager));

        assertThrows(AccessDeniedException.class,
                () -> service.decide("req-1", SignOffAction.RECOMMEND, "hr-1", "HR Manager", null));
    }

    @Test
    @DisplayName("ADMIN may decide at any stage")
    void adminOverridesRoleCheck() {
        requisition.setSignOffStatus(SignOffStatus.PENDING);
        requisition.setSignOffStage(SignOffStage.RECOMMENDED_BY);
        User admin = new User();
        admin.setId("admin-1");
        admin.setRole(User.Role.ADMIN);
        when(userRepository.findById("admin-1")).thenReturn(Optional.of(admin));

        Requisition result = service.decide("req-1", SignOffAction.RECOMMEND, "admin-1", "Admin", null);

        assertThat(result.getSignOffStage()).isEqualTo(SignOffStage.SUPPORTED_BY);
    }

    @Test
    @DisplayName("an action that doesn't belong to the current stage is rejected")
    void actionMustMatchCurrentStage() {
        requisition.setSignOffStatus(SignOffStatus.PENDING);
        requisition.setSignOffStage(SignOffStage.RECOMMENDED_BY);

        assertThrows(IllegalArgumentException.class,
                () -> service.decide("req-1", SignOffAction.SUPPORT, "hr-1", "HR Manager", null));
    }

    @Test
    @DisplayName("REJECT at any stage ends REJECTED without touching the preferred candidate")
    void rejectAtAnyStageEndsRejected() {
        requisition.setSignOffStatus(SignOffStatus.PENDING);
        requisition.setSignOffStage(SignOffStage.SUPPORTED_BY);
        when(userRepository.findById("hr-1")).thenReturn(Optional.of(hrManager));

        Requisition result = service.decide("req-1", SignOffAction.REJECT, "hr-1", "HR Manager", "Not ready");

        assertThat(result.getSignOffStatus()).isEqualTo(SignOffStatus.REJECTED);
        assertThat(result.getSignOffStage()).isNull();
        assertThat(result.getPreferredApplicationId()).isEqualTo("app-1");
        assertThat(result.getSignOffHistory()).hasSize(1);
    }

    @Test
    @DisplayName("deciding when nothing is pending is rejected")
    void decideRejectedWhenNotPending() {
        assertThrows(IllegalStateException.class,
                () -> service.decide("req-1", SignOffAction.RECOMMEND, "hm-1", "Hiring Manager", null));
        verify(requisitionRepository, never()).save(any());
    }

    @Test
    @DisplayName("getSignOffState flags the psychometric warning when enforcement is on and no scored assessment exists")
    void psychometricWarningTrueWhenEnforcedAndMissing() {
        requisition.setEnforcePsychometricCompletion(true);
        when(psychometricAssessmentService.latestCompletedScoredAssessment("app-1")).thenReturn(Optional.empty());

        SignOffStateResponse response = service.getSignOffState("req-1");

        assertThat(response.isPsychometricWarning()).isTrue();
        assertThat(response.getPsychometricEvidence()).isNull();
    }

    @Test
    @DisplayName("getSignOffState carries evidence and no warning when a scored assessment exists")
    void psychometricWarningFalseWhenScored() {
        requisition.setEnforcePsychometricCompletion(true);
        PsychometricAssessment assessment = new PsychometricAssessment();
        assessment.setStatus(PsychometricAssessmentStatus.COMPLETED);
        assessment.setScore(4);
        assessment.setRecommendation("Strong fit");
        when(psychometricAssessmentService.latestCompletedScoredAssessment("app-1")).thenReturn(Optional.of(assessment));

        SignOffStateResponse response = service.getSignOffState("req-1");

        assertThat(response.isPsychometricWarning()).isFalse();
        assertThat(response.getPsychometricEvidence().score()).isEqualTo(4);
        assertThat(response.getPsychometricEvidence().recommendation()).isEqualTo("Strong fit");
    }

    @Test
    @DisplayName("getSignOffState has no warning when enforcement is off, even without a scored assessment")
    void psychometricWarningFalseWhenEnforcementOff() {
        requisition.setEnforcePsychometricCompletion(false);

        SignOffStateResponse response = service.getSignOffState("req-1");

        assertThat(response.isPsychometricWarning()).isFalse();
    }

    @Test
    @DisplayName("getSignOffState resolves each stage's named assignee from the requisition's own fields")
    void getSignOffStateResolvesAssignees() {
        requisition.setHiringManagerId("hm-1");
        requisition.setHrApproverId("hr-1");
        requisition.setExecutiveApproverId("exec-1");
        when(userRepository.findById("hm-1")).thenReturn(Optional.of(hiringManager));
        when(userRepository.findById("hr-1")).thenReturn(Optional.of(hrManager));
        when(userRepository.findById("exec-1")).thenReturn(Optional.of(executive));

        SignOffStateResponse response = service.getSignOffState("req-1");

        assertThat(response.getRecommendedBy().userId()).isEqualTo("hm-1");
        assertThat(response.getRecommendedBy().name()).isEqualTo("Thabo HM");
        assertThat(response.getSupportedBy().name()).isEqualTo("Jane HR");
        assertThat(response.getApprovedBy().name()).isEqualTo("Nomsa Exec");
    }

    @Test
    @DisplayName("getSignOffState leaves a stage's assignee null when nobody is named on the requisition")
    void getSignOffStateAssigneeNullWhenUnset() {
        SignOffStateResponse response = service.getSignOffState("req-1");

        assertThat(response.getRecommendedBy()).isNull();
        assertThat(response.getSupportedBy()).isNull();
        assertThat(response.getApprovedBy()).isNull();
    }

    @Test
    @DisplayName("a named assignee may decide their stage even though others hold the same role")
    void namedAssigneeMayDecide() {
        requisition.setSignOffStatus(SignOffStatus.PENDING);
        requisition.setSignOffStage(SignOffStage.RECOMMENDED_BY);
        requisition.setHiringManagerId("hm-1");
        when(userRepository.findById("hm-1")).thenReturn(Optional.of(hiringManager));

        Requisition result = service.decide("req-1", SignOffAction.RECOMMEND, "hm-1", "Thabo HM", null);

        assertThat(result.getSignOffStage()).isEqualTo(SignOffStage.SUPPORTED_BY);
    }

    @Test
    @DisplayName("a different person holding the same role as the named assignee is denied")
    void differentPersonSameRoleIsDeniedWhenAssigned() {
        requisition.setSignOffStatus(SignOffStatus.PENDING);
        requisition.setSignOffStage(SignOffStage.RECOMMENDED_BY);
        requisition.setHiringManagerId("hm-1");
        User otherHiringManager = new User();
        otherHiringManager.setId("hm-2");
        otherHiringManager.setRole(User.Role.HIRING_MANAGER);
        when(userRepository.findById("hm-2")).thenReturn(Optional.of(otherHiringManager));

        assertThrows(AccessDeniedException.class,
                () -> service.decide("req-1", SignOffAction.RECOMMEND, "hm-2", "Other HM", null));
    }

    @Test
    @DisplayName("startSignOff notifies the named Hiring Manager directly, not a role-wide broadcast")
    void startNotifiesNamedAssigneeDirectly() {
        requisition.setHiringManagerId("hm-1");
        when(userRepository.findById("hm-1")).thenReturn(Optional.of(hiringManager));
        User otherHiringManager = new User();
        otherHiringManager.setId("hm-2");
        otherHiringManager.setRole(User.Role.HIRING_MANAGER);
        otherHiringManager.setEnabled(true);
        lenient().when(userRepository.findByRole(User.Role.HIRING_MANAGER)).thenReturn(List.of(hiringManager, otherHiringManager));

        service.startSignOff("req-1", "hr-admin-1", "Admin");

        verify(notificationService).sendInternalNotification(org.mockito.ArgumentMatchers.eq("hm-1"),
                anyString(), anyString(), any(), any(), anyString(), anyString());
        verify(notificationService, never()).sendInternalNotification(org.mockito.ArgumentMatchers.eq("hm-2"),
                anyString(), anyString(), any(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("reassignStage moves the stage's assignee, records history and notifies the new assignee")
    void reassignStageHappyPath() {
        requisition.setSignOffStatus(SignOffStatus.PENDING);
        requisition.setSignOffStage(SignOffStage.SUPPORTED_BY);
        requisition.setHrApproverId("hr-1");
        when(userRepository.findById("hr-1")).thenReturn(Optional.of(hrManager));
        User otherHrManager = new User();
        otherHrManager.setId("hr-2");
        otherHrManager.setFirstName("Other");
        otherHrManager.setLastName("HR");
        otherHrManager.setRole(User.Role.HR_MANAGER);
        when(userRepository.findById("hr-2")).thenReturn(Optional.of(otherHrManager));

        Requisition result = service.reassignStage("req-1", "hr-2", "hr-1", "Jane HR", "Going on leave");

        assertThat(result.getHrApproverId()).isEqualTo("hr-2");
        assertThat(result.getSignOffHistory()).hasSize(1);
        assertThat(result.getSignOffHistory().get(0).getAction()).isEqualTo(SignOffAction.REASSIGN);
        verify(notificationService).sendInternalNotification(org.mockito.ArgumentMatchers.eq("hr-2"),
                anyString(), anyString(), any(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("reassignStage rejects a new assignee who doesn't hold the stage's required role")
    void reassignStageRejectsWrongRole() {
        requisition.setSignOffStatus(SignOffStatus.PENDING);
        requisition.setSignOffStage(SignOffStage.SUPPORTED_BY);
        when(userRepository.findById("hm-1")).thenReturn(Optional.of(hiringManager));

        assertThrows(IllegalArgumentException.class,
                () -> service.reassignStage("req-1", "hm-1", null, "Admin", null));
    }

    @Test
    @DisplayName("reassignStage rejects when nothing is pending")
    void reassignStageRejectsWhenNotPending() {
        assertThrows(IllegalStateException.class,
                () -> service.reassignStage("req-1", "hr-2", "hr-1", "Jane HR", null));
    }

    @Test
    @DisplayName("reassignStage is denied to a same-role person who isn't the current assignee")
    void reassignStageDeniedToWrongPerson() {
        requisition.setSignOffStatus(SignOffStatus.PENDING);
        requisition.setSignOffStage(SignOffStage.SUPPORTED_BY);
        requisition.setHrApproverId("hr-1");
        User otherHrManager = new User();
        otherHrManager.setId("hr-2");
        otherHrManager.setRole(User.Role.HR_MANAGER);
        when(userRepository.findById("hr-2")).thenReturn(Optional.of(otherHrManager));

        assertThrows(AccessDeniedException.class,
                () -> service.reassignStage("req-1", "hr-2", "hr-2", "Other HR", null));
    }

    @Test
    @DisplayName("eligibleApprovers returns everyone holding the current pending stage's role")
    void eligibleApproversScopedToCurrentStage() {
        requisition.setSignOffStatus(SignOffStatus.PENDING);
        requisition.setSignOffStage(SignOffStage.SUPPORTED_BY);
        when(userRepository.findByRole(User.Role.HR_MANAGER)).thenReturn(List.of(hrManager));

        assertThat(service.eligibleApprovers("req-1")).containsExactly(hrManager);
    }

    @Test
    @DisplayName("eligibleApprovers is empty when nothing is pending")
    void eligibleApproversEmptyWhenNotPending() {
        assertThat(service.eligibleApprovers("req-1")).isEmpty();
    }
}
