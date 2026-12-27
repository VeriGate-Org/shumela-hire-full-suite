package com.arthmatic.shumelahire.dto;

import com.arthmatic.shumelahire.entity.SignOffHistoryEntry;
import com.arthmatic.shumelahire.entity.SignOffStage;
import com.arthmatic.shumelahire.entity.SignOffStatus;

import java.util.List;

/**
 * The preferred-candidate sign-off chain's current state — register #122, mirroring the real IDC
 * appointment memo's RECOMMENDED BY / SUPPORTED BY / APPROVED BY block.
 */
public class SignOffStateResponse {

    private String requisitionId;
    private SignOffStatus status;
    private SignOffStage stage;
    private List<SignOffHistoryEntry> history;

    /** True when the requisition requires a completed psychometric assessment
     *  ({@code Requisition.enforcePsychometricCompletion}) and the preferred candidate doesn't
     *  have one with a score on file yet. A heads-up only — nothing here blocks a decision. */
    private boolean psychometricWarning;

    /** The evidence to show alongside the decision, when it exists. */
    public record PsychometricEvidence(Integer score, String recommendation) {
    }

    private PsychometricEvidence psychometricEvidence;

    /** Who's actually assigned to a stage, resolved to a display name — register #125. Null means
     *  nobody is specifically assigned, so the stage stays open to everyone holding its role. */
    public record StageAssignee(String userId, String name) {
    }

    /** Always populated from the requisition's own fields, regardless of {@link #status} — so the
     *  panel can show who will be asked before the chain even starts. */
    private StageAssignee recommendedBy;
    private StageAssignee supportedBy;
    private StageAssignee approvedBy;

    public String getRequisitionId() { return requisitionId; }
    public void setRequisitionId(String requisitionId) { this.requisitionId = requisitionId; }

    public SignOffStatus getStatus() { return status; }
    public void setStatus(SignOffStatus status) { this.status = status; }

    public SignOffStage getStage() { return stage; }
    public void setStage(SignOffStage stage) { this.stage = stage; }

    public List<SignOffHistoryEntry> getHistory() { return history; }
    public void setHistory(List<SignOffHistoryEntry> history) { this.history = history; }

    public boolean isPsychometricWarning() { return psychometricWarning; }
    public void setPsychometricWarning(boolean psychometricWarning) { this.psychometricWarning = psychometricWarning; }

    public PsychometricEvidence getPsychometricEvidence() { return psychometricEvidence; }
    public void setPsychometricEvidence(PsychometricEvidence psychometricEvidence) { this.psychometricEvidence = psychometricEvidence; }

    public StageAssignee getRecommendedBy() { return recommendedBy; }
    public void setRecommendedBy(StageAssignee recommendedBy) { this.recommendedBy = recommendedBy; }

    public StageAssignee getSupportedBy() { return supportedBy; }
    public void setSupportedBy(StageAssignee supportedBy) { this.supportedBy = supportedBy; }

    public StageAssignee getApprovedBy() { return approvedBy; }
    public void setApprovedBy(StageAssignee approvedBy) { this.approvedBy = approvedBy; }
}
