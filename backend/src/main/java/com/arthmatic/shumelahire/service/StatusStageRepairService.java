package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.StatusStageAlignment;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Corrects applications left with a status and a stage that disagree, from when a board move changed
 * only the stage and a bulk rejection only the status.
 *
 * <p>Changes only what has one safe answer: a candidacy that ended on either side has ended, and a
 * stage further along than the status was moved there on the board. A status ahead of its stage is
 * reported and left, because advancing the stage would skip the checks a move has to pass. Nobody is
 * notified, and a second run finds nothing more to change.
 */
@Service
public class StatusStageRepairService {

    private final ApplicationDataRepository applications;
    private final AuditLogService auditLogService;

    public StatusStageRepairService(ApplicationDataRepository applications, AuditLogService auditLogService) {
        this.applications = applications;
        this.auditLogService = auditLogService;
    }

    /** One application, before and after. The two are the same for one that needs a person to decide. */
    public record Change(String applicationId, ApplicationStatus status, PipelineStage stage,
                         ApplicationStatus newStatus, PipelineStage newStage) {
    }

    public record Result(boolean applied, List<Change> corrected, List<Change> needsDecision) {
    }

    public Result repair(boolean apply, String actorUserId) {
        // Read in full first: saving moves an application from one status's list to another's.
        List<Application> all = new ArrayList<>();
        for (ApplicationStatus status : ApplicationStatus.values()) {
            all.addAll(applications.findByStatusOrderBySubmittedAtDesc(status));
        }

        List<Change> corrected = new ArrayList<>();
        List<Change> needsDecision = new ArrayList<>();
        for (Application application : all) {
            if (!StatusStageAlignment.needsAlignment(application.getPipelineStage(), application.getStatus())) {
                continue;
            }
            Change change = correctionFor(application);
            if (change.newStatus() == change.status() && change.newStage() == change.stage()) {
                needsDecision.add(change);
                continue;
            }
            if (apply) {
                save(application, change, actorUserId);
            }
            corrected.add(change);
        }
        return new Result(apply, corrected, needsDecision);
    }

    private static Change correctionFor(Application application) {
        ApplicationStatus status = application.getStatus();
        PipelineStage stage = application.getPipelineStage();
        ApplicationStatus newStatus = status;
        PipelineStage newStage = stage;
        if (StatusStageAlignment.hasEndedUnsuccessfully(status)) {
            if (stage == null || !stage.isTerminal()) {
                newStage = StatusStageAlignment.canonicalStage(status);
            }
        } else if (stage != null && stage.getOrder() > StatusStageAlignment.canonicalStage(status).getOrder()) {
            newStatus = StatusStageAlignment.statusAfterMove(status, stage);
        }
        return new Change(application.getId(), status, stage, newStatus, newStage);
    }

    private void save(Application application, Change change, String actorUserId) {
        LocalDateTime lastChanged = application.getUpdatedAt() != null ? application.getUpdatedAt() : LocalDateTime.now();
        application.setStatus(change.newStatus());
        if (change.newStage() != change.stage()) {
            application.setPipelineStage(change.newStage());
            application.setPipelineStageEnteredAt(lastChanged);
        }
        if (change.newStatus() == ApplicationStatus.WITHDRAWN && application.getWithdrawnAt() == null) {
            application.setWithdrawnAt(application.getPipelineStageEnteredAt() != null
                    ? application.getPipelineStageEnteredAt() : lastChanged);
        }
        applications.save(application);
        auditLogService.logUserAction(actorUserId, "STATUS_REPAIRED", "APPLICATION", application.getId(),
                String.format("Status %s to %s, stage %s to %s",
                        change.status(), change.newStatus(), change.stage(), change.newStage()));
    }
}
