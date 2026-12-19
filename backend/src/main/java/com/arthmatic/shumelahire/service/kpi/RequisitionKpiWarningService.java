package com.arthmatic.shumelahire.service.kpi;

import com.arthmatic.shumelahire.entity.NotificationPriority;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.User;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.service.AuditLogService;
import com.arthmatic.shumelahire.service.NotificationService;
import com.arthmatic.shumelahire.service.common.WorkingDayCalculator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.List;

/**
 * Warns once a requisition has been open — approved but not yet filled — for long enough to be
 * approaching its time-to-hire target. Register item #40; the day-30 half of the register's ask,
 * the scheduled-sweep-with-idempotency-marker shape copied directly from
 * {@link com.arthmatic.shumelahire.service.approval.RequisitionEscalationService}.
 *
 * <p>The warning day is a fixed default (30), not derived from each requisition's own target —
 * the register specified "a day-30 early-warning flag" as a single number, not "X% of target".</p>
 */
@Service
public class RequisitionKpiWarningService {

    private static final Logger logger = LoggerFactory.getLogger(RequisitionKpiWarningService.class);

    @Autowired
    private RequisitionDataRepository requisitionRepository;

    @Autowired
    private UserDataRepository userRepository;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private NotificationService notificationService;

    @Autowired
    private WorkingDayCalculator workingDayCalculator;

    @Value("${shumelahire.requisition.time-to-hire.warning-day:30}")
    private int warningDay;

    public void issueWarnings() {
        List<Requisition> approved = requisitionRepository
                .findByStatusOrderByCreatedAtDesc(RequisitionStatus.APPROVED);

        int warned = 0;
        int eligible = 0;
        for (Requisition requisition : approved) {
            if (!isEligible(requisition)) {
                continue;
            }
            eligible++;

            int elapsed = workingDayCalculator.workingDaysBetween(
                    requisition.getApprovedAt().toLocalDate(), LocalDate.now());
            if (elapsed < warningDay) {
                continue;
            }

            warn(requisition, elapsed);
            warned++;
        }

        logger.info("Requisition KPI warning sweep: {} of {} eligible requisitions warned", warned, eligible);
    }

    private boolean isEligible(Requisition requisition) {
        return requisition.getApprovedAt() != null
                && requisition.getFilledAt() == null
                && requisition.getKpiWarningIssuedAt() == null
                && requisition.getTimeToHireTargetWorkingDays() != null;
    }

    private void warn(Requisition requisition, int elapsedWorkingDays) {
        requisition.setKpiWarningIssuedAt(java.time.LocalDateTime.now());
        requisitionRepository.save(requisition);

        String details = String.format(
                "Requisition %s (%s) has been open %d working days against a %d-working-day target",
                requisition.getJobTitle(), requisition.getDepartment(), elapsedWorkingDays,
                requisition.getTimeToHireTargetWorkingDays());
        auditLogService.saveLog("SYSTEM", "REQUISITION_KPI_WARNING", "REQUISITION", requisition.getId(), details);
        logger.info("Requisition {} KPI warning issued: {}", requisition.getId(), details);

        // Same recipient pattern as RequisitionEscalationService.escalate(): every HR_MANAGER,
        // plus the hiring manager if one is named — there is no single "who owns this
        // requisition" identity to notify more precisely than that.
        for (User hrManager : userRepository.findByRole(User.Role.HR_MANAGER)) {
            notificationService.sendInternalNotification(
                    hrManager.getId(), "Time-to-hire target approaching", details,
                    NotificationType.REQUISITION_KPI_WARNING, NotificationPriority.HIGH);
        }
        if (requisition.getHiringManagerId() != null) {
            notificationService.sendInternalNotification(
                    requisition.getHiringManagerId(), "Time-to-hire target approaching", details,
                    NotificationType.REQUISITION_KPI_WARNING, NotificationPriority.HIGH);
        }
        // Register #48: the one notification path that is genuinely assignee-scoped rather than
        // a role broadcast, so it is the one that actually needs to know about assigned recruiters.
        if (requisition.getAssignedRecruiterIds() != null) {
            for (String recruiterId : requisition.getAssignedRecruiterIds()) {
                notificationService.sendInternalNotification(
                        recruiterId, "Time-to-hire target approaching", details,
                        NotificationType.REQUISITION_KPI_WARNING, NotificationPriority.HIGH);
            }
        }
    }
}
