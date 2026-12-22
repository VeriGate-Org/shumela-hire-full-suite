import { RequisitionStatus, WorkflowAction, ApprovalRole, WorkflowTransition } from '../types/workflow';

/**
 * BPMN-style Workflow Definition for Requisition Approval Process
 * 
 * Flow: Draft → HR → Approved/Rejected. HR approval is final.
 * 
 * Each transition defines:
 * - from: source state
 * - to: target state  
 * - action: workflow action
 * - allowedRoles: who can perform this action
 * - requiresComment: whether comment is mandatory
 */
export const REQUISITION_WORKFLOW_TRANSITIONS: WorkflowTransition[] = [
  // Initial submission (Hiring Manager or HR creates and submits)
  {
    from: RequisitionStatus.DRAFT,
    to: RequisitionStatus.PENDING_HR_APPROVAL,
    action: WorkflowAction.SUBMIT,
    allowedRoles: [ApprovalRole.HR, ApprovalRole.HIRING_MANAGER, ApprovalRole.RECRUITER],
    requiresComment: false
  },

  // HR Approval Stage
  {
    from: RequisitionStatus.PENDING_HR_APPROVAL,
    to: RequisitionStatus.APPROVED,
    action: WorkflowAction.APPROVE,
    allowedRoles: [ApprovalRole.HR],
    requiresComment: false
  },
  {
    from: RequisitionStatus.PENDING_HR_APPROVAL,
    to: RequisitionStatus.REJECTED,
    action: WorkflowAction.REJECT,
    allowedRoles: [ApprovalRole.HR],
    requiresComment: true
  }
];

/**
 * Workflow State Machine Configuration
 */
export const WORKFLOW_STATES = {
  [RequisitionStatus.DRAFT]: {
    name: 'Draft',
    description: 'Requisition is being created',
    color: 'gray',
    icon: '📝',
    isTerminal: false,
    allowedActions: [WorkflowAction.SUBMIT]
  },
  [RequisitionStatus.SUBMITTED]: {
    name: 'Submitted',
    description: 'Waiting for HR approval',
    color: 'blue',
    icon: '📋',
    isTerminal: false,
    allowedActions: [WorkflowAction.APPROVE, WorkflowAction.REJECT]
  },
  [RequisitionStatus.PENDING_HR_APPROVAL]: {
    name: 'Pending HR Approval',
    description: 'HR review in progress',
    color: 'yellow',
    icon: '👥',
    isTerminal: false,
    allowedActions: [WorkflowAction.APPROVE, WorkflowAction.REJECT]
  },
  [RequisitionStatus.PENDING_HIRING_MANAGER_APPROVAL]: {
    name: 'Pending Manager Approval',
    description: 'Hiring manager review in progress',
    color: 'orange',
    icon: '👔',
    isTerminal: false,
    allowedActions: [WorkflowAction.APPROVE, WorkflowAction.REJECT]
  },
  [RequisitionStatus.APPROVED]: {
    name: 'Approved',
    description: 'Requisition approved - ready for posting',
    color: 'green',
    icon: '✅',
    isTerminal: true,
    allowedActions: []
  },
  [RequisitionStatus.REJECTED]: {
    name: 'Rejected',
    description: 'Requisition rejected',
    color: 'red',
    icon: '❌',
    isTerminal: true,
    allowedActions: []
  }
};

/**
 * Get next approval role in sequence
 */
export function getNextApprovalRole(currentStatus: RequisitionStatus): ApprovalRole | null {
  switch (currentStatus) {
    case RequisitionStatus.PENDING_HR_APPROVAL:
      return ApprovalRole.HR;
    default:
      return null;
  }
}

/**
 * Get allowed transitions from current state
 */
export function getAllowedTransitions(
  currentStatus: RequisitionStatus,
  userRole: ApprovalRole
): WorkflowTransition[] {
  return REQUISITION_WORKFLOW_TRANSITIONS.filter(
    transition => 
      transition.from === currentStatus && 
      transition.allowedRoles.includes(userRole)
  );
}

/**
 * Whether a resend or forward is available on a requisition's current pending stage.
 *
 * <p>Kept separate from {@link getAllowedTransitions}: resend and forward never change status,
 * they only ever act on whichever stage is currently pending, so they do not fit the from/to
 * transition model the rest of the workflow definition is built on.</p>
 */
export function canResendOrForward(status: RequisitionStatus, userRole: ApprovalRole): boolean {
  return status === RequisitionStatus.PENDING_HR_APPROVAL &&
    [ApprovalRole.HR, ApprovalRole.HIRING_MANAGER, ApprovalRole.RECRUITER].includes(userRole);
}

/**
 * Whether an HR Manager is shut out of deciding a requisition's HR stage because it is assigned to
 * another HR Manager. Mirrors RequisitionService.assertMayDecideHrStage: only HR Managers are
 * restricted, and an unassigned requisition is open to all of them.
 */
export function isHrStageAssignedElsewhere(
  status: RequisitionStatus,
  userRole: ApprovalRole,
  hrApproverId: string | null | undefined,
  currentUserId: string | null | undefined
): boolean {
  return status === RequisitionStatus.PENDING_HR_APPROVAL && userRole === ApprovalRole.HR && !!hrApproverId && hrApproverId !== currentUserId;
}

/**
 * Validate if transition is allowed
 */
export function isTransitionAllowed(
  fromStatus: RequisitionStatus,
  toStatus: RequisitionStatus,
  action: WorkflowAction,
  userRole: ApprovalRole
): boolean {
  const transition = REQUISITION_WORKFLOW_TRANSITIONS.find(
    t => t.from === fromStatus && 
         t.to === toStatus && 
         t.action === action
  );

  return transition ? transition.allowedRoles.includes(userRole) : false;
}

/**
 * Get workflow progress percentage
 */
export function getWorkflowProgress(status: RequisitionStatus): number {
  // Weighted against the stages the backend can actually reach. The previous map reserved 50 for
  // PENDING_HIRING_MANAGER_APPROVAL, which no backend path emits — the entity's RequisitionStatus
  // has six values and never routes to a hiring-manager stage — so a requisition awaiting its only
  // approval reported 33% while a third of the bar was held for a stage it would never visit.
  const progressMap: Record<string, number> = {
    [RequisitionStatus.DRAFT]: 0,
    [RequisitionStatus.SUBMITTED]: 25,
    [RequisitionStatus.PENDING_HR_APPROVAL]: 50,
    [RequisitionStatus.APPROVED]: 100,
    // Rejected is an end, not an achievement. It previously weighed 100, so a rejected requisition
    // rendered a full progress bar and read as complete.
    [RequisitionStatus.REJECTED]: 0
  };

  return progressMap[status] ?? 0;
}