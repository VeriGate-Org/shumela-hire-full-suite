import { groupApplicationsByRequisition } from '@/components/InterviewScheduler';
import type { Application } from '@/components/InterviewScheduler';

const app = (overrides: Partial<Application>): Application => ({
  id: 'app-1',
  applicantId: 'applicant-1',
  applicantName: 'Thandi Nkosi',
  applicantEmail: 'thandi@example.com',
  jobAdId: 'job-1',
  jobTitle: 'Legal Advisor',
  department: 'Legal',
  status: 'SHORTLISTED',
  canScheduleInterview: true,
  requisitionId: 'req-1',
  ...overrides,
});

describe('groupApplicationsByRequisition', () => {
  it('excludes applications with no requisitionId', () => {
    const groups = groupApplicationsByRequisition([app({ requisitionId: null })]);
    expect(groups).toEqual([]);
  });

  it('excludes applications that can no longer be scheduled', () => {
    const groups = groupApplicationsByRequisition([app({ canScheduleInterview: false })]);
    expect(groups).toEqual([]);
  });

  it('groups applications sharing a requisitionId together', () => {
    const groups = groupApplicationsByRequisition([
      app({ id: 'app-1', requisitionId: 'req-1' }),
      app({ id: 'app-2', requisitionId: 'req-1' }),
      app({ id: 'app-3', requisitionId: 'req-2' }),
    ]);
    expect(groups).toHaveLength(2);
    const reqOne = groups.find((g) => g.requisitionId === 'req-1');
    expect(reqOne?.applications.map((a) => a.id)).toEqual(['app-1', 'app-2']);
  });

  it('labels a group from its first application, falling back when fields are blank', () => {
    const groups = groupApplicationsByRequisition([
      app({ id: 'app-1', jobTitle: '', department: '' }),
      app({ id: 'app-2', jobTitle: 'Legal Advisor', department: 'Legal' }),
    ]);
    expect(groups).toHaveLength(1);
    expect(groups[0].jobTitle).toBe('Untitled role');
    expect(groups[0].department).toBe('');
  });
});
