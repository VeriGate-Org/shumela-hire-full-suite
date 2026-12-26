// Mirrors CandidateComparisonResponse (backend/.../dto/CandidateComparisonResponse.java). Grounded
// in the real IDC "TA Integrated Matrix" template's "Totals" sheet.

export type RequisitionBand = 'STANDARD' | 'MANAGEMENT' | 'EXECUTIVE';

export type RecommendationBand =
  | 'NOT_RECOMMENDED'
  | 'RECOMMENDED_WITH_RESERVATION'
  | 'RECOMMENDED'
  | 'STRONGLY_RECOMMENDED';

export interface CategoryScore {
  rawValue: number | null;
  rawScale: '0-100' | '1-5';
  weight: number;
  available: boolean;
  unavailableReason: string | null;
}

export interface CandidateComparisonRow {
  applicationId: string;
  candidateName: string | null;
  gender: string | null;
  race: string | null;
  disabilityStatus: string | null;
  qualifications: CategoryScore;
  experience: CategoryScore;
  assessments: CategoryScore;
  interview: CategoryScore;
  overallScorePercent: number | null;
  recommendationBand: RecommendationBand | null;
  scoredWeightFraction: number;
  preferred: boolean;
}

export interface CandidateComparisonResponse {
  requisitionId: string;
  jobTitle: string | null;
  band: RequisitionBand;
  qualificationsWeight: number;
  experienceWeight: number;
  assessmentsWeight: number;
  interviewWeight: number;
  bandWeightingDefaulted: boolean;
  candidates: CandidateComparisonRow[];
  preferredApplicationId: string | null;
  preferredCandidateJustification: string | null;
  preferredCandidateMarkedBy: string | null;
  preferredCandidateMarkedAt: string | null;
}

export const RECOMMENDATION_BAND_LABELS: Record<RecommendationBand, string> = {
  NOT_RECOMMENDED: 'Not Recommended',
  RECOMMENDED_WITH_RESERVATION: 'Recommended with Reservation',
  RECOMMENDED: 'Recommended',
  STRONGLY_RECOMMENDED: 'Strongly Recommended',
};

export const BAND_LABELS: Record<RequisitionBand, string> = {
  STANDARD: 'Standard',
  MANAGEMENT: 'Management',
  EXECUTIVE: 'Executive',
};
