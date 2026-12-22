package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Decides which approval stages a requisition must pass through.
 *
 * <p>There is one: an HR Manager's approval is final, whatever the salary band. Until December 2026
 * a band above R1,000,000, or no band at all, also needed an Executive. The client confirmed that
 * Executives approve nothing, so that stage and its threshold were removed.
 *
 * <p>Routing still goes through here, rather than being assumed by callers, so that the chain shown
 * on screen, the audit trail and the approval itself cannot disagree.
 */
@Service
public class DelegationMatrixService {

    /** The ordered chain of approval stages this requisition must clear. Never empty. */
    public List<ApprovalStage> requiredChain(Requisition requisition) {
        return List.of(ApprovalStage.HR_MANAGER);
    }

    /** The stage a requisition is awaiting, or null if it is not awaiting approval. */
    public ApprovalStage pendingStage(Requisition requisition) {
        return requisition != null && requisition.getStatus() == RequisitionStatus.PENDING_HR_APPROVAL
                ? ApprovalStage.HR_MANAGER : null;
    }

    /** Why a requisition routes the way it does, for the screen and the audit trail. */
    public String routingRationale(Requisition requisition) {
        return "HR Manager approval is final for every requisition, whatever its salary band.";
    }

    /** Stages in a requisition approval chain. */
    public enum ApprovalStage {
        HR_MANAGER
    }
}
