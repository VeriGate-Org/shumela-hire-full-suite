import { requisitionToFormData } from '../fromRequisition';
import { RequisitionData, RequisitionStatus } from '@/types/workflow';

function requisition(overrides: Partial<RequisitionData> = {}): RequisitionData {
  return {
    id: 'req-1',
    jobTitle: 'Dealmaker',
    department: 'Corporate Finance',
    location: 'Sandton',
    employmentType: 'FULL_TIME',
    description: 'Originate and structure transactions.',
    status: RequisitionStatus.DRAFT,
    createdBy: 'user-1',
    createdAt: new Date('2026-08-13T09:00:00Z'),
    updatedAt: new Date('2026-08-20T09:00:00Z'),
    approvalHistory: [],
    ...overrides,
  } as RequisitionData;
}

describe('requisitionToFormData', () => {
  it('converts numeric salary fields to the strings the controlled inputs expect', () => {
    const mapped = requisitionToFormData(requisition({ salaryMin: 800000, salaryMax: 1100000 }));

    expect(mapped.salaryMin).toBe('800000');
    expect(mapped.salaryMax).toBe('1100000');
    expect(typeof mapped.salaryMin).toBe('string');
    expect(typeof mapped.salaryMax).toBe('string');
  });

  it('renders an absent salary as an empty string, not "null" or "undefined"', () => {
    const mapped = requisitionToFormData(requisition({ salaryMin: undefined, salaryMax: undefined }));

    expect(mapped.salaryMin).toBe('');
    expect(mapped.salaryMax).toBe('');
  });

  it('coalesces absent hiring manager / justification to empty strings, not undefined', () => {
    const mapped = requisitionToFormData(requisition({ hiringManagerId: undefined, justification: undefined }));

    expect(mapped.hiringManagerId).toBe('');
    expect(mapped.justification).toBe('');
  });

  it('carries the stored verification requirements, so saving the edit does not clear them', () => {
    const mapped = requisitionToFormData(
      requisition({ requiredCheckTypes: '["CRIMINAL_CHECK"]', enforceCheckCompletion: true }));

    expect(mapped.requiredCheckTypes).toBe('["CRIMINAL_CHECK"]');
    expect(mapped.enforceCheckCompletion).toBe(true);
  });

  it('defaults absent verification requirements to none', () => {
    const mapped = requisitionToFormData(
      requisition({ requiredCheckTypes: undefined, enforceCheckCompletion: undefined }));

    expect(mapped.requiredCheckTypes).toBe('[]');
    expect(mapped.enforceCheckCompletion).toBe(false);
  });

  it('carries the pinned job-profile provenance through unchanged', () => {
    const mapped = requisitionToFormData(requisition({ jobProfileId: 'profile-1', jobProfileVersionNumber: 2 }));

    expect(mapped.jobProfileId).toBe('profile-1');
    expect(mapped.jobProfileVersionNumber).toBe(2);
  });

  it('carries jobGrade/occupationalLevel/contractDuration through unchanged (register #46)', () => {
    const mapped = requisitionToFormData(requisition({
      jobGrade: 'P-Band',
      occupationalLevel: 'Skilled Technical',
      contractDuration: '12 months',
    }));

    expect(mapped.jobGrade).toBe('P-Band');
    expect(mapped.occupationalLevel).toBe('Skilled Technical');
    expect(mapped.contractDuration).toBe('12 months');
  });

  it('carries timeToHireTargetWorkingDays through, defaulting to 45 rather than undefined (register #40)', () => {
    expect(requisitionToFormData(requisition({ timeToHireTargetWorkingDays: 60 })).timeToHireTargetWorkingDays).toBe(60);
    expect(requisitionToFormData(requisition({ timeToHireTargetWorkingDays: undefined })).timeToHireTargetWorkingDays).toBe(45);
  });

  it('carries the team through, so saving an edit does not clear it', () => {
    expect(requisitionToFormData(requisition({ teamMemberIds: ['a1', 'x2'] })).teamMemberIds).toEqual(['a1', 'x2']);
    expect(requisitionToFormData(requisition({ teamMemberIds: undefined })).teamMemberIds).toEqual([]);
  });

  it('carries assignedRecruiterIds through, defaulting to an empty list rather than undefined (register #48)', () => {
    expect(requisitionToFormData(requisition({ assignedRecruiterIds: ['r1', 'r2'] })).assignedRecruiterIds)
      .toEqual(['r1', 'r2']);
    expect(requisitionToFormData(requisition({ assignedRecruiterIds: undefined })).assignedRecruiterIds)
      .toEqual([]);
  });

  it('carries competencies through, defaulting to an empty list rather than undefined (register #45)', () => {
    const competencies = [{ category: 'BEHAVIOURAL' as const, competencyName: 'Teamwork', required: true }];
    expect(requisitionToFormData(requisition({ competencies })).competencies).toEqual(competencies);
    expect(requisitionToFormData(requisition({ competencies: undefined })).competencies).toEqual([]);
  });
});
