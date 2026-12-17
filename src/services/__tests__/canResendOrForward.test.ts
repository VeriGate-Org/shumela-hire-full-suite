import { canResendOrForward } from '../workflowDefinition';
import { ApprovalRole, RequisitionStatus } from '@/types/workflow';

/**
 * Register #41: resend and forward never change status, so they don't fit the from/to transition
 * table `getAllowedTransitions` is built on. This is the separate rule that decides when the
 * "Resend Notification" / "Forward" actions are available.
 */
describe('canResendOrForward', () => {
  it('is available at the HR stage to HR, hiring manager and executive roles', () => {
    expect(canResendOrForward(RequisitionStatus.PENDING_HR_APPROVAL, ApprovalRole.HR)).toBe(true);
    expect(canResendOrForward(RequisitionStatus.PENDING_HR_APPROVAL, ApprovalRole.HIRING_MANAGER)).toBe(true);
    expect(canResendOrForward(RequisitionStatus.PENDING_HR_APPROVAL, ApprovalRole.EXECUTIVE)).toBe(true);
  });

  it('is available at the executive stage the same way', () => {
    expect(canResendOrForward(RequisitionStatus.PENDING_EXECUTIVE_APPROVAL, ApprovalRole.EXECUTIVE)).toBe(true);
  });

  it('is unavailable outside an approval stage', () => {
    expect(canResendOrForward(RequisitionStatus.DRAFT, ApprovalRole.HR)).toBe(false);
    expect(canResendOrForward(RequisitionStatus.APPROVED, ApprovalRole.HR)).toBe(false);
    expect(canResendOrForward(RequisitionStatus.REJECTED, ApprovalRole.HR)).toBe(false);
  });
});
