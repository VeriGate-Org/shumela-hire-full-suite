export enum RequisitionStatus {
  DRAFT = 'DRAFT',
  SUBMITTED = 'SUBMITTED',
  PENDING_HR_APPROVAL = 'PENDING_HR_APPROVAL',
  PENDING_HIRING_MANAGER_APPROVAL = 'PENDING_HIRING_MANAGER_APPROVAL',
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
  EXECUTIVE = 'EXECUTIVE',
  /** Raises requisitions, submits them, and forwards a pending stage for cover. Never approves. */
  RECRUITER = 'RECRUITER'
}

export interface WorkflowTransition {
  from: RequisitionStatus;
  to: RequisitionStatus;
  action: WorkflowAction;
  allowedRoles: ApprovalRole[];
  requiresComment?: boolean;
}

export type CompetencyCategory = 'LEADERSHIP' | 'TECHNICAL' | 'BEHAVIOURAL';

/** One competency entry on a requisition — register #45. */
export interface RequisitionCompetency {
  category: CompetencyCategory;
  competencyName: string;
  required: boolean;
}

export interface RequisitionData {
  id: string;
  jobTitle: string;
  department: string;
  location: string;
  employmentType: string;
  /**
   * Tenure — register #144.
   *
   * <p>Separate from employmentType, which is hours: a post can be full-time and fixed-term for
   * 24 months. The contractDuration below is older than this and was already declared — it has
   * been on the entity, mapped in DynamoRequisitionRepository and rendered in the review step all
   * along, with no input anywhere to set it.
   */
  contractType?: string;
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
  /** Named recruiter(s) responsible for this requisition — register #48. Additive metadata only. */
  assignedRecruiterIds?: string[];
  /** Everyone else working on this requisition. HR Administrators here are notified of work. */
  teamMemberIds?: string[];
  /** User id a forward has assigned the current pending stage to, if any — register item #41. */
  pendingApproverId?: string;
  /** HR Manager who decides the HR stage; null/absent means any HR Manager. */
  hrApproverId?: string | null;
  /** Executive who approves the preferred-candidate sign-off chain's final stage — register #125;
   *  null/absent means any Executive. */
  executiveApproverId?: string | null;
  justification?: string;
  jobProfileId?: string;
  jobProfileVersionNumber?: number;
  jobGrade?: string;
  occupationalLevel?: string;
  contractDuration?: string;
  /** Leadership/technical/behavioural competencies — register #45. */
  competencies?: RequisitionCompetency[];
  /** JSON array of check-type codes — the API stores it as a string. */
  requiredCheckTypes?: string;
  enforceCheckCompletion?: boolean;
  /** Working days allowed from approval to all positions filled — register #40. Defaults to 45. */
  timeToHireTargetWorkingDays?: number;
  /** When this requisition first entered APPROVED — the KPI clock's start. */
  approvedAt?: string;
  /** When every position raised from this requisition was marked filled. */
  filledAt?: string;
  /** When the day-30 time-to-hire warning last fired, if it has. */
  kpiWarningIssuedAt?: string;
  /** The application marked preferred from the candidate comparison screen (register #115) —
   *  null until that decision has been made, clearable back to null. */
  preferredApplicationId?: string | null;
  preferredCandidateJustification?: string | null;
  preferredCandidateMarkedBy?: string | null;
  preferredCandidateMarkedAt?: string | null;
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

/** The four buckets of GET /api/requisitions/kpi-summary — register #40. */
export type TimeToHireKpiBucketName =
  | 'ON_TRACK'
  | 'ACTIVE_AND_MISSED'
  | 'CLOSED_AFTER_MISSING'
  | 'NO_KPI_APPLIED';

export interface TimeToHireKpiItem {
  id: string;
  jobTitle: string;
  department: string;
  targetWorkingDays: number;
  /** Working days from approval to now (still open) or to filling (closed). Null for NO_KPI_APPLIED. */
  workingDaysElapsed: number | null;
}

export interface TimeToHireKpiSummary {
  countsByBucket: Record<TimeToHireKpiBucketName, number>;
  itemsByBucket: Record<TimeToHireKpiBucketName, TimeToHireKpiItem[]>;
  totalConsidered: number;
  /** Requisitions that fit none of the four named buckets — not yet approved, filled within
   *  target, or rejected after approval. Surfaced rather than hidden; see the backend DTO. */
  unbucketed: number;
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