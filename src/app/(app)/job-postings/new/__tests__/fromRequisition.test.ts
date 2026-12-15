import { jobPostingFieldsFromRequisition } from '../fromRequisition';
import { RequisitionData, RequisitionStatus } from '@/types/workflow';

function requisition(overrides: Partial<RequisitionData> = {}): RequisitionData {
  return {
    id: 'req-1',
    jobTitle: 'Dealmaker',
    department: 'Corporate Finance',
    location: 'Sandton',
    employmentType: 'FULL_TIME',
    description: 'Originate and structure transactions.',
    status: RequisitionStatus.APPROVED,
    createdBy: 'user-1',
    createdAt: new Date('2026-08-13T09:00:00Z'),
    updatedAt: new Date('2026-08-20T09:00:00Z'),
    approvalHistory: [],
    ...overrides,
  } as RequisitionData;
}

describe('jobPostingFieldsFromRequisition', () => {
  it('maps the requisition fields a job posting draft needs', () => {
    const mapped = jobPostingFieldsFromRequisition(requisition());

    expect(mapped).toEqual({
      requisitionId: 'req-1',
      title: 'Dealmaker',
      department: 'Corporate Finance',
      location: 'Sandton',
      employmentType: 'FULL_TIME',
      description: 'Originate and structure transactions.',
    });
  });

  it('does not carry over server-owned or irrelevant requisition fields', () => {
    const mapped = jobPostingFieldsFromRequisition(requisition());

    expect(mapped).not.toHaveProperty('status');
    expect(mapped).not.toHaveProperty('approvalHistory');
    expect(mapped).not.toHaveProperty('createdBy');
    expect(mapped).not.toHaveProperty('createdAt');
    expect(mapped).not.toHaveProperty('jobTitle'); // renamed to `title`, not duplicated
  });
});
