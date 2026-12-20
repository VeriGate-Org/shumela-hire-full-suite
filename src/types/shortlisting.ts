export interface ShortlistApplicant {
  id: string | number;
  name: string;
  surname: string;
  email: string;
}

export interface ShortlistApplication {
  id: string | number;
  applicant: ShortlistApplicant;
  status: string;
  jobTitle: string;
  jobPostingId: string | number;
  submittedAt: string;
  rating: number | null;
}

export type ShortlistApprovalStatus = 'PENDING_APPROVAL' | 'APPROVED' | 'REJECTED';

export interface ShortlistScore {
  id: string | number;
  application: ShortlistApplication;
  totalScore: number;
  skillsMatchScore: number;
  experienceScore: number;
  educationScore: number;
  screeningScore: number;
  keywordMatchScore: number;
  scoreBreakdown: string | null;
  isShortlisted: boolean;
  manuallyOverridden: boolean;
  overrideReason: string | null;
  /** Null until the first time this candidate is shortlisted — see ApplicationLifecycleGuard's
   *  decision-time rule: self-approved immediately when a Hiring Manager (or Admin) makes the
   *  shortlist call themselves, otherwise pending their sign-off before an interview can start. */
  approvalStatus: ShortlistApprovalStatus | null;
  approvedBy: string | null;
  approvedAt: string | null;
  createdAt: string;
}

export interface ShortlistingSummary {
  totalCandidates: number;
  shortlisted: number;
  notShortlisted: number;
  averageScore: number;
  highestScore: number;
  lowestScore: number;
  /** Parts of the vacancy that were never filled in, so cannot be scored against. */
  vacancyGaps?: string[];
  vacancyFullyConfigured?: boolean;
}

export interface ShortlistOverrideRequest {
  include: boolean;
  reason: string;
  userId: string | null;
}

export interface ShortlistApprovalRequest {
  approved: boolean;
  reason?: string;
}
