import { RequisitionData } from '@/types/workflow';

/**
 * RequisitionFormData's salaryMin/salaryMax are controlled-input strings; the fetched record's
 * are BigDecimal-backed JSON numbers. Spreading the raw response in would hand the form a number
 * where every input expects a string.
 */
export function requisitionToFormData(requisition: RequisitionData): Record<string, unknown> {
  return {
    jobTitle: requisition.jobTitle,
    department: requisition.department,
    location: requisition.location,
    employmentType: requisition.employmentType,
    salaryMin: requisition.salaryMin != null ? String(requisition.salaryMin) : '',
    salaryMax: requisition.salaryMax != null ? String(requisition.salaryMax) : '',
    description: requisition.description,
    hiringManagerId: requisition.hiringManagerId ?? '',
    hrApproverId: requisition.hrApproverId ?? '',
    executiveApproverId: requisition.executiveApproverId ?? '',
    assignedRecruiterIds: requisition.assignedRecruiterIds ?? [],
    teamMemberIds: requisition.teamMemberIds ?? [],
    justification: requisition.justification ?? '',
    jobProfileId: requisition.jobProfileId,
    jobProfileVersionNumber: requisition.jobProfileVersionNumber,
    jobGrade: requisition.jobGrade,
    occupationalLevel: requisition.occupationalLevel,
    contractDuration: requisition.contractDuration,
    competencies: requisition.competencies ?? [],
    timeToHireTargetWorkingDays: requisition.timeToHireTargetWorkingDays ?? 45,
    // Saving the edit sends these back, and update() now stores them: left unmapped, the form's
    // defaults ('[]', false) would silently clear the draft's verification requirements.
    requiredCheckTypes: requisition.requiredCheckTypes || '[]',
    enforceCheckCompletion: requisition.enforceCheckCompletion ?? false,
  };
}
