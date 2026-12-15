export type JobProfileStatus = 'ACTIVE' | 'ARCHIVED';

export interface KpaSection {
  category: string;
  subheading: string | null;
  objectives: string[];
  sortOrder?: number;
}

export interface JobProfile {
  id: string;
  title: string;
  department: string;
  /** Denormalized from the current version, same as title/department, for the library list's badge. */
  jobGrade?: string;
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
  reportingTo?: string;
  division?: string;
  managesOthers?: boolean;
  occupationalLevel?: string;
  jobFamily?: string;
  jobGrade?: string;
  levelOfWork?: string;
  criticalCoreScarceRole?: string;
  jobAnalyst?: string;
  subjectMatterExperts?: string;
  assessmentBatteryAndNorm?: string;
  keyPerformanceAreas?: KpaSection[];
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
  reportingTo?: string;
  division?: string;
  managesOthers?: boolean;
  occupationalLevel?: string;
  jobFamily?: string;
  jobGrade?: string;
  levelOfWork?: string;
  criticalCoreScarceRole?: string;
  jobAnalyst?: string;
  subjectMatterExperts?: string;
  assessmentBatteryAndNorm?: string;
  keyPerformanceAreas?: KpaSection[];
}

export interface JobProfileFilters {
  search?: string;
  status?: JobProfileStatus;
}
