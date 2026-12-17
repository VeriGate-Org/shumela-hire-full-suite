export enum RequisitionStatus {
  DRAFT = 'DRAFT',
  SUBMITTED = 'SUBMITTED',
  PENDING_HR_APPROVAL = 'PENDING_HR_APPROVAL',
  PENDING_HIRING_MANAGER_APPROVAL = 'PENDING_HIRING_MANAGER_APPROVAL',
  PENDING_EXECUTIVE_APPROVAL = 'PENDING_EXECUTIVE_APPROVAL',
  /** Both HR and Executive approval open at once — register item #49's parallel-approval toggle. */
  PENDING_HR_AND_EXECUTIVE_APPROVAL = 'PENDING_HR_AND_EXECUTIVE_APPROVAL',
  APPROVED = 'APPROVED',
  REJECTED = 'REJECTED'
}

export enum WorkflowAction {
  SUBMIT = 'SUBMIT',
  APPROVE = 'APPROVE',
  REJECT = 'REJECT',
  /** Re-sends the pending-approval notification without changing status — register item #41. */
  RESEND = 'RESEND',
  /** Reassigns the pending approval stage to a specific approver — register item #41. */
  FORWARD = 'FORWARD'
}

export enum ApprovalRole {
  HR = 'HR_MANAGER',
  HIRING_MANAGER = 'HIRING_MANAGER',
  EXECUTIVE = 'EXECUTIVE'
}

export interface WorkflowTransition {
  from: RequisitionStatus;
  to: RequisitionStatus;
  action: WorkflowAction;
  allowedRoles: ApprovalRole[];
  requiresComment?: boolean;
}

export interface RequisitionData {
  id: string;
  jobTitle: string;
  department: string;
  location: string;
  employmentType: string;
  salaryMin?: number;
  salaryMax?: number;
  description: string;
  status: RequisitionStatus;
  createdBy: string;
  createdAt: Date;
  updatedAt: Date;
  currentApprovalStep?: ApprovalRole;
  approvalHistory: ApprovalHistoryEntry[];
  hiringManagerId?: string;
  /** User id a forward has assigned the current pending stage to, if any — register item #41. */
  pendingApproverId?: string;
  justification?: string;
  jobProfileId?: string;
  jobProfileVersionNumber?: number;
  jobGrade?: string;
  occupationalLevel?: string;
  contractDuration?: string;
  /** JSON array of check-type codes — the API stores it as a string. */
  requiredCheckTypes?: string;
  enforceCheckCompletion?: boolean;
  /** When both HR and Executive approval are required, seek them concurrently — register #49. */
  parallelApproval?: boolean;
}

export interface ApprovalHistoryEntry {
  id: string;
  requisitionId: string;
  action: WorkflowAction;
  fromStatus: RequisitionStatus;
  toStatus: RequisitionStatus;
  approverRole: ApprovalRole;
  approverId: string;
  approverName: string;
  comment?: string;
  timestamp: Date;
}

/** A user eligible to be forwarded a requisition's current pending approval stage. */
export interface EligibleApprover {
  id: string;
  name: string;
  role: string;
}

export interface AuditLogEntry {
  id: string;
  entityType: string;
  entityId: string;
  action: string;
  userId: string;
  userName: string;
  userRole: string;
  details: string | null;
  timestamp: Date;
}