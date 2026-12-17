import { ApprovalTimelineService } from '../approvalTimelineService';

/**
 * Register #41: RESEND and FORWARD approval-history entries were previously dropped silently by
 * `buildTimeline` — it only recognised SUBMIT/APPROVE/REJECT — so a resend or forward left no
 * trace on the approval trail shown on the requisition detail page.
 */
describe('ApprovalTimelineService.buildTimeline — RESEND and FORWARD', () => {
  const service = new ApprovalTimelineService();

  it('renders a RESEND entry as an info step naming the stage and the actor', () => {
    const steps = service.buildTimeline({
      id: 'req-1',
      status: 'PENDING_HR_APPROVAL',
      approvalHistory: [
        { role: 'HR_MANAGER', action: 'RESEND', actorName: 'Thandi Nkosi', timestamp: '2026-12-01T10:00:00Z' },
      ],
    });

    const resendStep = steps.find((s) => s.status === 'info');
    expect(resendStep).toBeDefined();
    expect(resendStep?.role).toContain('HR Manager');
    expect(resendStep?.approverName).toBe('Thandi Nkosi');
  });

  it('renders a FORWARD entry as an info step, distinct from a resend', () => {
    const steps = service.buildTimeline({
      id: 'req-1',
      status: 'PENDING_HR_APPROVAL',
      approvalHistory: [
        {
          role: 'HR_MANAGER',
          action: 'FORWARD',
          actorName: 'Thandi Nkosi',
          comment: 'Please pick this up',
          timestamp: '2026-12-01T10:00:00Z',
        },
      ],
    });

    const forwardStep = steps.find((s) => s.status === 'info');
    expect(forwardStep).toBeDefined();
    expect(forwardStep?.role).toMatch(/Forward/i);
    expect(forwardStep?.comment).toBe('Please pick this up');
  });

  it('does not let a RESEND/FORWARD step suppress the still-pending stage', () => {
    const steps = service.buildTimeline({
      id: 'req-1',
      status: 'PENDING_HR_APPROVAL',
      approvalHistory: [
        { role: 'HR_MANAGER', action: 'SUBMIT', actorName: 'Actor', timestamp: '2026-12-01T09:00:00Z' },
        { role: 'HR_MANAGER', action: 'RESEND', actorName: 'Actor', timestamp: '2026-12-01T10:00:00Z' },
      ],
    });

    expect(steps.some((s) => s.status === 'pending')).toBe(true);
  });
});
