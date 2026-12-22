package com.arthmatic.shumelahire.approval;

import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.JobPostingStatus;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferStatus;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.SalaryRecommendation;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.service.SalaryRecommendationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.arthmatic.shumelahire.security.ApprovalAuthority;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

/**
 * Everything awaiting approval, across the five mechanisms that each have their own screen.
 *
 * <p>Requisitions, job adverts, offers, salary recommendations and leave are five separate
 * approval implementations. An approver has five queues and no single view of what they owe, which
 * is how a requisition sits nineteen days while its approver is busy elsewhere in the product.
 *
 * <p><b>Two of the five can say whether an item is yours.</b> Offers filter by approval level;
 * leave filters by manager. Requisitions, job adverts and salary recommendations can only report
 * that something is pending <em>somebody</em>, so their items are marked
 * {@link PendingApproval.Assignment#UNCONFIRMED} and the caller must present them as such rather
 * than implying ownership. That is a limitation of the sources, not of this aggregate, and it
 * disappears once routing moves to {@link ApprovalPolicyEngine}, which knows the chain.
 *
 * <p><b>A source that fails is reported, never omitted.</b> Each is read independently and a
 * failure is recorded in {@link PendingApprovalsResult#getUnavailableSources()}. Dropping a failed
 * source would render an outage as "nothing pending", which is the same defect as a dashboard
 * showing zeros when its backend is unreachable.
 *
 * <p>Read-only. Approving still happens on each record's own endpoint, so the audit trail is
 * identical whichever screen was used.
 */
@Service
public class PendingApprovalsService {

    private static final Logger logger = LoggerFactory.getLogger(PendingApprovalsService.class);

    /** Requisition statuses that mean somebody owes a decision. */
    private static final List<RequisitionStatus> REQUISITION_PENDING = List.of(
            RequisitionStatus.PENDING_HR_APPROVAL,
            RequisitionStatus.PENDING_EXECUTIVE_APPROVAL,
            RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL);

    private final RequisitionDataRepository requisitionRepository;
    private final JobPostingDataRepository jobPostingRepository;
    private final OfferDataRepository offerRepository;
    private final SalaryRecommendationService salaryRecommendationService;
    private final ApprovalAuthority approvalAuthority;
    private final com.arthmatic.shumelahire.security.ActorResolver actorResolver;

    public PendingApprovalsService(RequisitionDataRepository requisitionRepository,
                                   JobPostingDataRepository jobPostingRepository,
                                   OfferDataRepository offerRepository,
                                   SalaryRecommendationService salaryRecommendationService,
                                   ApprovalAuthority approvalAuthority,
                                   com.arthmatic.shumelahire.security.ActorResolver actorResolver) {
        this.requisitionRepository = requisitionRepository;
        this.jobPostingRepository = jobPostingRepository;
        this.offerRepository = offerRepository;
        this.salaryRecommendationService = salaryRecommendationService;
        this.approvalAuthority = approvalAuthority;
        this.actorResolver = actorResolver;
    }

    /**
     * @param viewer the signed-in caller, whose approval level decides which offers are theirs. A
     *               caller with no recorded level gets no offers, and the reason is reported in
     *               {@code unavailableSources} rather than the source being silently absent.
     */
    public PendingApprovalsResult pendingFor(Authentication viewer) {
        // Read from the user record, never from the request. Offers are filtered by this number,
        // so a caller who supplies it decides for themselves how much they may see.
        int userApprovalLevel = approvalAuthority.levelFor(viewer);
        PendingApprovalsResult result = new PendingApprovalsResult();
        boolean approver = isApprover(viewer, userApprovalLevel);
        result.setApprover(approver);
        List<PendingApproval> items = new ArrayList<>();

        // Each source is read only for a viewer who can decide its items, matching the
        // @PreAuthorize on that source's approve endpoint. Anyone else would see a queue of things
        // they can neither approve nor reject. A Recruiter, for one, saw every pending requisition.
        if (decidesRequisitions(viewer)) {
            collect(result, "requisitions", items, () -> requisitions(viewer));
        }
        if (anyRole(viewer, "ROLE_ADMIN", "ROLE_HR_MANAGER")) {
            // A posting needs a second person, so the viewer's own are not theirs to decide.
            // They are listed under "raised by you" instead.
            String viewerId = actorResolver == null ? null : actorResolver.userId(viewer).orElse(null);
            collect(result, "jobAdverts", items, () -> jobAdverts(posting -> !posting.isRaisedBy(viewerId)));
        }
        if (anyRole(viewer, "ROLE_ADMIN", "ROLE_HR_MANAGER", "ROLE_EXECUTIVE")) {
            collect(result, "salaryRecommendations", items, this::salaryRecommendations);
        }

        if (!approver) {
            // Not a missing source: offers were never this viewer's to decide.
            logger.debug("Pending approvals: viewer decides nothing, offers not read");
        } else if (userApprovalLevel > 0) {
            collect(result, "offers", items, () -> offers(userApprovalLevel));
        } else {
            result.getUnavailableSources().put("offers",
                    "No approval level is recorded against your user, so offers cannot be matched "
                            + "to you. An administrator sets this.");
        }

        // Leave is deliberately not read here. Its query takes a manager id rather than the
        // caller's identity, and wiring the two together is a change to leave's own contract —
        // see PendingApprovalsController for why it is a separate, explicit step.

        nameRaisers(items);

        // Oldest first: on a queue the only ordering that matters is who has waited longest.
        items.sort(Comparator.comparing(PendingApproval::getWaitingSince,
                Comparator.nullsLast(Comparator.naturalOrder())));

        result.setItems(items);
        result.setRaisedByYou(raisedBy(viewer, items, result));
        return result;
    }

    private void collect(PendingApprovalsResult result, String source,
                         List<PendingApproval> into, Supplier<List<PendingApproval>> reader) {
        try {
            into.addAll(reader.get());
        } catch (Exception e) {
            logger.error("Pending approvals: source {} failed", source, e);
            result.getUnavailableSources().put(source,
                    e.getClass().getSimpleName() + ": " + e.getMessage());
        }
    }

    // ── Raised by the viewer, waiting on someone else ───────────────────────────────────────

    /**
     * What the viewer raised that is still pending, whoever must decide it. A Recruiter raises
     * requisitions and decides none, so without this the page told them nothing about their own
     * work. Items already in the viewer's own queue are left out: those are waiting on them.
     *
     * <p>A failure here is reported in unavailableSources like any other source, and never
     * takes the queue down with it.
     */
    private List<PendingApproval> raisedBy(Authentication viewer, List<PendingApproval> queue,
                                           PendingApprovalsResult result) {
        String viewerId = actorResolver == null ? null : actorResolver.userId(viewer).orElse(null);
        if (viewerId == null) return new ArrayList<>();

        java.util.Set<String> inQueue = new java.util.HashSet<>();
        for (PendingApproval item : queue) inQueue.add(item.getKind() + "#" + item.getId());

        List<PendingApproval> out = new ArrayList<>();
        collect(result, "raisedByYou.requisitions", out, () -> requisitionsRaisedBy(viewerId));
        collect(result, "raisedByYou.jobAdverts", out, () -> jobAdvertsRaisedBy(viewerId));
        collect(result, "raisedByYou.salaryRecommendations", out,
                () -> salaryRecommendationsRaisedBy(viewerIds(viewerId, viewer)));
        collect(result, "raisedByYou.offers", out, () -> offersRaisedBy(viewerId));

        out.removeIf(item -> inQueue.contains(item.getKind() + "#" + item.getId()));
        // The viewer raised all of these; saying so on every row adds nothing.
        out.forEach(item -> item.setRaisedBy(null));
        out.sort(Comparator.comparing(PendingApproval::getWaitingSince,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return out;
    }

    private List<PendingApproval> requisitionsRaisedBy(String viewerId) {
        List<PendingApproval> out = new ArrayList<>();
        for (Requisition requisition : requisitionRepository.findByCreatedBy(viewerId)) {
            RequisitionStatus status = requisition.getStatus();
            if (status == null || !REQUISITION_PENDING.contains(status)) continue;
            PendingApproval item = requisitionPendingApproval(requisition, status.name());
            item.setWaitingOn(requisitionWaitingOn(requisition, status));
            out.add(item);
        }
        return out;
    }

    private String requisitionWaitingOn(Requisition requisition, RequisitionStatus status) {
        String hrApprover = requisition.getHrApproverId() == null ? null : displayName(requisition.getHrApproverId());
        String hr = hrApprover == null ? "HR approval" : "HR approval · " + hrApprover;
        return switch (status) {
            case PENDING_HR_APPROVAL -> hr;
            case PENDING_EXECUTIVE_APPROVAL -> "Executive approval";
            case PENDING_HR_AND_EXECUTIVE_APPROVAL -> hr + ", and executive approval";
            default -> null;
        };
    }

    private List<PendingApproval> jobAdvertsRaisedBy(String viewerId) {
        List<PendingApproval> out = new ArrayList<>();
        for (PendingApproval item : jobAdverts(posting -> posting.isRaisedBy(viewerId))) {
            item.setWaitingOn("HR approval");
            out.add(item);
        }
        return out;
    }

    /**
     * Every id the viewer may be recorded under. Salary recommendations store the sign-in name
     * ({@code Authentication.getName()}); every other source stores the user id.
     */
    static java.util.Set<String> viewerIds(String viewerId, Authentication viewer) {
        java.util.Set<String> ids = new java.util.HashSet<>();
        ids.add(viewerId);
        if (viewer.getName() != null && !viewer.getName().isBlank()) ids.add(viewer.getName());
        return ids;
    }

    private List<PendingApproval> offersRaisedBy(String viewerId) {
        List<PendingApproval> out = new ArrayList<>();
        for (Offer offer : offerRepository.findByStatus(OfferStatus.PENDING_APPROVAL)) {
            if (!viewerId.equals(offer.getCreatedBy())) continue;
            PendingApproval item = offerPendingApproval(offer);
            item.setAssignment(PendingApproval.Assignment.UNCONFIRMED);
            item.setWaitingOn("offer approval");
            out.add(item);
        }
        return out;
    }

    private List<PendingApproval> salaryRecommendationsRaisedBy(java.util.Set<String> viewerIds) {
        List<PendingApproval> out = new ArrayList<>();
        for (PendingApproval item : salaryRecommendations()) {
            if (item.getRaisedBy() != null && viewerIds.contains(item.getRaisedBy())) {
                item.setWaitingOn("HR or executive approval");
                out.add(item);
            }
        }
        return out;
    }

    /**
     * Whether anything can land in this viewer's queue. Recruiters raise and never decide, whatever
     * level their record carries: no approve endpoint admits them. A Hiring Manager decides only
     * offers, and only once an administrator has given them an approval level.
     */
    private static boolean isApprover(Authentication viewer, int approvalLevel) {
        return anyRole(viewer, "ROLE_ADMIN", "ROLE_HR_MANAGER", "ROLE_EXECUTIVE")
                || (approvalLevel > 0 && hasRole(viewer, "ROLE_HIRING_MANAGER"));
    }

    /** HR Managers decide the HR stage, Executives the executive stage, Admins either. */
    private static boolean decidesRequisitions(Authentication viewer) {
        return anyRole(viewer, "ROLE_ADMIN", "ROLE_HR_MANAGER", "ROLE_EXECUTIVE");
    }

    private static boolean anyRole(Authentication viewer, String... authorities) {
        for (String authority : authorities) {
            if (hasRole(viewer, authority)) return true;
        }
        return false;
    }

    private List<PendingApproval> requisitions(Authentication viewer) {
        // An HR Manager's queue holds the HR-stage requisitions assigned to them, plus any with no
        // assignee. Requisitions assigned to another HR Manager are theirs to decide, so they are
        // left out here; the viewer can still find them in the Requisitions list.
        boolean viewerIsHrManager = hasRole(viewer, "ROLE_HR_MANAGER")
                && !hasRole(viewer, "ROLE_ADMIN");
        String viewerId = viewerIsHrManager && actorResolver != null
                ? actorResolver.userId(viewer).orElse(null) : null;

        boolean decidesHrStage = anyRole(viewer, "ROLE_ADMIN", "ROLE_HR_MANAGER");
        boolean decidesExecutiveStage = anyRole(viewer, "ROLE_ADMIN", "ROLE_EXECUTIVE");

        List<PendingApproval> out = new ArrayList<>();
        for (RequisitionStatus status : REQUISITION_PENDING) {
            for (Requisition requisition : requisitionRepository.findByStatusOrderByCreatedAtDesc(status)) {
                if (status == RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL) {
                    // Both stages are open at once (register #49) — one requisition owes two
                    // people a decision, not one, so it must contribute two items here or an
                    // executive's queue would silently never show it.
                    if (decidesHrStage) addHrStage(out, requisition, "HR_MANAGER", viewerIsHrManager, viewerId);
                    if (decidesExecutiveStage) out.add(requisitionPendingApproval(requisition, "EXECUTIVE"));
                } else if (status == RequisitionStatus.PENDING_HR_APPROVAL) {
                    if (decidesHrStage) addHrStage(out, requisition, status.name(), viewerIsHrManager, viewerId);
                } else if (decidesExecutiveStage) {
                    out.add(requisitionPendingApproval(requisition, status.name()));
                }
            }
        }
        return out;
    }

    private void addHrStage(List<PendingApproval> out, Requisition requisition, String stage,
                            boolean viewerIsHrManager, String viewerId) {
        String assignee = requisition.getHrApproverId();
        PendingApproval item = requisitionPendingApproval(requisition, stage);
        if (assignee == null) {
            out.add(item);
            return;
        }
        if (viewerIsHrManager) {
            if (assignee.equals(viewerId)) {
                item.setAssignment(PendingApproval.Assignment.YOURS);
                out.add(item);
            }
            return;
        }
        out.add(item);
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.arthmatic.shumelahire.repository.UserDataRepository userRepository;

    /** For tests and for wiring without field injection. */
    void setUserRepository(com.arthmatic.shumelahire.repository.UserDataRepository userRepository) {
        this.userRepository = userRepository;
    }

    /**
     * Raisers are stored as user ids. A queue row reading "raised by 0deea9ba-5eeb-…" tells the
     * approver nothing, so each id is looked up once and replaced with the person's name (or
     * email). An id that matches no user is dropped rather than printed.
     */
    private void nameRaisers(List<PendingApproval> items) {
        java.util.Map<String, String> names = new java.util.HashMap<>();
        for (PendingApproval item : items) {
            String raiser = item.getRaisedBy();
            if (raiser == null || raiser.isBlank()) continue;
            item.setRaisedBy(names.computeIfAbsent(raiser, this::displayName));
        }
    }

    private String displayName(String raiser) {
        return new PersonNames(userRepository).of(raiser);
    }

    private static boolean hasRole(Authentication viewer, String authority) {
        return viewer != null && viewer.getAuthorities() != null && viewer.getAuthorities().stream()
                .anyMatch(a -> authority.equals(a.getAuthority()));
    }

    private PendingApproval requisitionPendingApproval(Requisition requisition, String stage) {
        PendingApproval item = new PendingApproval();
        item.setId(requisition.getId());
        item.setKind(PendingApproval.Kind.REQUISITION);
        item.setTitle(requisition.getJobTitle());
        item.setSubtitle(requisition.getDepartment());
        item.setRaisedBy(requisition.getCreatedBy());
        item.setWaitingSince(requisition.getUpdatedAt());
        item.setStage(stage);
        item.setStakeAmount(requisition.getSalaryMax());
        item.setStakeLabel(requisition.getSalaryMax() == null
                ? "No band recorded" : "band ceiling");
        // Requisition routing is by role, and this aggregate does not know the caller's
        // role well enough to claim the item is theirs.
        item.setAssignment(PendingApproval.Assignment.UNCONFIRMED);
        return item;
    }

    private List<PendingApproval> jobAdverts(java.util.function.Predicate<JobPosting> include) {
        List<PendingApproval> out = new ArrayList<>();
        for (JobPosting posting :
                jobPostingRepository.findByStatusOrderByCreatedAtDesc(JobPostingStatus.PENDING_APPROVAL)) {
            if (!include.test(posting)) continue;
            PendingApproval item = new PendingApproval();
            item.setId(String.valueOf(posting.getId()));
            item.setKind(PendingApproval.Kind.JOB_ADVERT);
            item.setTitle(posting.getTitle());
            item.setSubtitle(posting.getDepartment());
            item.setRaisedBy(posting.getCreatedBy());
            item.setWaitingSince(posting.getSubmittedForApprovalAt());
            item.setStage(JobPostingStatus.PENDING_APPROVAL.name());
            // Publishing an advert commits no money. Saying so is more useful than an empty cell.
            item.setStakeAmount(null);
            item.setStakeLabel("Publication — no financial commitment");
            item.setAssignment(PendingApproval.Assignment.UNCONFIRMED);
            out.add(item);
        }
        return out;
    }

    private List<PendingApproval> offers(int userApprovalLevel) {
        List<PendingApproval> out = new ArrayList<>();
        for (Offer offer : offerRepository.findOffersRequiringApproval(userApprovalLevel)) {
            PendingApproval item = offerPendingApproval(offer);
            // The source filtered by this user's approval level, so this one really is theirs.
            item.setAssignment(PendingApproval.Assignment.YOURS);
            out.add(item);
        }
        return out;
    }

    private PendingApproval offerPendingApproval(Offer offer) {
        PendingApproval item = new PendingApproval();
        item.setId(offer.getId());
        item.setKind(PendingApproval.Kind.OFFER);
        item.setTitle(offer.getJobTitle());
        // The candidate's name lives on the linked application, not on the offer. Read it if
        // the association is loaded and fall back to the offer number rather than fetching —
        // this aggregate must not turn one query per source into one query per row.
        item.setSubtitle(candidateNameOrReference(offer));
        item.setWaitingSince(offer.getCreatedAt());
        item.setStage("PENDING_APPROVAL");
        item.setStakeAmount(offer.getTotalCompensation());
        item.setStakeLabel("total compensation");
        return item;
    }

    /**
     * The candidate an offer is for, if the application is already loaded, otherwise the offer
     * number. Never triggers a fetch: an approval queue that costs one extra read per row is the
     * defect this endpoint exists to avoid.
     */
    static String candidateNameOrReference(Offer offer) {
        try {
            if (offer.getApplication() != null && offer.getApplication().getCandidateName() != null) {
                return offer.getApplication().getCandidateName();
            }
        } catch (Exception e) {
            // A lazy association that cannot be resolved here is not worth failing the row for.
            logger.debug("Offer {} candidate name unavailable: {}", offer.getId(), e.getMessage());
        }
        return offer.getOfferNumber();
    }

    private List<PendingApproval> salaryRecommendations() {
        List<PendingApproval> out = new ArrayList<>();
        for (SalaryRecommendation rec : salaryRecommendationService.getPendingApproval()) {
            PendingApproval item = new PendingApproval();
            item.setId(rec.getId());
            item.setKind(PendingApproval.Kind.SALARY_RECOMMENDATION);
            item.setTitle(rec.getPositionTitle());
            item.setSubtitle(rec.getRecommendationNumber());
            item.setRaisedBy(rec.getRequestedBy());
            item.setWaitingSince(rec.getUpdatedAt());
            item.setStage("PENDING_APPROVAL");
            // The recommended amount is what is being authorised; fall back to the proposal
            // where no recommendation has been made yet.
            item.setStakeAmount(rec.getRecommendedSalary() != null
                    ? rec.getRecommendedSalary() : rec.getProposedTargetSalary());
            item.setStakeLabel(rec.getRecommendedSalary() != null
                    ? "recommended salary" : "proposed salary");
            item.setAssignment(PendingApproval.Assignment.UNCONFIRMED);
            out.add(item);
        }
        return out;
    }
}
