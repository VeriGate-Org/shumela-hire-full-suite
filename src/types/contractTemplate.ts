/**
 * Mirrors the backend's ContractTemplate/ContractClause/ContractDocumentKind entities and the
 * ContractTemplateController's preview request shape.
 */

/** The four real IDC document shapes — fixed, not user-created. */
export type ContractDocumentKind =
  | 'FTC_CONTRACT'
  | 'FTC_APPOINTMENT_LETTER'
  | 'PERMANENT_CONTRACT'
  | 'PERMANENT_APPOINTMENT_LETTER';

export const CONTRACT_DOCUMENT_KINDS: ContractDocumentKind[] = [
  'FTC_APPOINTMENT_LETTER',
  'FTC_CONTRACT',
  'PERMANENT_APPOINTMENT_LETTER',
  'PERMANENT_CONTRACT',
];

export const CONTRACT_DOCUMENT_KIND_LABELS: Record<ContractDocumentKind, string> = {
  FTC_CONTRACT: 'Fixed-term contract',
  FTC_APPOINTMENT_LETTER: 'Fixed-term appointment letter',
  PERMANENT_CONTRACT: 'Permanent service contract',
  PERMANENT_APPOINTMENT_LETTER: 'Permanent appointment letter',
};

/** One shared merge-field set applies to all four kinds — confirmed field-for-field against
 *  ContractDocumentService.buildMergeFields(Offer, Applicant), no orphans either direction. */
export const CONTRACT_MERGE_FIELDS: string[] = [
  'employeeName',
  'idNumber',
  'employeeAddress',
  'position',
  'department',
  'division',
  'remunerationPackage',
  'startDate',
  'effectiveDate',
  'contractEndDate',
  'asrReviewYear',
];

/** The only real condition key today. `clauseApplies` omits (doesn't blank) any clause whose
 *  conditionKey it doesn't recognise, so a free-text key is still a legitimate thing to type —
 *  it just won't render until the backend learns to evaluate it. */
export const ASR_CLAUSE_CONDITION_KEY = 'ASR_CLAUSE';

export interface ContractClause {
  clauseNumber: string;
  heading?: string | null;
  bodyTemplate?: string | null;
  sortOrder: number;
  conditional: boolean;
  conditionKey?: string | null;
}

export interface ContractTemplate {
  id?: string;
  documentKind: ContractDocumentKind;
  versionNumber?: number;
  effectiveFrom?: string | null;
  isActive: boolean;
  clauses: ContractClause[];
  createdBy?: string;
  createdAt?: string;
}

export interface ContractTemplatePreviewRequest {
  documentKind: ContractDocumentKind;
  clauses: ContractClause[];
  offerId: string;
}

/** Minimal offer shape for the preview screen's offer picker — only what's shown in the list,
 *  not the full record `OfferManagement.tsx` works with. */
export interface OfferSummary {
  id: string;
  offerNumber: string;
  jobTitle: string;
  offerType: string;
  candidateName?: string;
}
