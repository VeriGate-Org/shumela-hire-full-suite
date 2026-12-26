// Mirrors SignOffStateResponse (backend/.../dto/SignOffStateResponse.java). Register #122's formal
// RECOMMENDED BY / SUPPORTED BY / APPROVED BY sign-off chain on a requisition's preferred candidate,
// grounded in the real IDC appointment memo's sign-off block.

export type SignOffStatus = 'NOT_STARTED' | 'PENDING' | 'APPROVED' | 'REJECTED';

export type SignOffStage = 'RECOMMENDED_BY' | 'SUPPORTED_BY' | 'APPROVED_BY';

export type SignOffAction = 'RECOMMEND' | 'SUPPORT' | 'APPROVE' | 'REJECT';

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

export interface SignOffStateResponse {
  requisitionId: string;
  status: SignOffStatus;
  stage: SignOffStage | null;
  history: SignOffHistoryEntry[];
  psychometricWarning: boolean;
  psychometricEvidence: PsychometricEvidence | null;
}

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
};

/** The forward action that belongs to each stage — the action a role takes to move the chain on. */
export const SIGNOFF_STAGE_ACTION: Record<SignOffStage, SignOffAction> = {
  RECOMMENDED_BY: 'RECOMMEND',
  SUPPORTED_BY: 'SUPPORT',
  APPROVED_BY: 'APPROVE',
};
