package com.arthmatic.shumelahire.service.approval;

import com.arthmatic.shumelahire.entity.NotificationPriority;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.RequisitionApproval;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.AuditLogService;
import com.arthmatic.shumelahire.service.NotificationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Escalates a requisition that has sat too long waiting on executive approval, into the HC team.
 *
 * <p>The 28 Oct 2026 kickoff brief asked for escalation "past a non-responding executive", and
 * demoed a live requisition stuck 128 days with nothing reacting to it. Of the four approval kinds
 * {@code PendingApprovalsService} aggregates, only {@code Requisition} has an explicit executive
 * stage ({@link RequisitionStatus#PENDING_EXECUTIVE_APPROVAL}); the others have no "executive"
 * concept and no concrete stored approver, so this is scoped to requisitions only — a half-working
 * version covering kinds that cannot support it would be exactly the stub this replaces.
 *
 * <p>"Escalated already" is answered by {@link Requisition#getApprovalHistory()} itself rather
 * than a new field: if the most recent entry is already an {@code ESCALATE} action, this run
 * skips it. "HC team" has no dedicated concept anywhere in this codebase either — {@code
 * HR_MANAGER} is the closest and only candidate role.
 *
 * <p>The day threshold is a default, not IDC's actual rule — that is still an open item on the
 * delivery register. Escalating is notification-only: nothing here reassigns the approver or
 * moves the requisition out of {@code PENDING_EXECUTIVE_APPROVAL}, because nothing in this
 * codebase stores a concrete "who approves this" identity for a requisition to reassign.
 */
@Service
public class RequisitionEscalationService {

    private static final Logger logger = LoggerFactory.getLogger(RequisitionEscalationService.class);

    private static final String ESCALATE_ROLE = "HC_TEAM";
    private static final String ESCALATE_ACTION = "ESCALATE";

    @Autowired
    private RequisitionDataRepository requisitionRepository;

    @Autowired
    private UserDataRepository userRepository;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private NotificationService notificationService;

    @Value("${shumelahire.requisition.executive-escalation-days:3}")
    private int escalationThresholdDays;

    /**
     * Also sweeps {@link RequisitionStatus#PENDING_HR_AND_EXECUTIVE_APPROVAL} (register #49) — a
     * requisition sitting there has an open executive decision exactly as much as one in
     * {@code PENDING_EXECUTIVE_APPROVAL} does, whether or not HR has already decided their side,
     * and leaving it out would mean the parallel path never escalates at all.
     */
    public void escalateStalePendingExecutiveApprovals() {
        List<Requisition> pending = new ArrayList<>(requisitionRepository
                .findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL));
        pending.addAll(requisitionRepository
                .findByStatusOrderByCreatedAtDesc(RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL));

        LocalDateTime cutoff = LocalDateTime.now().minusDays(escalationThresholdDays);
        int escalated = 0;

        for (Requisition requisition : pending) {
            if (requisition.getUpdatedAt() == null || requisition.getUpdatedAt().isAfter(cutoff)) {
                continue;
            }
            if (alreadyEscalated(requisition)) {
                continue;
            }

            escalate(requisition);
            escalated++;
        }

        logger.info("Requisition escalation sweep: {} of {} pending-executive-approval requisitions escalated",
                escalated, pending.size());
    }

    private boolean alreadyEscalated(Requisition requisition) {
        List<RequisitionApproval> history = requisition.getApprovalHistory();
        if (history == null || history.isEmpty()) {
            return false;
        }
        RequisitionApproval last = history.get(history.size() - 1);
        return ESCALATE_ACTION.equals(last.getAction());
    }

    private void escalate(Requisition requisition) {
        requisition.recordApproval(new RequisitionApproval(
                ESCALATE_ROLE, ESCALATE_ACTION, "SYSTEM", "System",
                "Waiting on executive approval for more than " + escalationThresholdDays + " days"));
        requisitionRepository.save(requisition);

        String details = String.format(
                "Requisition %s (%s) escalated to the HC team after waiting on executive approval for more than %d days",
                requisition.getJobTitle(), requisition.getDepartment(), escalationThresholdDays);
        auditLogService.saveLog("SYSTEM", "REQUISITION_ESCALATED", "REQUISITION", requisition.getId(), details);
        logger.info("Requisition {} escalated: {}", requisition.getId(), details);

        for (User hrManager : userRepository.findByRole(User.Role.HR_MANAGER)) {
            notificationService.sendInternalNotification(
                    hrManager.getId(),
                    "Requisition escalated",
                    details,
                    NotificationType.REQUISITION_ESCALATED,
                    NotificationPriority.HIGH);
        }
    }
}
