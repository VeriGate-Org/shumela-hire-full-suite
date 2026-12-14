import { RequisitionData } from '@/types/workflow';

/**
 * What an approved requisition contributes to a brand-new job posting draft.
 *
 * Explicit field-by-field, not a spread: RequisitionData and JobPostingData share almost no shape
 * (jobTitle vs title, no experienceLevel/benefits/salaryCurrency/etc. on either side), so a
 * spread-and-exclude — the pattern this page's cloneFrom path uses for an actual JobPosting —
 * would be silently wrong here.
 */
export function jobPostingFieldsFromRequisition(requisition: RequisitionData): Record<string, unknown> {
  return {
    requisitionId: requisition.id,
    title: requisition.jobTitle,
    department: requisition.department,
    location: requisition.location,
    // Both Requisition and JobPosting back onto the same EmploymentType enum and the same
    // useEmploymentTypes() options, so the raw value means the same thing on both sides.
    employmentType: requisition.employmentType,
    description: requisition.description,
  };
}
