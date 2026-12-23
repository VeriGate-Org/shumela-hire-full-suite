/** Derivations for the recruiter dashboard's job list and time-to-hire figures. */

export type TimeToHire = 'ON_TARGET' | 'TARGET_MET' | 'OVERDUE' | 'CLOSED_LATE' | 'NO_TARGET';

export interface JobCandidates {
  toScreen: number;
  screening: number;
  interview: number;
  offer: number;
  hired: number;
  /** Rejected, withdrawn or declined the offer. */
  ended: number;
}

export interface RecruiterJob {
  requisitionId?: string | null;
  postingId?: string | null;
  jobTitle?: string | null;
  department?: string | null;
  grade?: string | null;
  advert: 'OPEN' | 'CLOSED' | 'NOT_ADVERTISED';
  closesAt?: string | null;
  daysOpen?: number | null;
  workingDaysElapsed?: number | null;
  targetWorkingDays?: number | null;
  timeToHire?: TimeToHire | null;
  candidates: JobCandidates;
}

/** As `GET /api/analytics/recruiter-jobs` returns it. */
export interface RecruiterJobs {
  jobs: RecruiterJob[];
  timeToHire: Record<TimeToHire, number>;
}

/** An error body is an object too, so the shape is checked before anything is drawn from it. */
export function isRecruiterJobs(value: any): value is RecruiterJobs {
  return Array.isArray(value?.jobs) && typeof value?.timeToHire === 'object' && value.timeToHire !== null;
}

export const JOB_STAGES: { key: Exclude<keyof JobCandidates, 'ended'>; label: string }[] = [
  { key: 'toScreen', label: 'To screen' },
  { key: 'screening', label: 'Screening' },
  { key: 'interview', label: 'Interview' },
  { key: 'offer', label: 'Offer' },
  { key: 'hired', label: 'Hired' },
];

/**
 * How full a stage's bar is, against the busiest stage of the same job.
 *
 * <p>Ended candidates are left out: on a popular job they outnumber everyone still in play, and a
 * scale that included them would flatten every other bar to nothing.
 */
export function stageShare(candidates: JobCandidates, key: (typeof JOB_STAGES)[number]['key']): number {
  const busiest = Math.max(...JOB_STAGES.map((stage) => candidates[stage.key]));
  return busiest > 0 ? candidates[key] / busiest : 0;
}

/** Still being considered: neither hired nor ended. */
export const candidatesInPlay = ({ toScreen, screening, interview, offer }: JobCandidates): number =>
  toScreen + screening + interview + offer;

const days = (count: number) => `${count} working ${count === 1 ? 'day' : 'days'}`;

/** The time to hire in words, so that being late is never told by colour alone. */
export function targetLabel(job: RecruiterJob): { figure: string; says: string; late: boolean } | null {
  const { workingDaysElapsed: elapsed, targetWorkingDays: target } = job;
  if (typeof elapsed !== 'number') return null;
  if (typeof target !== 'number') return { figure: `${elapsed}`, says: 'No target set', late: false };
  const left = target - elapsed;
  return {
    figure: `${elapsed} / ${target}`,
    says: left < 0 ? `${days(-left)} over` : left === 0 ? 'Due today' : `${days(left)} left`,
    late: left < 0,
  };
}

export function advertLabel(job: RecruiterJob): string {
  if (job.advert === 'NOT_ADVERTISED') return 'Not advertised';
  if (job.advert === 'CLOSED') return 'Advert closed';
  const closes = job.closesAt ? new Date(job.closesAt) : null;
  if (!closes || Number.isNaN(closes.getTime())) return 'Advert open';
  return `Closes ${closes.toLocaleDateString('en-ZA', { day: 'numeric', month: 'short' })}`;
}

export const jobHref = (job: RecruiterJob): string =>
  job.requisitionId ? `/requisitions/${job.requisitionId}` : `/job-postings/${job.postingId}`;
