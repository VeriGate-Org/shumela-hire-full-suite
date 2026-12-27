// Mirrors SignOffStateResponse (backend/.../dto/SignOffStateResponse.java). Register #122's formal
// RECOMMENDED BY / SUPPORTED BY / APPROVED BY sign-off chain on a requisition's preferred candidate,
// grounded in the real IDC appointment memo's sign-off block.

export type SignOffStatus = 'NOT_STARTED' | 'PENDING' | 'APPROVED' | 'REJECTED';

export type SignOffStage = 'RECOMMENDED_BY' | 'SUPPORTED_BY' | 'APPROVED_BY';

export type SignOffAction = 'RECOMMEND' | 'SUPPORT' | 'APPROVE' | 'REJECT' | 'REASSIGN';

export interface SignOffHistoryEntry {
  stage: SignOffStage;
  action: SignOffAction;
  actorUserId: string | null;
  actorName: string | null;
  timestamp: string;
  comment: string | null;
}

export interface PsychometricEvidence {
  score: number | null;
  recommendation: string | null;
}

/** Who's actually assigned to a stage — register #125. Null means nobody is specifically
 *  assigned, so the stage stays open to everyone holding its role. */
export interface StageAssignee {
  userId: string;
  name: string;
}

export interface SignOffStateResponse {
  requisitionId: string;
  status: SignOffStatus;
  stage: SignOffStage | null;
  history: SignOffHistoryEntry[];
  psychometricWarning: boolean;
  psychometricEvidence: PsychometricEvidence | null;
  /** Always populated from the requisition's own fields, regardless of {@link status} — so the
   *  panel can show who will be asked before the chain even starts. */
  recommendedBy: StageAssignee | null;
  supportedBy: StageAssignee | null;
  approvedBy: StageAssignee | null;
}

/** Maps a stage to the {@link SignOffStateResponse} field naming its assignee. */
export const SIGNOFF_STAGE_ASSIGNEE_KEY: Record<SignOffStage, 'recommendedBy' | 'supportedBy' | 'approvedBy'> = {
  RECOMMENDED_BY: 'recommendedBy',
  SUPPORTED_BY: 'supportedBy',
  APPROVED_BY: 'approvedBy',
};

export const SIGNOFF_STAGE_LABELS: Record<SignOffStage, string> = {
  RECOMMENDED_BY: 'Recommended by',
  SUPPORTED_BY: 'Supported by',
  APPROVED_BY: 'Approved by',
};

export const SIGNOFF_STAGE_ROLE: Record<SignOffStage, string> = {
  RECOMMENDED_BY: 'HIRING_MANAGER',
  SUPPORTED_BY: 'HR_MANAGER',
  APPROVED_BY: 'EXECUTIVE',
};

export const SIGNOFF_ACTION_LABELS: Record<SignOffAction, string> = {
  RECOMMEND: 'Recommend',
  SUPPORT: 'Support',
  APPROVE: 'Approve',
  REJECT: 'Reject',
  REASSIGN: 'Reassign',
};

/** The forward action that belongs to each stage — the action a role takes to move the chain on. */
export const SIGNOFF_STAGE_ACTION: Record<SignOffStage, SignOffAction> = {
  RECOMMENDED_BY: 'RECOMMEND',
  SUPPORTED_BY: 'SUPPORT',
  APPROVED_BY: 'APPROVE',
};
