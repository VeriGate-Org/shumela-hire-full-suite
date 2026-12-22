package com.arthmatic.shumelahire.approval;

import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.JobPostingStatus;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.SalaryRecommendation;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.service.SalaryRecommendationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import com.arthmatic.shumelahire.security.ApprovalAuthority;

import org.springframework.security.core.Authentication;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PendingApprovalsServiceTest {

    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private OfferDataRepository offerRepository;
    @Mock private SalaryRecommendationService salaryRecommendationService;
    @Mock private ApprovalAuthority approvalAuthority;
    @Mock private com.arthmatic.shumelahire.security.ActorResolver actorResolver;

    /**
     * A stand-in for the signed-in caller.
     *
     * <p>The level no longer travels with the call — it is read from the user record — so the tests
     * pass a viewer and set what the authority says about them.
     */
    private final Authentication viewer = new UsernamePasswordAuthenticationToken("someone", "x",
            // An administrator decides every source, so these aggregation tests see all of them.
            // What each other role sees is pinned in the "who sees what" tests below.
            List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_ADMIN")));

    /** Say what this caller may approve, the way the user record would. */
    private void approvalLevel(int level) {
        when(approvalAuthority.levelFor(any())).thenReturn(level);
    }

    private PendingApprovalsService service;

    @BeforeEach
    void setUp() {
        service = new PendingApprovalsService(requisitionRepository, jobPostingRepository,
                offerRepository, salaryRecommendationService, approvalAuthority, actorResolver);
        approvalLevel(0);
        // Default: every source answers with nothing.
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(any()))
                .thenReturn(Collections.emptyList());
        when(jobPostingRepository.findByStatusOrderByCreatedAtDesc(any()))
                .thenReturn(Collections.emptyList());
        when(offerRepository.findOffersRequiringApproval(org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(Collections.emptyList());
        when(salaryRecommendationService.getPendingApproval()).thenReturn(Collections.emptyList());
    }

    private static Requisition requisition(String id, String title, BigDecimal ceiling, LocalDateTime updated) {
        Requisition r = new Requisition();
        r.setId(id);
        r.setJobTitle(title);
        r.setDepartment("Enterprise Risk Management");
        r.setSalaryMax(ceiling);
        r.setUpdatedAt(updated);
        return r;
    }

    private static SalaryRecommendation salaryRec(String id, BigDecimal recommended, LocalDateTime updated) {
        SalaryRecommendation rec = new SalaryRecommendation();
        rec.setId(id);
        rec.setPositionTitle("Risk Manager");
        rec.setRecommendedSalary(recommended);
        rec.setUpdatedAt(updated);
        return rec;
    }

    @Test
    @DisplayName("Items from every source arrive in one list, oldest first")
    void aggregatesAndSortsByWait() {
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_HR_APPROVAL))
                .thenReturn(List.of(requisition("r1", "Chief Audit Executive",
                        new BigDecimal("1450000"), LocalDateTime.of(2026, 8, 5, 9, 0))));
        when(salaryRecommendationService.getPendingApproval())
                .thenReturn(List.of(salaryRec("s1", new BigDecimal("1300000"),
                        LocalDateTime.of(2026, 8, 20, 9, 0))));

        // An approval level is supplied so every source can answer; with none, offers are
        // legitimately unavailable and the result would be partial by design.
        approvalLevel(2);
        PendingApprovalsResult result = service.pendingFor(viewer);

        assertEquals(2, result.getTotal());
        assertEquals("r1", result.getItems().get(0).getId(), "the 5 August item waited longest");
        assertEquals("s1", result.getItems().get(1).getId());
        assertFalse(result.isPartial());
    }

    @Test
    @DisplayName("A failed source is reported, and the rest still come back")
    void failedSourceIsReportedNotSwallowed() {
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(any()))
                .thenThrow(new RuntimeException("Dynamo unavailable"));
        when(salaryRecommendationService.getPendingApproval())
                .thenReturn(List.of(salaryRec("s1", new BigDecimal("900000"), LocalDateTime.now())));

        PendingApprovalsResult result = service.pendingFor(viewer);

        assertTrue(result.isPartial(), "a failure must be visible to the caller");
        assertTrue(result.getUnavailableSources().containsKey("requisitions"));
        assertTrue(result.getUnavailableSources().get("requisitions").contains("Dynamo unavailable"),
                "the reason must survive, not just the fact of failure");
        assertEquals(1, result.getTotal(), "the sources that answered still answer");
    }

    @Test
    @DisplayName("Every source failing gives an empty list that is explicitly partial, not 'nothing pending'")
    void totalFailureIsDistinguishableFromNothingPending() {
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(any()))
                .thenThrow(new RuntimeException("down"));
        when(jobPostingRepository.findByStatusOrderByCreatedAtDesc(any()))
                .thenThrow(new RuntimeException("down"));
        when(salaryRecommendationService.getPendingApproval())
                .thenThrow(new RuntimeException("down"));

        approvalLevel(2);
        PendingApprovalsResult result = service.pendingFor(viewer);

        assertEquals(0, result.getTotal());
        assertTrue(result.isPartial());
        assertEquals(3, result.getUnavailableSources().size());
    }

    @Test
    @DisplayName("A quiet day is empty and NOT partial — the opposite case must be distinguishable")
    void nothingPendingIsNotPartial() {
        approvalLevel(2);
        PendingApprovalsResult result = service.pendingFor(viewer);

        assertEquals(0, result.getTotal());
        assertFalse(result.isPartial(), "no work is not the same as no answer");
        assertTrue(result.getUnavailableSources().isEmpty());
    }

    @Test
    @DisplayName("Without an approval level, offers are skipped with a reason rather than silently absent")
    void offersSkippedWhenLevelUnknown() {
        PendingApprovalsResult result = service.pendingFor(viewer);

        assertTrue(result.getUnavailableSources().containsKey("offers"));
        assertTrue(result.getUnavailableSources().get("offers").contains("approval level"));
        verifyNoInteractions(offerRepository);
    }

    @Test
    @DisplayName("With an approval level, offers are read and marked as genuinely the caller's")
    void offersAreAssignedWhenFilteredByLevel() {
        Offer offer = new Offer();
        offer.setId("o1");
        offer.setJobTitle("ICT Business Analyst");
        offer.setOfferNumber("OF-2026-0031");
        offer.setBaseSalary(new BigDecimal("780000"));
        offer.setCreatedAt(LocalDateTime.of(2026, 8, 18, 9, 0));
        when(offerRepository.findOffersRequiringApproval(2)).thenReturn(List.of(offer));

        approvalLevel(2);
        PendingApprovalsResult result = service.pendingFor(viewer);

        assertEquals(1, result.getTotal());
        PendingApproval item = result.getItems().get(0);
        assertEquals(PendingApproval.Assignment.YOURS, item.getAssignment(),
                "the source filtered by this user, so the item really is theirs");
        assertEquals(1, result.getAssignedToYou());
    }

    @Test
    @DisplayName("Requisitions and salary recommendations are unconfirmed — the source cannot say whose they are")
    void unfilterableSourcesAreMarkedUnconfirmed() {
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_HR_APPROVAL))
                .thenReturn(List.of(requisition("r1", "Risk Manager",
                        new BigDecimal("1100000"), LocalDateTime.now())));

        PendingApprovalsResult result = service.pendingFor(viewer);

        assertEquals(PendingApproval.Assignment.UNCONFIRMED, result.getItems().get(0).getAssignment());
        assertEquals(0, result.getAssignedToYou(), "nothing may be claimed as the caller's here");
    }

    @Test
    @DisplayName("A requisition with no band says so instead of reporting zero")
    void unpricedRequisitionHasNoStakeAmount() {
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_HR_APPROVAL))
                .thenReturn(List.of(requisition("r1", "Communications Officer", null, LocalDateTime.now())));

        PendingApproval item = service.pendingFor(viewer).getItems().get(0);

        assertNull(item.getStakeAmount(), "absent must not become zero");
        assertEquals("No band recorded", item.getStakeLabel());
    }

    @Test
    @DisplayName("A job advert commits no money, and says that rather than leaving a blank")
    void jobAdvertHasNoMonetaryStake() {
        JobPosting posting = new JobPosting();
        posting.setId("j1");
        posting.setTitle("Investment Analyst");
        posting.setSubmittedForApprovalAt(LocalDateTime.now());
        when(jobPostingRepository.findByStatusOrderByCreatedAtDesc(JobPostingStatus.PENDING_APPROVAL))
                .thenReturn(List.of(posting));

        PendingApproval item = service.pendingFor(viewer).getItems().get(0);

        assertNull(item.getStakeAmount());
        assertTrue(item.getStakeLabel().contains("no financial commitment"));
    }

    @Test
    @DisplayName("Value held up sums only real amounts, and is null when there are none")
    void valueHeldUpIgnoresNonMonetaryItems() {
        JobPosting posting = new JobPosting();
        posting.setId("j1");
        posting.setTitle("Investment Analyst");
        posting.setSubmittedForApprovalAt(LocalDateTime.now());
        when(jobPostingRepository.findByStatusOrderByCreatedAtDesc(JobPostingStatus.PENDING_APPROVAL))
                .thenReturn(List.of(posting));

        assertNull(service.pendingFor(viewer).getValueHeldUp(),
                "an advert-only queue holds up no money, which is not the same as R0");

        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_HR_APPROVAL))
                .thenReturn(List.of(requisition("r1", "Risk Manager",
                        new BigDecimal("1100000"), LocalDateTime.now())));

        assertEquals(0, new BigDecimal("1100000").compareTo(service.pendingFor(viewer).getValueHeldUp()));
    }

    @Test
    @DisplayName("Counts by kind let the caller build the strip without regrouping the list")
    void countsByKind() {
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_HR_APPROVAL))
                .thenReturn(List.of(requisition("r1", "A", new BigDecimal("1"), LocalDateTime.now())));
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL))
                .thenReturn(List.of(requisition("r2", "B", new BigDecimal("2"), LocalDateTime.now())));
        when(salaryRecommendationService.getPendingApproval())
                .thenReturn(List.of(salaryRec("s1", new BigDecimal("3"), LocalDateTime.now())));

        PendingApprovalsResult result = service.pendingFor(viewer);

        assertEquals(2, result.getCountsByKind().get("REQUISITION"));
        assertEquals(1, result.getCountsByKind().get("SALARY_RECOMMENDATION"));
        assertNull(result.getCountsByKind().get("LEAVE"), "leave is not read by this service yet");
    }

    @Test
    @DisplayName("Both pending requisition stages are read, not only the first")
    void readsEveryPendingRequisitionStage() {
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL))
                .thenReturn(List.of(requisition("r2", "Risk Manager",
                        new BigDecimal("1100000"), LocalDateTime.now())));

        PendingApprovalsResult result = service.pendingFor(viewer);

        assertEquals(1, result.getTotal(), "an executive-stage requisition must not be missed");
        assertEquals("PENDING_EXECUTIVE_APPROVAL", result.getItems().get(0).getStage());
    }

    @Test
    @DisplayName("Register #49: a parallel-pending requisition contributes two items, one per stage")
    void parallelPendingRequisitionContributesTwoItems() {
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(
                RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL))
                .thenReturn(List.of(requisition("r3", "Risk Manager",
                        new BigDecimal("1100000"), LocalDateTime.now())));

        PendingApprovalsResult result = service.pendingFor(viewer);

        assertEquals(2, result.getTotal(),
                "both HR and Executive owe a decision on this one requisition");
        List<String> stages = result.getItems().stream().map(PendingApproval::getStage).toList();
        assertTrue(stages.contains("HR_MANAGER"));
        assertTrue(stages.contains("EXECUTIVE"));
        // Both items describe the same requisition.
        assertTrue(result.getItems().stream().allMatch(item -> "r3".equals(item.getId())));
    }

    // ── HR approver assignment ──────────────────────────────────────────────────────────────

    private Authentication signedInAs(String userId, String role) {
        Authentication auth = new UsernamePasswordAuthenticationToken(userId, "x",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority(role)));
        when(actorResolver.userId(auth)).thenReturn(java.util.Optional.of(userId));
        return auth;
    }

    private void pendingHr(String id, String hrApproverId) {
        Requisition r = requisition(id, "Analyst " + id, new BigDecimal("500000"), LocalDateTime.of(2026, 9, 1, 9, 0));
        r.setHrApproverId(hrApproverId);
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_HR_APPROVAL))
                .thenReturn(List.of(r));
    }

    @Test
    @DisplayName("An HR Manager's queue holds a requisition assigned to them, marked as theirs")
    void hrManagerSeesTheirOwnAssignment() {
        pendingHr("r1", "hr-1");

        PendingApprovalsResult result = service.pendingFor(signedInAs("hr-1", "ROLE_HR_MANAGER"));

        assertEquals(1, result.getTotal());
        assertEquals(PendingApproval.Assignment.YOURS, result.getItems().get(0).getAssignment());
    }

    @Test
    @DisplayName("An HR Manager does not see a requisition assigned to another HR Manager")
    void hrManagerDoesNotSeeAnotherAssignment() {
        pendingHr("r1", "hr-1");

        PendingApprovalsResult result = service.pendingFor(signedInAs("hr-2", "ROLE_HR_MANAGER"));

        assertEquals(0, result.getTotal());
    }

    @Test
    @DisplayName("An unassigned requisition is still offered to every HR Manager")
    void unassignedStaysOpen() {
        pendingHr("r1", null);

        PendingApprovalsResult result = service.pendingFor(signedInAs("hr-2", "ROLE_HR_MANAGER"));

        assertEquals(1, result.getTotal());
        assertEquals(PendingApproval.Assignment.UNCONFIRMED, result.getItems().get(0).getAssignment());
    }

    @Test
    @DisplayName("An administrator still sees every pending requisition")
    void adminSeesEverything() {
        pendingHr("r1", "hr-1");

        PendingApprovalsResult result = service.pendingFor(signedInAs("admin-1", "ROLE_ADMIN"));

        assertEquals(1, result.getTotal());
    }

    // ── Who sees what: only what the viewer can decide ──────────────────────────────────────

    private void everySourceHasOne() {
        Requisition hr = requisition("r-hr", "HR stage", new BigDecimal("60000"), LocalDateTime.of(2026, 12, 16, 7, 42));
        Requisition exec = requisition("r-exec", "Executive stage", new BigDecimal("2000000"), LocalDateTime.of(2026, 12, 16, 8, 0));
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_HR_APPROVAL))
                .thenReturn(List.of(hr));
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL))
                .thenReturn(List.of(exec));
        com.arthmatic.shumelahire.entity.JobPosting advert = new com.arthmatic.shumelahire.entity.JobPosting();
        advert.setId("j1");
        advert.setTitle("Advert");
        when(jobPostingRepository.findByStatusOrderByCreatedAtDesc(com.arthmatic.shumelahire.entity.JobPostingStatus.PENDING_APPROVAL))
                .thenReturn(List.of(advert));
        when(salaryRecommendationService.getPendingApproval())
                .thenReturn(List.of(salaryRec("s1", new BigDecimal("900000"), LocalDateTime.of(2026, 12, 17, 9, 0))));
    }

    private List<String> idsFor(String role) {
        return service.pendingFor(signedInAs("u-" + role, role)).getItems().stream()
                .map(PendingApproval::getId).sorted().toList();
    }

    @Test
    @DisplayName("An HR Manager's own job advert waits on somebody else, not on them")
    void ownAdvertIsNotInYourQueue() {
        JobPosting own = new JobPosting();
        own.setId("j-own");
        own.setTitle("Own advert");
        own.setCreatedBy("hr-1");
        JobPosting resubmitted = new JobPosting();
        resubmitted.setId("j-resubmitted");
        resubmitted.setTitle("Resubmitted advert");
        resubmitted.setCreatedBy("rec-1");
        resubmitted.setSubmittedBy("hr-1");
        when(jobPostingRepository.findByStatusOrderByCreatedAtDesc(JobPostingStatus.PENDING_APPROVAL))
                .thenReturn(List.of(own, resubmitted));

        PendingApprovalsResult raiser = service.pendingFor(signedInAs("hr-1", "ROLE_HR_MANAGER"));
        assertEquals(0, raiser.getTotal());
        assertEquals(2, raiser.getRaisedByYou().size());

        assertEquals(2, service.pendingFor(signedInAs("hr-2", "ROLE_HR_MANAGER")).getTotal());
    }

    @Test
    @DisplayName("A Recruiter decides none of these, so their queue holds none of them")
    void recruiterSeesNothing() {
        everySourceHasOne();

        PendingApprovalsResult result = service.pendingFor(signedInAs("u-rec", "ROLE_RECRUITER"));
        assertEquals(0, result.getTotal());
        // None of these was raised by this Recruiter either, so nothing is listed as theirs.
        assertEquals(List.of(), result.getRaisedByYou());
    }

    @Test
    @DisplayName("A Hiring Manager decides none of these either")
    void hiringManagerSeesNothing() {
        everySourceHasOne();

        assertEquals(List.of(), idsFor("ROLE_HIRING_MANAGER"));
    }

    @Test
    @DisplayName("An HR Manager sees the HR stage, job adverts and salary recommendations, not the executive stage")
    void hrManagerSeesWhatTheyDecide() {
        everySourceHasOne();

        assertEquals(List.of("j1", "r-hr", "s1"), idsFor("ROLE_HR_MANAGER"));
    }

    @Test
    @DisplayName("An Executive sees the executive stage and salary recommendations only")
    void executiveSeesWhatTheyDecide() {
        everySourceHasOne();

        assertEquals(List.of("r-exec", "s1"), idsFor("ROLE_EXECUTIVE"));
    }

    @Test
    @DisplayName("The raiser is named, not shown as a user id; an unknown id is dropped")
    void raiserIsNamed() {
        com.arthmatic.shumelahire.repository.UserDataRepository users =
                org.mockito.Mockito.mock(com.arthmatic.shumelahire.repository.UserDataRepository.class);
        service.setUserRepository(users);
        com.arthmatic.shumelahire.entity.User admin = new com.arthmatic.shumelahire.entity.User();
        admin.setFirstName("Thandi");
        admin.setLastName("Mokoena");
        String known = "0deea9ba-5eeb-4bd4-a34b-63fa81af9192";
        String unknown = "11111111-2222-3333-4444-555555555555";
        when(users.findById(known)).thenReturn(java.util.Optional.of(admin));
        when(users.findById(unknown)).thenReturn(java.util.Optional.empty());
        Requisition a = requisition("r1", "A", new BigDecimal("1"), LocalDateTime.of(2026, 12, 1, 9, 0));
        a.setCreatedBy(known);
        Requisition b = requisition("r2", "B", new BigDecimal("1"), LocalDateTime.of(2026, 12, 2, 9, 0));
        b.setCreatedBy(unknown);
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_HR_APPROVAL))
                .thenReturn(List.of(a, b));

        List<PendingApproval> items = service.pendingFor(viewer).getItems();

        assertEquals("Thandi Mokoena", items.get(0).getRaisedBy());
        assertEquals(null, items.get(1).getRaisedBy());
    }

    // ── Raised by the viewer, waiting on someone else ───────────────────────────────────────

    private com.arthmatic.shumelahire.repository.UserDataRepository namedUsers() {
        com.arthmatic.shumelahire.repository.UserDataRepository users =
                org.mockito.Mockito.mock(com.arthmatic.shumelahire.repository.UserDataRepository.class);
        com.arthmatic.shumelahire.entity.User hr = new com.arthmatic.shumelahire.entity.User();
        hr.setFirstName("Sipho");
        hr.setLastName("Dlamini");
        when(users.findById("hr-1")).thenReturn(java.util.Optional.of(hr));
        service.setUserRepository(users);
        return users;
    }

    private Requisition raised(String id, String by, RequisitionStatus status, String hrApproverId) {
        Requisition r = requisition(id, "Human Capital Business Partner", new BigDecimal("60000"),
                LocalDateTime.of(2026, 12, 16, 7, 42));
        r.setCreatedBy(by);
        r.setStatus(status);
        r.setHrApproverId(hrApproverId);
        return r;
    }

    @Test
    @DisplayName("A Recruiter sees their own pending requisitions, and whom each is waiting on")
    void recruiterSeesWhatTheyRaised() {
        namedUsers();
        when(requisitionRepository.findByCreatedBy("rec-1")).thenReturn(List.of(
                raised("mine-hr", "rec-1", RequisitionStatus.PENDING_HR_APPROVAL, "hr-1"),
                raised("mine-exec", "rec-1", RequisitionStatus.PENDING_EXECUTIVE_APPROVAL, null),
                raised("mine-done", "rec-1", RequisitionStatus.APPROVED, null),
                raised("mine-draft", "rec-1", RequisitionStatus.DRAFT, null)));

        PendingApprovalsResult result = service.pendingFor(signedInAs("rec-1", "ROLE_RECRUITER"));

        assertEquals(0, result.getTotal(), "nothing waits on a Recruiter");
        List<PendingApproval> mine = result.getRaisedByYou();
        assertEquals(List.of("mine-hr", "mine-exec"), mine.stream().map(PendingApproval::getId).toList());
        assertEquals("HR approval · Sipho Dlamini", mine.get(0).getWaitingOn());
        assertEquals("Executive approval", mine.get(1).getWaitingOn());
        assertNull(mine.get(0).getRaisedBy(), "the viewer raised it; the row need not say so");
    }

    @Test
    @DisplayName("An unassigned HR stage says only that it is waiting on HR")
    void unassignedHrStage() {
        namedUsers();
        when(requisitionRepository.findByCreatedBy("rec-1")).thenReturn(List.of(
                raised("r1", "rec-1", RequisitionStatus.PENDING_HR_APPROVAL, null)));

        PendingApprovalsResult result = service.pendingFor(signedInAs("rec-1", "ROLE_RECRUITER"));

        assertEquals("HR approval", result.getRaisedByYou().get(0).getWaitingOn());
    }

    @Test
    @DisplayName("Something the viewer can decide stays in their queue, not in raised-by-you as well")
    void noDuplicateWhenViewerDecides() {
        namedUsers();
        Requisition own = raised("r1", "hr-2", RequisitionStatus.PENDING_HR_APPROVAL, null);
        when(requisitionRepository.findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_HR_APPROVAL))
                .thenReturn(List.of(own));
        when(requisitionRepository.findByCreatedBy("hr-2")).thenReturn(List.of(own));

        PendingApprovalsResult result = service.pendingFor(signedInAs("hr-2", "ROLE_HR_MANAGER"));

        assertEquals(1, result.getTotal());
        assertEquals(List.of(), result.getRaisedByYou());
    }

    @Test
    @DisplayName("A failure reading raised-by-you is reported and leaves the queue intact")
    void raisedByYouFailureIsReported() {
        pendingHr("r1", null);
        when(requisitionRepository.findByCreatedBy(any())).thenThrow(new IllegalStateException("index down"));

        PendingApprovalsResult result = service.pendingFor(signedInAs("hr-2", "ROLE_HR_MANAGER"));

        assertEquals(1, result.getTotal());
        assertTrue(result.getUnavailableSources().containsKey("raisedByYou.requisitions"));
    }

    // ── Who gets a queue at all ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("A Recruiter is never an approver, even with a level, and is not told offers are missing")
    void recruiterIsNotAnApprover() {
        approvalLevel(2);

        PendingApprovalsResult result = service.pendingFor(signedInAs("rec-1", "ROLE_RECRUITER"));

        assertFalse(result.isApprover());
        assertFalse(result.isPartial());
        org.mockito.Mockito.verify(offerRepository, org.mockito.Mockito.never())
                .findOffersRequiringApproval(org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    @DisplayName("HR Managers, Executives and Administrators are approvers; a Hiring Manager only with a level")
    void approversByRole() {
        for (String role : List.of("ROLE_ADMIN", "ROLE_HR_MANAGER", "ROLE_EXECUTIVE")) {
            assertTrue(service.pendingFor(signedInAs("u", role)).isApprover(), role);
        }
        assertFalse(service.pendingFor(signedInAs("hm", "ROLE_HIRING_MANAGER")).isApprover());
        approvalLevel(1);
        assertTrue(service.pendingFor(signedInAs("hm", "ROLE_HIRING_MANAGER")).isApprover());
    }

    @Test
    @DisplayName("Offers and salary recommendations a Recruiter raised are listed, whichever id they were stored under")
    void raisedOffersAndSalaries() {
        Authentication recruiter = new UsernamePasswordAuthenticationToken("sign-in-name", "x",
                List.of(new org.springframework.security.core.authority.SimpleGrantedAuthority("ROLE_RECRUITER")));
        when(actorResolver.userId(recruiter)).thenReturn(java.util.Optional.of("rec-1"));
        Offer mine = new Offer();
        mine.setId("o-mine");
        mine.setCreatedBy("rec-1");
        Offer other = new Offer();
        other.setId("o-other");
        other.setCreatedBy("rec-2");
        when(offerRepository.findByStatus(com.arthmatic.shumelahire.entity.OfferStatus.PENDING_APPROVAL))
                .thenReturn(List.of(mine, other));
        SalaryRecommendation rec = salaryRec("s-mine", BigDecimal.TEN, LocalDateTime.now());
        rec.setRequestedBy("sign-in-name");
        when(salaryRecommendationService.getPendingApproval()).thenReturn(List.of(rec));

        List<String> ids = service.pendingFor(recruiter).getRaisedByYou().stream()
                .map(PendingApproval::getId).sorted().toList();

        assertEquals(List.of("o-mine", "s-mine"), ids);
    }
}
