import {
  canResendOrForward,
  getAllowedTransitions,
  isHrStageAssignedElsewhere,
} from '@/services/workflowDefinition';
import { ApprovalRole, RequisitionStatus, WorkflowAction } from '@/types/workflow';

describe('isHrStageAssignedElsewhere', () => {
  it('shuts out an HR Manager when the HR stage is assigned to someone else', () => {
    expect(isHrStageAssignedElsewhere(
      RequisitionStatus.PENDING_HR_APPROVAL, ApprovalRole.HR, 'hr-1', 'hr-2')).toBe(true);
    expect(isHrStageAssignedElsewhere(
      RequisitionStatus.PENDING_HR_AND_EXECUTIVE_APPROVAL, ApprovalRole.HR, 'hr-1', 'hr-2')).toBe(true);
  });

  it('lets the assigned HR Manager decide', () => {
    expect(isHrStageAssignedElsewhere(
      RequisitionStatus.PENDING_HR_APPROVAL, ApprovalRole.HR, 'hr-1', 'hr-1')).toBe(false);
  });

  it('leaves an unassigned requisition open to every HR Manager', () => {
    expect(isHrStageAssignedElsewhere(
      RequisitionStatus.PENDING_HR_APPROVAL, ApprovalRole.HR, null, 'hr-2')).toBe(false);
  });

  it('does not restrict other roles or other stages', () => {
    expect(isHrStageAssignedElsewhere(
      RequisitionStatus.PENDING_HR_APPROVAL, ApprovalRole.RECRUITER, 'hr-1', 'rec-1')).toBe(false);
    expect(isHrStageAssignedElsewhere(
      RequisitionStatus.PENDING_EXECUTIVE_APPROVAL, ApprovalRole.HR, 'hr-1', 'hr-2')).toBe(false);
  });
});

describe('recruiter actions on a requisition', () => {
  it('can submit a draft', () => {
    expect(getAllowedTransitions(RequisitionStatus.DRAFT, ApprovalRole.RECRUITER)
      .map((t) => t.action)).toContain(WorkflowAction.SUBMIT);
  });

  it('can forward a pending stage for cover, but never approve it', () => {
    expect(canResendOrForward(RequisitionStatus.PENDING_HR_APPROVAL, ApprovalRole.RECRUITER)).toBe(true);
    expect(getAllowedTransitions(RequisitionStatus.PENDING_HR_APPROVAL, ApprovalRole.RECRUITER)).toEqual([]);
  });
});
