package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.SignOffStateResponse;
import com.arthmatic.shumelahire.entity.NotificationPriority;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.entity.PsychometricAssessment;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.SignOffAction;
import com.arthmatic.shumelahire.entity.SignOffHistoryEntry;
import com.arthmatic.shumelahire.entity.SignOffStage;
import com.arthmatic.shumelahire.entity.SignOffStatus;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The formal multi-party sign-off chain on a requisition's preferred candidate — register #122,
 * mirroring the real IDC appointment memo's RECOMMENDED BY / SUPPORTED BY / APPROVED BY block,
 * and the shape of this codebase's own requisition approval chain ({@code RequisitionService}'s
 * submit/approve/reject, {@code DelegationMatrixService}'s stage routing).
 *
 * <p>Deliberately separate from {@code CandidateComparisonService.markPreferred}: starting this
 * chain is its own explicit action, not an automatic consequence of marking a candidate preferred
 * — the two are different kinds of decision (a working opinion vs. a formal, accountable
 * governance sign-off), confirmed with Arthur before building this.
 */
@Service
@Transactional
public class PreferredCandidateSignOffService {

    private static final String ENTITY_TYPE = "REQUISITION";

    @Autowired
    private RequisitionDataRepository requisitionRepository;

    @Autowired
    private UserDataRepository userRepository;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private PsychometricAssessmentService psychometricAssessmentService;

    public Requisition startSignOff(String requisitionId, String actorUserId, String actorName) {
        Requisition requisition = findRequisition(requisitionId);
        if (requisition.getPreferredApplicationId() == null) {
            throw new IllegalStateException("Mark a preferred candidate before starting sign-off");
        }
        if (requisition.getSignOffStatus() == SignOffStatus.PENDING) {
            throw new IllegalStateException("Sign-off is already in progress");
        }

        SignOffStage firstStage = SignOffStage.first();
        requisition.setSignOffStatus(SignOffStatus.PENDING);
        requisition.setSignOffStage(firstStage);
        Requisition saved = requisitionRepository.save(requisition);

        notifyStage(saved, firstStage);
        auditLogService.saveLog(actorUserId, "REQUISITION_SIGNOFF_STARTED", ENTITY_TYPE, requisitionId,
                String.format("Sign-off started by %s, routed to %s", actorLabel(actorUserId, actorName), firstStage));
        return saved;
    }

    /**
     * Record a decision at whatever stage is currently pending. {@code action} must either be
     * {@code REJECT} (valid at any stage) or the forward action that belongs to the current stage
     * — {@code RECOMMEND} only at {@code RECOMMENDED_BY}, and so on. The actor must hold the
     * current stage's required role, or be an {@code ADMIN} (the same override authority ADMIN
     * already has over the requisition's own approval chain).
     */
    public Requisition decide(String requisitionId, SignOffAction action, String actorUserId, String actorName,
                               String comment) {
        Requisition requisition = findRequisition(requisitionId);
        SignOffStage stage = requisition.getSignOffStage();
        if (requisition.getSignOffStatus() != SignOffStatus.PENDING || stage == null) {
            throw new IllegalStateException(
                    "Sign-off is not awaiting a decision (status: " + requisition.getSignOffStatus() + ")");
        }
        if (action != SignOffAction.REJECT && action.stage() != stage) {
            throw new IllegalArgumentException(action + " is not valid at the " + stage + " stage");
        }
        assertMayDecide(stage, actorUserId);

        requisition.recordSignOff(new SignOffHistoryEntry(stage, action, actorUserId, actorName, comment));

        if (action == SignOffAction.REJECT) {
            requisition.setSignOffStatus(SignOffStatus.REJECTED);
            requisition.setSignOffStage(null);
            Requisition saved = requisitionRepository.save(requisition);
            auditLogService.saveLog(actorUserId, "REQUISITION_SIGNOFF_REJECTED", ENTITY_TYPE, requisitionId,
                    String.format("Sign-off rejected at %s stage by %s%s",
                            stage, actorLabel(actorUserId, actorName), commentSuffix(comment)));
            return saved;
        }

        SignOffStage next = stage.next();
        if (next == null) {
            requisition.setSignOffStatus(SignOffStatus.APPROVED);
            requisition.setSignOffStage(null);
            Requisition saved = requisitionRepository.save(requisition);
            auditLogService.saveLog(actorUserId, "REQUISITION_SIGNOFF_APPROVED", ENTITY_TYPE, requisitionId,
                    String.format("Sign-off fully approved by %s%s", actorLabel(actorUserId, actorName), commentSuffix(comment)));
            return saved;
        }

        requisition.setSignOffStage(next);
        Requisition saved = requisitionRepository.save(requisition);
        notifyStage(saved, next);
        auditLogService.saveLog(actorUserId, "REQUISITION_SIGNOFF_ADVANCED", ENTITY_TYPE, requisitionId,
                String.format("Sign-off advanced from %s to %s by %s%s",
                        stage, next, actorLabel(actorUserId, actorName), commentSuffix(comment)));
        return saved;
    }

    public SignOffStateResponse getSignOffState(String requisitionId) {
        Requisition requisition = findRequisition(requisitionId);

        SignOffStateResponse response = new SignOffStateResponse();
        response.setRequisitionId(requisitionId);
        response.setStatus(requisition.getSignOffStatus());
        response.setStage(requisition.getSignOffStage());
        response.setHistory(requisition.getSignOffHistory());

        if (requisition.getPreferredApplicationId() != null) {
            PsychometricAssessment evidence = psychometricAssessmentService
                    .latestCompletedScoredAssessment(requisition.getPreferredApplicationId())
                    .orElse(null);
            response.setPsychometricWarning(
                    Boolean.TRUE.equals(requisition.getEnforcePsychometricCompletion()) && evidence == null);
            if (evidence != null) {
                response.setPsychometricEvidence(
                        new SignOffStateResponse.PsychometricEvidence(evidence.getScore(), evidence.getRecommendation()));
            }
        }
        return response;
    }

    /** Only the role the current stage requires may decide it; ADMIN overrides, the same
     *  universal authority ADMIN already has over the requisition's own approval chain. */
    private void assertMayDecide(SignOffStage stage, String actorUserId) {
        if (actorUserId == null) {
            return;
        }
        User actor = userRepository.findById(actorUserId).orElse(null);
        if (actor == null) {
            throw new AccessDeniedException("Actor not found");
        }
        if (actor.getRole() == User.Role.ADMIN) {
            return;
        }
        if (actor.getRole() != stage.requiredRole()) {
            throw new AccessDeniedException(
                    "Only a " + stage.requiredRole().getDisplayName() + " may act at the " + stage + " stage");
        }
    }

    /** Role-broadcast, the same shape {@code RequisitionService.notifyPendingStage} already uses
     *  for its own role-based (non-named-assignee) case — no named-assignee concept exists here. */
    private void notifyStage(Requisition requisition, SignOffStage stage) {
        String url = "/requisitions/" + requisition.getId() + "/compare";
        for (User holder : userRepository.findByRole(stage.requiredRole())) {
            notificationService.sendInternalNotification(holder.getId(),
                    "Sign-off needed: " + requisition.getJobTitle(),
                    String.format("The preferred candidate for %s is awaiting your %s decision.",
                            requisition.getJobTitle(), stage.name()),
                    NotificationType.SIGNOFF_DECISION_NEEDED, NotificationPriority.HIGH, url, "Review sign-off");
        }
    }

    private Requisition findRequisition(String id) {
        return requisitionRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Requisition not found: " + id));
    }

    private static String actorLabel(String actorUserId, String actorName) {
        return actorName != null ? actorName : (actorUserId != null ? actorUserId : "Unknown");
    }

    private static String commentSuffix(String comment) {
        return comment != null && !comment.isBlank() ? " (" + comment + ")" : "";
    }
}
