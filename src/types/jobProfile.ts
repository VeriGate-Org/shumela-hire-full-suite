export type JobProfileStatus = 'ACTIVE' | 'ARCHIVED';

export interface KpaSection {
  category: string;
  subheading: string | null;
  objectives: string[];
  sortOrder?: number;
}

export type EssentialOrDesirable = 'ESSENTIAL' | 'DESIRABLE';
export type EssentialOrImportant = 'ESSENTIAL' | 'IMPORTANT';

export type RequirementCategory =
  | 'FORMAL_QUALIFICATION'
  | 'PROFESSIONAL_BODY_REGISTRATION'
  | 'WORK_EXPERIENCE'
  | 'JOB_RELATED_KNOWLEDGE'
  | 'JOB_RELATED_SKILLS';

export interface RequirementRow {
  category: RequirementCategory;
  text: string;
  rating: EssentialOrDesirable;
  sortOrder?: number;
}

export interface CompetencyRating {
  competencyName: string;
  rating: EssentialOrImportant;
}

export const UCF_COMPETENCIES: string[] = [
  'Deciding and Initiating Action',
  'Leading & Supervising',
  'Adhering to Principles & Values',
  'Relating & Networking',
  'Writing and Reporting',
  'Analysing',
  'Planning and Organising',
  'Delivering Results and Meeting Customer Expectations',
  'Presenting and Communicating Information',
  'Learning and Researching',
  'Following Instructions and Procedures',
  'Achieving Goals and Objectives',
];

export const REQUIREMENT_CATEGORY_LABELS: Record<RequirementCategory, string> = {
  FORMAL_QUALIFICATION: 'Formal Qualification/Degree',
  PROFESSIONAL_BODY_REGISTRATION: 'Registration with a Professional Body',
  WORK_EXPERIENCE: 'Work Experience',
  JOB_RELATED_KNOWLEDGE: 'Job-Related Knowledge',
  JOB_RELATED_SKILLS: 'Job-Related Skills',
};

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
  basicRequirements?: RequirementRow[];
  ucfCompetencyProfile?: CompetencyRating[];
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
  basicRequirements?: RequirementRow[];
  ucfCompetencyProfile?: CompetencyRating[];
}

export interface JobProfileFilters {
  search?: string;
  status?: JobProfileStatus;
}
