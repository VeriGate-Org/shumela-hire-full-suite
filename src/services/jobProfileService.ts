import { apiFetch } from '@/lib/api-fetch';
import {
  JobProfile,
  JobProfileVersion,
  JobProfileWithCurrentVersion,
  JobProfileContent,
  JobProfileFilters,
} from '../types/jobProfile';

/**
 * Job Profile Library service.
 *
 * Archive/reactivate call the backend's two dedicated endpoints directly rather than faking it
 * through an update-with-flag call — unlike job templates, this backend has real POST /archive
 * and POST /reactivate endpoints.
 */
export class JobProfileService {
  async createProfile(content: JobProfileContent): Promise<JobProfile> {
    const response = await apiFetch('/api/job-profiles', {
      method: 'POST',
      body: JSON.stringify(content),
    });
    if (!response.ok) throw new Error('Failed to create job profile');
    return response.json();
  }

  async getAllProfiles(filters?: JobProfileFilters): Promise<JobProfile[]> {
    const params = new URLSearchParams();
    if (filters?.status) params.set('status', filters.status);
    const query = params.toString();
    const response = await apiFetch(`/api/job-profiles${query ? `?${query}` : ''}`);
    if (!response.ok) return [];
    const result: JobProfile[] = await response.json();

    // No backend search param — filter the already-fetched list client-side.
    if (filters?.search) {
      const term = filters.search.toLowerCase();
      return result.filter(
        (p) => p.title.toLowerCase().includes(term) || p.department.toLowerCase().includes(term)
      );
    }
    return result;
  }

  async getProfile(id: string): Promise<JobProfileWithCurrentVersion | null> {
    const response = await apiFetch(`/api/job-profiles/${id}`);
    if (!response.ok) return null;
    return response.json();
  }

  async updateProfile(
    id: string,
    content: JobProfileContent,
    changeReason?: string
  ): Promise<JobProfile | null> {
    const response = await apiFetch(`/api/job-profiles/${id}`, {
      method: 'PUT',
      body: JSON.stringify({ content, changeReason }),
    });
    if (!response.ok) return null;
    return response.json();
  }

  async getVersionHistory(id: string): Promise<JobProfileVersion[]> {
    const response = await apiFetch(`/api/job-profiles/${id}/versions`);
    if (!response.ok) {
      throw new Error(
        response.status === 403
          ? "Your role does not have permission to view this profile's version history."
          : `Failed to fetch version history (HTTP ${response.status}).`
      );
    }
    return response.json();
  }

  async getVersion(id: string, versionNumber: number): Promise<JobProfileVersion | null> {
    const response = await apiFetch(`/api/job-profiles/${id}/versions/${versionNumber}`);
    if (!response.ok) return null;
    return response.json();
  }

  async archiveProfile(id: string): Promise<JobProfile> {
    const response = await apiFetch(`/api/job-profiles/${id}/archive`, { method: 'POST' });
    if (!response.ok) throw new Error('Failed to archive job profile');
    return response.json();
  }

  async reactivateProfile(id: string): Promise<JobProfile> {
    const response = await apiFetch(`/api/job-profiles/${id}/reactivate`, { method: 'POST' });
    if (!response.ok) throw new Error('Failed to reactivate job profile');
    return response.json();
  }
}

export const jobProfileService = new JobProfileService();
