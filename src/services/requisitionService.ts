import { EligibleApprover, RequisitionData, RequisitionStatus, TimeToHireKpiSummary } from '../types/workflow';
import { apiFetch, refusalMessage } from '@/lib/api-fetch';

/**
 * Requisition Service
 * Handles business logic for requisition management
 */
export 
/**
 * The rows out of a list response, whatever shape it arrives in.
 *
 * <p>GET /api/requisitions returns a Spring `Page` — `{ content: [...] }` — but this service only
 * looked for `result.data`, so it fell through to returning the page object itself while its
 * signature promised an array. Nothing failed until something called `.map` on it, which is what
 * threw on /job-templates?view=generate.
 *
 * <p>auditLogService, candidateService and departmentService already read `content` first; this
 * one did not.
 */
function asList<T>(result: unknown): T[] {
  if (Array.isArray(result)) return result as T[];
  const body = result as { content?: T[]; data?: T[] } | null;
  return body?.content ?? body?.data ?? [];
}

class RequisitionService {
  async createRequisition(
    requisitionData: {
      jobTitle: string;
      department: string;
      location: string;
      employmentType: string;
      salaryMin?: number;
      salaryMax?: number;
      description: string;
    },
    createdBy: string
  ): Promise<RequisitionData> {
    const response = await apiFetch('/api/requisitions', {
      method: 'POST',
      body: JSON.stringify({ ...requisitionData, createdBy }),
    });
    if (!response.ok) throw new Error('Failed to create requisition');
    const result = await response.json();
    return result.data || result;
  }

  async getRequisition(id: string): Promise<RequisitionData | null> {
    const response = await apiFetch(`/api/requisitions/${id}`);
    if (!response.ok) return null;
    const result = await response.json();
    return result.data || result;
  }

  async getAllRequisitions(): Promise<RequisitionData[]> {
    const response = await apiFetch('/api/requisitions');
    if (!response.ok) return [];
    const result = await response.json();
    return asList(result);
  }

  async getRequisitionsByStatus(status: RequisitionStatus): Promise<RequisitionData[]> {
    const response = await apiFetch(`/api/requisitions?status=${status}`);
    if (!response.ok) return [];
    const result = await response.json();
    return asList(result);
  }

  async getPendingRequisitionsForRole(role: string): Promise<RequisitionData[]> {
    const response = await apiFetch(`/api/requisitions?role=${role}`);
    if (!response.ok) return [];
    const result = await response.json();
    return asList(result);
  }

  /**
   * Throws rather than returning null on failure — a caller needs the real reason (e.g. the
   * backend's "can only be edited while in DRAFT status" refusal), not a generic failure state.
   */
  async updateRequisition(
    id: string,
    updates: Partial<RequisitionData>
  ): Promise<RequisitionData> {
    const response = await apiFetch(`/api/requisitions/${id}`, {
      method: 'PUT',
      body: JSON.stringify(updates),
    });
    if (!response.ok) {
      throw new Error(await refusalMessage(response));
    }
    const result = await response.json();
    return result.data || result;
  }

  async deleteRequisition(id: string): Promise<boolean> {
    const response = await apiFetch(`/api/requisitions/${id}`, { method: 'DELETE' });
    return response.ok;
  }

  /** Re-send the pending-approval notification without changing the requisition's status. */
  async resendApprovalNotification(id: string): Promise<RequisitionData> {
    const response = await apiFetch(`/api/requisitions/${id}/resend`, { method: 'POST' });
    if (!response.ok) throw new Error(await refusalMessage(response));
    const result = await response.json();
    return result.data || result;
  }

  /** Users holding the role the requisition's current pending stage requires. */
  async getEligibleApprovers(id: string): Promise<EligibleApprover[]> {
    const response = await apiFetch(`/api/requisitions/${id}/eligible-approvers`);
    if (!response.ok) return [];
    return await response.json();
  }

  /** Reassign the requisition's current pending stage to a specific approver. */
  async forwardApproval(id: string, newApproverId: string, comment?: string): Promise<RequisitionData> {
    const response = await apiFetch(`/api/requisitions/${id}/forward`, {
      method: 'POST',
      body: JSON.stringify({ newApproverId, comment }),
    });
    if (!response.ok) throw new Error(await refusalMessage(response));
    const result = await response.json();
    return result.data || result;
  }

  /** Mark every position raised from this requisition as filled — register #40. */
  async markFilled(id: string): Promise<RequisitionData> {
    const response = await apiFetch(`/api/requisitions/${id}/mark-filled`, { method: 'POST' });
    if (!response.ok) throw new Error(await refusalMessage(response));
    const result = await response.json();
    return result.data || result;
  }

  /** Behavioural competencies on the linked job profile but missing from this requisition —
   *  warning-level only, register #45. Empty array (not a throw) if there's nothing to flag. */
  async getCompetencyCheck(id: string): Promise<string[]> {
    const response = await apiFetch(`/api/requisitions/${id}/competency-check`);
    if (!response.ok) return [];
    return await response.json();
  }

  /** The four-bucket time-to-hire dashboard — register #40. */
  async getKpiSummary(mine = false): Promise<TimeToHireKpiSummary> {
    const response = await apiFetch(`/api/requisitions/kpi-summary${mine ? '?mine=true' : ''}`);
    if (!response.ok) throw new Error(await refusalMessage(response));
    return await response.json();
  }
}

// Export singleton instance
export const requisitionService = new RequisitionService();
