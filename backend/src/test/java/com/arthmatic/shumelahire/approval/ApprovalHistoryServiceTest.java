package com.arthmatic.shumelahire.approval;

import com.arthmatic.shumelahire.approval.ApprovalHistoryEntry.Outcome;
import com.arthmatic.shumelahire.approval.ApprovalHistoryEntry.Relation;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.JobPostingStatus;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferStatus;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.RequisitionApproval;
import com.arthmatic.shumelahire.entity.SalaryRecommendation;
import com.arthmatic.shumelahire.entity.SalaryRecommendationStatus;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.SalaryRecommendationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ApprovalHistoryServiceTest {

    private static final LocalDateTime DAY = LocalDateTime.of(2026, 12, 1, 9, 0);

    private final RequisitionDataRepository requisitions = mock(RequisitionDataRepository.class);
    private final JobPostingDataRepository postings = mock(JobPostingDataRepository.class);
    private final OfferDataRepository offers = mock(OfferDataRepository.class);
    private final SalaryRecommendationService salaries = mock(SalaryRecommendationService.class);
    private final UserDataRepository users = mock(UserDataRepository.class);
    private final ActorResolver actors = mock(ActorResolver.class);
    private ApprovalHistoryService service;

    @BeforeEach
    void setUp() {
        service = new ApprovalHistoryService(requisitions, postings, offers, salaries, users, actors);
        user("rec-1", "Priya", "Naidoo");
        user("hr-1", "Sipho", "Dlamini");
    }

    private void user(String id, String first, String last) {
        User user = new User();
        user.setFirstName(first);
        user.setLastName(last);
        when(users.findById(id)).thenReturn(Optional.of(user));
    }

    private ApprovalHistoryResult historyOf(String userId) {
        Authentication auth = new UsernamePasswordAuthenticationToken("login-" + userId, "x", List.of());
        when(actors.userId(auth)).thenReturn(Optional.of(userId));
        return service.historyFor(auth);
    }

    private static RequisitionApproval step(String role, String action, String actor, LocalDateTime at) {
        RequisitionApproval step = new RequisitionApproval(role, action, actor, null, "a comment");
        step.setTimestamp(at);
        return step;
    }

    private void requisition(RequisitionStatus status, String raiser, RequisitionApproval... log) {
        Requisition r = new Requisition();
        r.setId("r1");
        r.setJobTitle("Risk Manager");
        r.setCreatedBy(raiser);
        r.setStatus(status);
        r.setApprovalHistory(new ArrayList<>(List.of(log)));
        when(requisitions.findAll()).thenReturn(List.of(r));
    }

    @Test
    @DisplayName("An approved requisition is in the raiser's history and in the approver's, each naming the other")
    void bothSides() {
        requisition(RequisitionStatus.APPROVED, "rec-1",
                step("HR_MANAGER", "SUBMIT", "rec-1", DAY),
                step("HR_MANAGER", "APPROVE", "hr-1", DAY.plusDays(1)));

        ApprovalHistoryEntry raised = historyOf("rec-1").items().get(0);
        assertEquals(Relation.RAISED, raised.relation());
        assertEquals(Outcome.APPROVED, raised.outcome());
        assertEquals("Sipho Dlamini", raised.decidedBy());
        assertEquals(DAY.plusDays(1), raised.decidedAt());

        ApprovalHistoryEntry decided = historyOf("hr-1").items().get(0);
        assertEquals(Relation.DECIDED, decided.relation());
        assertEquals("Priya Naidoo", decided.raisedBy());
        assertEquals("HR_MANAGER", decided.stage());

        assertEquals(List.of(), historyOf("someone-else").items());
    }

    @Test
    @DisplayName("Approved by HR under the old two-stage rule but pending again: the approver's history, not yet the raiser's")
    void halfApproved() {
        requisition(RequisitionStatus.PENDING_HR_APPROVAL, "rec-1",
                step("HR_MANAGER", "SUBMIT", "rec-1", DAY),
                step("HR_MANAGER", "APPROVE", "hr-1", DAY.plusDays(1)));

        assertEquals(0, historyOf("rec-1").raisedTotal());
        assertEquals(1, historyOf("hr-1").decidedTotal());
    }

    @Test
    @DisplayName("Clearing both stages is one row; a rejection before a resubmission stays a row of its own")
    void oneRowPerSubmission() {
        requisition(RequisitionStatus.APPROVED, "rec-1",
                step("HR_MANAGER", "SUBMIT", "rec-1", DAY),
                step("HR_MANAGER", "REJECT", "admin", DAY.plusDays(1)),
                step("HR_MANAGER", "SUBMIT", "rec-1", DAY.plusDays(2)),
                step("EXECUTIVE", "SUBMIT", "rec-1", DAY.plusDays(2)),
                step("HR_MANAGER", "APPROVE", "admin", DAY.plusDays(3)),
                step("EXECUTIVE", "APPROVE", "admin", DAY.plusDays(3)));

        List<ApprovalHistoryEntry> items = historyOf("admin").items();

        assertEquals(List.of(Outcome.APPROVED, Outcome.REJECTED),
                items.stream().map(ApprovalHistoryEntry::outcome).toList());
        assertNull(items.get(0).stage());
        assertEquals("a comment", items.get(1).reason());
    }

    @Test
    @DisplayName("Something the viewer raised and approved is listed once")
    void ownDecisionListedOnce() {
        requisition(RequisitionStatus.APPROVED, "admin",
                step("HR_MANAGER", "SUBMIT", "admin", DAY),
                step("HR_MANAGER", "APPROVE", "admin", DAY));

        ApprovalHistoryResult result = historyOf("admin");

        assertEquals(1, result.decidedTotal());
        assertEquals(0, result.raisedTotal());
    }

    @Test
    @DisplayName("A rejected posting names who rejected it; once resubmitted only the rejecter keeps the row")
    void rejectedPosting() {
        JobPosting posting = new JobPosting();
        posting.setId("j1");
        posting.setCreatedBy("rec-1");
        posting.setStatus(JobPostingStatus.REJECTED);
        posting.setRejectedBy("hr-1");
        posting.setRejectedAt(DAY);
        posting.setRejectionReason("Too short");
        when(postings.findAll()).thenReturn(List.of(posting));

        ApprovalHistoryEntry raised = historyOf("rec-1").items().get(0);
        assertEquals("Sipho Dlamini", raised.decidedBy());
        assertEquals("Too short", raised.reason());

        posting.setStatus(JobPostingStatus.PENDING_APPROVAL);
        assertEquals(0, historyOf("rec-1").raisedTotal());
        assertEquals(1, historyOf("hr-1").decidedTotal());
    }

    @Test
    @DisplayName("Salary recommendations are matched on the sign-in name they were stored under")
    void salaryBySignInName() {
        SalaryRecommendation rec = new SalaryRecommendation();
        rec.setId("s1");
        rec.setRequestedBy("login-rec-1");
        rec.setApprovedBy("login-hr-1");
        rec.setApprovedAt(DAY);
        rec.setStatus(SalaryRecommendationStatus.APPROVED);
        when(salaries.getAll()).thenReturn(List.of(rec));

        assertEquals(1, historyOf("rec-1").raisedTotal());
        assertEquals(1, historyOf("hr-1").decidedTotal());
    }

    @Test
    @DisplayName("An offer the candidate declined was still approved, and the decline reason is not the approver's")
    void declinedOffer() {
        Offer offer = new Offer();
        offer.setId("o1");
        offer.setCreatedBy("rec-1");
        offer.setRejectedBy("hr-1");
        offer.setRejectedAt(DAY);
        offer.setApprovedBy("hr-1");
        offer.setApprovedAt(DAY.plusDays(1));
        offer.setStatus(OfferStatus.DECLINED);
        offer.setRejectionReason("Took another job");
        when(offers.findAll()).thenReturn(List.of(offer));

        assertEquals(Outcome.APPROVED, historyOf("rec-1").items().get(0).outcome());
        assertTrue(historyOf("hr-1").items().stream().allMatch(item -> item.reason() == null));
    }

    @Test
    @DisplayName("Entries are capped per relation, newest kept, and the totals still count everything")
    void capped() {
        List<JobPosting> many = new ArrayList<>();
        for (int i = 0; i < ApprovalHistoryService.LIMIT + 5; i++) {
            JobPosting posting = new JobPosting();
            posting.setId("j" + i);
            posting.setStatus(JobPostingStatus.PUBLISHED);
            posting.setApprovedBy("hr-1");
            posting.setApprovedAt(DAY.plusDays(i));
            many.add(posting);
        }
        when(postings.findAll()).thenReturn(many);

        ApprovalHistoryResult result = historyOf("hr-1");

        assertEquals(ApprovalHistoryService.LIMIT, result.items().size());
        assertEquals(ApprovalHistoryService.LIMIT + 5, result.decidedTotal());
        assertEquals("j" + (ApprovalHistoryService.LIMIT + 4), result.items().get(0).id());
    }

    @Test
    @DisplayName("A failed source is reported and the others still answer")
    void failedSource() {
        requisition(RequisitionStatus.APPROVED, "rec-1", step("HR_MANAGER", "APPROVE", "hr-1", DAY));
        when(offers.findAll()).thenThrow(new RuntimeException("down"));

        ApprovalHistoryResult result = historyOf("rec-1");

        assertEquals(1, result.raisedTotal());
        assertTrue(result.unavailableSources().containsKey("offers"));
    }
}
