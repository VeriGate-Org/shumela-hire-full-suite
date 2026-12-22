import { canResendOrForward } from '../workflowDefinition';
import { ApprovalRole, RequisitionStatus } from '@/types/workflow';

/**
 * Register #41: resend and forward never change status, so they don't fit the from/to transition
 * table `getAllowedTransitions` is built on. This is the separate rule that decides when the
 * "Resend Notification" / "Forward" actions are available.
 */
describe('canResendOrForward', () => {
  it('is available at the HR stage to HR and hiring managers, not to Executives, who are view-only', () => {
    expect(canResendOrForward(RequisitionStatus.PENDING_HR_APPROVAL, ApprovalRole.HR)).toBe(true);
    expect(canResendOrForward(RequisitionStatus.PENDING_HR_APPROVAL, ApprovalRole.HIRING_MANAGER)).toBe(true);
    expect(canResendOrForward(RequisitionStatus.PENDING_HR_APPROVAL, ApprovalRole.EXECUTIVE)).toBe(false);
  });

  it('is unavailable outside an approval stage', () => {
    expect(canResendOrForward(RequisitionStatus.DRAFT, ApprovalRole.HR)).toBe(false);
    expect(canResendOrForward(RequisitionStatus.APPROVED, ApprovalRole.HR)).toBe(false);
    expect(canResendOrForward(RequisitionStatus.REJECTED, ApprovalRole.HR)).toBe(false);
  });
});
