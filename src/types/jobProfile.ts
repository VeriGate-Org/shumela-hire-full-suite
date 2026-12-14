export type JobProfileStatus = 'ACTIVE' | 'ARCHIVED';

export interface JobProfile {
  id: string;
  title: string;
  department: string;
  currentVersionNumber: number;
  status: JobProfileStatus;
  ownerUserId?: string;
  createdBy: string;
  createdAt: string;
  updatedAt: string;
}

export interface JobProfileVersion {
  id: string;
  jobProfileId: string;
  versionNumber: number;
  title: string;
  department: string;
  description: string;
  requirements: string;
  responsibilities: string;
  qualifications: string;
  changedByUserId?: string;
  changedByName?: string;
  changeReason?: string;
  createdAt: string;
}

export interface JobProfileWithCurrentVersion {
  profile: JobProfile;
  currentVersion: JobProfileVersion;
}

export interface JobProfileContent {
  title: string;
  department: string;
  description: string;
  requirements: string;
  responsibilities: string;
  qualifications: string;
}

export interface JobProfileFilters {
  search?: string;
  status?: JobProfileStatus;
}
