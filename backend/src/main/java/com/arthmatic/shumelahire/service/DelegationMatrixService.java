package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.RequisitionApproval;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Decides which approval stages a requisition must pass through, based on its value.
 *
 * <p>Before this existed, {@code RequisitionService.submit()} always routed to HR and
 * {@code approve()} always walked HR then Executive, for every requisition regardless of value.
 * A R200,000 role and a R1,100,000 role followed an identical path, so the approval chain recorded
 * who acted but never enforced <em>who was required to act</em>.</p>
 *
 * <p>Routing is on the <strong>top</strong> of the advertised band ({@code salaryMax}), which is the
 * maximum exposure the approver is authorising. A requisition with no salary information routes to
 * the full chain — the conservative default, because an unpriced role is not evidence of a cheap one.</p>
 *
 * <p>The threshold is configuration, not code, because the delegation framework belongs to the
 * client. It is read from {@code shumelahire.requisition.executive-approval-threshold} so it can be
 * set per environment during implementation without a release.</p>
 */
@Service
public class DelegationMatrixService {

    private static final Logger logger = LoggerFactory.getLogger(DelegationMatrixService.class);

    /**
     * Band above which executive approval is required in addition to HR.
     *
     * <p>Default is R1,000,000, set against the IDC demo tenant so that routing matches the
     * delegation behaviour described in Schedule 3: Risk Manager (ceiling R1.1m) escalates to the
     * executive, while Senior Business Analyst (R800k) and Project Manager (R950k) sit within the
     * HR delegation. Confirm against the client's actual delegation matrix during discovery before
     * treating it as correct.</p>
     */
    private final BigDecimal executiveApprovalThreshold;

    public DelegationMatrixService(
            @Value("${shumelahire.requisition.executive-approval-threshold:1000000}")
            BigDecimal executiveApprovalThreshold) {
        this.executiveApprovalThreshold = executiveApprovalThreshold;
        logger.info("Delegation matrix active: executive approval required above {}", executiveApprovalThreshold);
    }

    public BigDecimal getExecutiveApprovalThreshold() {
        return executiveApprovalThreshold;
    }

    /**
     * The ordered chain of approval stages this requisition must clear.
     *
     * @return at least one stage; never empty.
     */
    public List<ApprovalStage> requiredChain(Requisition requisition) {
        BigDecimal ceiling = requisition == null ? null : requisition.getSalaryMax();

        if (ceiling == null) {
            // No band recorded — require the full chain rather than assume a low-value role.
            return List.of(ApprovalStage.HR_MANAGER, ApprovalStage.EXECUTIVE);
        }

        if (ceiling.compareTo(executiveApprovalThreshold) > 0) {
            return List.of(ApprovalStage.HR_MANAGER, ApprovalStage.EXECUTIVE);
        }

        return List.of(ApprovalStage.HR_MANAGER);
    }

    /**
     * The stage a requisition is currently awaiting, or null if it is not in a single-stage
     * approval state. Deliberately null (not one of the two) when both stages are open at once
     * ({@link RequisitionStatus#PENDING_HR_AND_EXECUTIVE_APPROVAL}) — see {@link #pendingStages}
     * for that case.
     */
    public ApprovalStage pendingStage(Requisition requisition) {
        if (requisition == null || requisition.getStatus() == null) {
            return null;
        }
        return switch (requisition.getStatus()) {
            case PENDING_HR_APPROVAL -> ApprovalStage.HR_MANAGER;
            case PENDING_EXECUTIVE_APPROVAL -> ApprovalStage.EXECUTIVE;
            default -> null;
        };
    }

    /**
     * Every stage this requisition is currently awaiting a decision on — register item #49. Zero
     * or one entry for every status that existed before parallel approval; two entries, minus
     * whichever has already been decided this submission cycle, for
     * {@link RequisitionStatus#PENDING_HR_AND_EXECUTIVE_APPROVAL}.
     */
    public List<ApprovalStage> pendingStages(Requisition requisition) {
        if (requisition != null
                && requisition.getStatus() == RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL) {
            List<ApprovalStage> pending = new ArrayList<>();
            if (!stageAlreadyDecidedThisCycle(requisition, ApprovalStage.HR_MANAGER)) {
                pending.add(ApprovalStage.HR_MANAGER);
            }
            if (!stageAlreadyDecidedThisCycle(requisition, ApprovalStage.EXECUTIVE)) {
                pending.add(ApprovalStage.EXECUTIVE);
            }
            return pending;
        }
        ApprovalStage single = pendingStage(requisition);
        return single == null ? List.of() : List.of(single);
    }

    /**
     * Whether, when both stages are required, they are sought concurrently rather than one after
     * the other. False whenever only one stage is required at all — a solo HR approval has nothing
     * to be parallel with.
     */
    public boolean isParallel(Requisition requisition) {
        return requisition != null
                && Boolean.TRUE.equals(requisition.getParallelApproval())
                && requiredChain(requisition).size() > 1;
    }

    /**
     * The status a requisition takes on submission: the combined parallel status when both stages
     * are required and configured to run concurrently, otherwise the first stage of the chain —
     * unchanged from before parallel approval existed.
     */
    public RequisitionStatus statusForStart(Requisition requisition) {
        if (isParallel(requisition)) {
            return RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL;
        }
        return statusForStage(requiredChain(requisition).get(0));
    }

    /**
     * Has this stage already recorded an {@code APPROVE} since the requisition's most recent
     * {@code SUBMIT}? Used only for the parallel case: with both stages open at once, approving one
     * must not re-approve, or forget, the other's already-recorded decision.
     *
     * <p>Scans backward and stops at the nearest {@code SUBMIT} — the boundary of the current
     * submission cycle — rather than the whole history, so an approval from a prior cycle (after a
     * rejection and a hypothetical resubmission) is never mistaken for this one's.</p>
     */
    public boolean stageAlreadyDecidedThisCycle(Requisition requisition, ApprovalStage stage) {
        List<RequisitionApproval> history = requisition == null ? null : requisition.getApprovalHistory();
        if (history == null) {
            return false;
        }
        for (int i = history.size() - 1; i >= 0; i--) {
            RequisitionApproval entry = history.get(i);
            if ("SUBMIT".equals(entry.getAction())) {
                break;
            }
            if ("APPROVE".equals(entry.getAction()) && stage.name().equals(entry.getRole())) {
                return true;
            }
        }
        return false;
    }

    /**
     * The status a requisition takes when it enters the given stage.
     */
    public RequisitionStatus statusForStage(ApprovalStage stage) {
        return switch (stage) {
            case HR_MANAGER -> RequisitionStatus.PENDING_HR_APPROVAL;
            case EXECUTIVE -> RequisitionStatus.PENDING_EXECUTIVE_APPROVAL;
        };
    }

    /**
     * The next status after the given stage approves, honouring this requisition's required chain.
     *
     * <p>This is the behaviour change: a requisition below the threshold terminates at APPROVED
     * after HR, instead of being pushed to an executive who was never required.</p>
     */
    public RequisitionStatus statusAfterApproval(Requisition requisition, ApprovalStage approvedStage) {
        List<ApprovalStage> chain = requiredChain(requisition);
        int index = chain.indexOf(approvedStage);

        if (index < 0 || index == chain.size() - 1) {
            return RequisitionStatus.APPROVED;
        }
        return statusForStage(chain.get(index + 1));
    }

    /**
     * Human-readable reason a requisition routes the way it does. Surfaced in the UI and the audit
     * trail so the routing decision is explainable rather than merely applied.
     */
    public String routingRationale(Requisition requisition) {
        BigDecimal ceiling = requisition == null ? null : requisition.getSalaryMax();

        if (ceiling == null) {
            return "No salary band recorded — full approval chain required.";
        }
        if (ceiling.compareTo(executiveApprovalThreshold) > 0) {
            return String.format("Band ceiling %s exceeds the %s executive threshold — executive approval required.",
                    ceiling.toPlainString(), executiveApprovalThreshold.toPlainString());
        }
        return String.format("Band ceiling %s is within the %s HR delegation — HR approval only.",
                ceiling.toPlainString(), executiveApprovalThreshold.toPlainString());
    }

    /**
     * Stages in a requisition approval chain, in escalation order.
     */
    public enum ApprovalStage {
        HR_MANAGER,
        EXECUTIVE
    }
}
