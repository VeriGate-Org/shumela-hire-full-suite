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
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.SalaryRecommendationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * What a person has decided, and what became of what they raised.
 *
 * <p>Read from the records themselves, across the same four sources as
 * {@link PendingApprovalsService}. Leave keeps its own history on the leave screen.
 *
 * <p>An item the viewer raised appears once a decision is final. One that is pending again after a
 * rejection is back in "raised by you, waiting on others", so it is not repeated here. An item the
 * viewer both raised and finally decided is listed once, as their decision.
 *
 * <p>Requisitions carry a full decision log. The other three keep only the latest approval and the
 * latest rejection, so an earlier round of the same outcome is not shown for them.
 */
@Service
public class ApprovalHistoryService {

    private static final Logger logger = LoggerFactory.getLogger(ApprovalHistoryService.class);

    /** Entries returned per relation, so many decisions cannot crowd out what was raised. */
    static final int LIMIT = 50;

    private final RequisitionDataRepository requisitionRepository;
    private final JobPostingDataRepository jobPostingRepository;
    private final OfferDataRepository offerRepository;
    private final SalaryRecommendationService salaryRecommendationService;
    private final UserDataRepository userRepository;
    private final ActorResolver actorResolver;

    public ApprovalHistoryService(RequisitionDataRepository requisitionRepository,
                                  JobPostingDataRepository jobPostingRepository,
                                  OfferDataRepository offerRepository,
                                  SalaryRecommendationService salaryRecommendationService,
                                  UserDataRepository userRepository,
                                  ActorResolver actorResolver) {
        this.requisitionRepository = requisitionRepository;
        this.jobPostingRepository = jobPostingRepository;
        this.offerRepository = offerRepository;
        this.salaryRecommendationService = salaryRecommendationService;
        this.userRepository = userRepository;
        this.actorResolver = actorResolver;
    }

    public ApprovalHistoryResult historyFor(Authentication viewer) {
        String viewerId = actorResolver.userId(viewer).orElse(null);
        Map<String, String> unavailable = new LinkedHashMap<>();
        if (viewerId == null) {
            unavailable.put("viewer", "Your sign-in does not match a user record, so no history can be read.");
            return new ApprovalHistoryResult(List.of(), 0, 0, unavailable);
        }

        List<Entry> found = new ArrayList<>();
        collect("requisitions", unavailable, found, out -> requisitions(viewerId, out));
        collect("jobAdverts", unavailable, found, out -> jobAdverts(viewerId, out));
        collect("salaryRecommendations", unavailable, found,
                out -> salaryRecommendations(PendingApprovalsService.viewerIds(viewerId, viewer), out));
        collect("offers", unavailable, found, out -> offers(viewerId, out));

        found.sort(Comparator.comparing(Entry::decidedAt, Comparator.nullsLast(Comparator.reverseOrder())));

        PersonNames names = new PersonNames(userRepository);
        List<ApprovalHistoryEntry> items = new ArrayList<>();
        int decided = 0;
        int raised = 0;
        for (Entry entry : found) {
            int position = entry.relation == Relation.DECIDED ? ++decided : ++raised;
            if (position <= LIMIT) items.add(entry.named(names));
        }
        return new ApprovalHistoryResult(items, decided, raised, unavailable);
    }

    /** A source that fails is reported, and contributes nothing rather than half its rows. */
    private void collect(String source, Map<String, String> unavailable, List<Entry> into,
                         Consumer<List<Entry>> reader) {
        List<Entry> read = new ArrayList<>();
        try {
            reader.accept(read);
            into.addAll(read);
        } catch (Exception e) {
            logger.error("Approval history: source {} failed", source, e);
            unavailable.put(source, "could not be read.");
        }
    }

    // ── Sources ─────────────────────────────────────────────────────────────────────────────

    private void requisitions(String viewerId, List<Entry> out) {
        for (Requisition requisition : requisitionRepository.findAll()) {
            Subject subject = new Subject(requisition.getId(), PendingApproval.Kind.REQUISITION,
                    requisition.getJobTitle(), requisition.getDepartment(), requisition.getCreatedBy(),
                    requisition.getSalaryMax(),
                    requisition.getSalaryMax() == null ? "No band recorded" : "band ceiling");
            List<RequisitionApproval> log = requisition.getApprovalHistory() == null
                    ? List.of() : requisition.getApprovalHistory();

            // One row per submission. An administrator clearing both stages at once writes two log
            // entries for what was one decision.
            Entry mine = null;
            for (RequisitionApproval step : log) {
                if ("SUBMIT".equals(step.getAction())) {
                    if (mine != null) out.add(mine);
                    mine = null;
                    continue;
                }
                Outcome outcome = outcomeOf(step);
                if (outcome == null || !viewerId.equals(step.getActorUserId())) continue;
                boolean bothStages = mine != null && mine.stage != null && !mine.stage.equals(step.getRole());
                mine = new Entry(subject, Relation.DECIDED, outcome, step.getTimestamp(), viewerId,
                        bothStages ? null : step.getRole(), step.getComment());
            }
            if (mine != null) out.add(mine);

            if (!viewerId.equals(requisition.getCreatedBy())) continue;
            Outcome result = requisition.getStatus() == RequisitionStatus.APPROVED ? Outcome.APPROVED
                    : requisition.getStatus() == RequisitionStatus.REJECTED ? Outcome.REJECTED : null;
            if (result == null) continue;
            RequisitionApproval last = null;
            for (RequisitionApproval step : log) {
                if (outcomeOf(step) == result) last = step;
            }
            LocalDateTime at = last != null ? last.getTimestamp()
                    : result == Outcome.APPROVED ? requisition.getApprovedAt() : requisition.getUpdatedAt();
            raised(out, subject, result, at, last == null ? null : last.getActorUserId(),
                    last == null ? null : last.getComment(), Set.of(viewerId));
        }
    }

    private static Outcome outcomeOf(RequisitionApproval step) {
        if ("APPROVE".equals(step.getAction())) return Outcome.APPROVED;
        if ("REJECT".equals(step.getAction())) return Outcome.REJECTED;
        return null;
    }

    private void jobAdverts(String viewerId, List<Entry> out) {
        Set<String> viewer = Set.of(viewerId);
        for (JobPosting posting : jobPostingRepository.findAll()) {
            Subject subject = new Subject(posting.getId(), PendingApproval.Kind.JOB_ADVERT,
                    posting.getTitle(), posting.getDepartment(), posting.getCreatedBy(),
                    null, "Publication — no financial commitment");
            decided(out, subject, Outcome.APPROVED, posting.getApprovedAt(), posting.getApprovedBy(), null, viewer);
            decided(out, subject, Outcome.REJECTED, posting.getRejectedAt(), posting.getRejectedBy(),
                    posting.getRejectionReason(), viewer);

            if (!posting.isRaisedBy(viewerId) || posting.getStatus() == JobPostingStatus.PENDING_APPROVAL) continue;
            if (posting.getStatus() == JobPostingStatus.REJECTED) {
                // Postings rejected before the rejecter was recorded have only their last update.
                raised(out, subject, Outcome.REJECTED,
                        posting.getRejectedAt() != null ? posting.getRejectedAt() : posting.getUpdatedAt(),
                        posting.getRejectedBy(), posting.getRejectionReason(), viewer);
            } else if (posting.getApprovedAt() != null) {
                raised(out, subject, Outcome.APPROVED, posting.getApprovedAt(), posting.getApprovedBy(), null, viewer);
            }
        }
    }

    private void salaryRecommendations(Set<String> viewer, List<Entry> out) {
        for (SalaryRecommendation rec : salaryRecommendationService.getAll()) {
            boolean recommended = rec.getRecommendedSalary() != null;
            Subject subject = new Subject(rec.getId(), PendingApproval.Kind.SALARY_RECOMMENDATION,
                    rec.getPositionTitle(), rec.getRecommendationNumber(), rec.getRequestedBy(),
                    recommended ? rec.getRecommendedSalary() : rec.getProposedTargetSalary(),
                    recommended ? "recommended salary" : "proposed salary");
            // No rejection date is stored. A rejection is final, so the last update is when it happened.
            decided(out, subject, Outcome.APPROVED, rec.getApprovedAt(), rec.getApprovedBy(), null, viewer);
            decided(out, subject, Outcome.REJECTED, rec.getUpdatedAt(), rec.getRejectedBy(),
                    rec.getRejectionReason(), viewer);
            decided(out, subject, Outcome.RETURNED, rec.getReturnedAt(), rec.getReturnedBy(),
                    rec.getReturnReason(), viewer);

            if (rec.getRequestedBy() == null || !viewer.contains(rec.getRequestedBy())) continue;
            SalaryRecommendationStatus status = rec.getStatus();
            if (status == SalaryRecommendationStatus.REJECTED) {
                raised(out, subject, Outcome.REJECTED, rec.getUpdatedAt(), rec.getRejectedBy(),
                        rec.getRejectionReason(), viewer);
            } else if (status == SalaryRecommendationStatus.RETURNED) {
                raised(out, subject, Outcome.RETURNED, rec.getReturnedAt(), rec.getReturnedBy(),
                        rec.getReturnReason(), viewer);
            } else if (rec.getApprovedAt() != null) {
                raised(out, subject, Outcome.APPROVED, rec.getApprovedAt(), rec.getApprovedBy(), null, viewer);
            }
        }
    }

    private void offers(String viewerId, List<Entry> out) {
        Set<String> viewer = Set.of(viewerId);
        for (Offer offer : offerRepository.findAll()) {
            Subject subject = new Subject(offer.getId(), PendingApproval.Kind.OFFER, offer.getJobTitle(),
                    PendingApprovalsService.candidateNameOrReference(offer), offer.getCreatedBy(),
                    offer.getTotalCompensation(), "total compensation");
            // rejectionReason is reused when a candidate declines or the offer is withdrawn, so it
            // only explains the approver's rejection while the offer is still back in draft.
            String reason = offer.getStatus() == OfferStatus.DRAFT ? offer.getRejectionReason() : null;
            decided(out, subject, Outcome.APPROVED, offer.getApprovedAt(), offer.getApprovedBy(), null, viewer);
            decided(out, subject, Outcome.REJECTED, offer.getRejectedAt(), offer.getRejectedBy(), reason, viewer);

            if (!viewerId.equals(offer.getCreatedBy()) || offer.getStatus() == OfferStatus.PENDING_APPROVAL) continue;
            LocalDateTime approved = offer.getApprovedAt();
            LocalDateTime rejected = offer.getRejectedAt();
            if (rejected != null && (approved == null || rejected.isAfter(approved))) {
                raised(out, subject, Outcome.REJECTED, rejected, offer.getRejectedBy(), reason, viewer);
            } else if (approved != null) {
                raised(out, subject, Outcome.APPROVED, approved, offer.getApprovedBy(), null, viewer);
            }
        }
    }

    // ── Rows ────────────────────────────────────────────────────────────────────────────────

    private static void decided(List<Entry> out, Subject subject, Outcome outcome, LocalDateTime at,
                                String decider, String reason, Set<String> viewer) {
        if (decider == null || !viewer.contains(decider)) return;
        out.add(new Entry(subject, Relation.DECIDED, outcome, at, decider, null, reason));
    }

    private static void raised(List<Entry> out, Subject subject, Outcome outcome, LocalDateTime at,
                               String decider, String reason, Set<String> viewer) {
        if (decider != null && viewer.contains(decider)) return; // already listed as their decision
        out.add(new Entry(subject, Relation.RAISED, outcome, at, decider, null, reason));
    }

    private record Subject(String id, PendingApproval.Kind kind, String title, String subtitle,
                           String raiser, BigDecimal stakeAmount, String stakeLabel) {
    }

    /** An entry still holding user ids; only the rows actually returned are named. */
    private record Entry(Subject subject, Relation relation, Outcome outcome, LocalDateTime decidedAt,
                         String decider, String stage, String reason) {

        ApprovalHistoryEntry named(PersonNames names) {
            boolean raised = relation == Relation.RAISED;
            return new ApprovalHistoryEntry(subject.id, subject.kind, subject.title, subject.subtitle,
                    relation, outcome, decidedAt,
                    raised ? names.of(decider) : null,
                    raised ? null : names.of(subject.raiser),
                    stage, subject.stakeAmount, subject.stakeLabel,
                    outcome == Outcome.APPROVED ? null : reason);
        }
    }
}
