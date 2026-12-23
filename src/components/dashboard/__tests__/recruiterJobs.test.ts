import { RecruiterJob, advertLabel, candidatesInPlay, isRecruiterJobs, jobHref, stageShare, targetLabel } from '../recruiterJobs';

const job = (over: Partial<RecruiterJob> = {}): RecruiterJob => ({
  requisitionId: 'r1', postingId: 'p1', advert: 'OPEN', workingDaysElapsed: 39, targetWorkingDays: 45,
  candidates: { toScreen: 4, screening: 2, interview: 1, offer: 0, hired: 0, ended: 337 }, ...over,
});

describe('recruiter job list', () => {
  it('scales the bars to the candidates still in play, so 337 rejections do not flatten them', () => {
    expect(stageShare(job().candidates, 'toScreen')).toBe(1);
    expect(stageShare(job().candidates, 'screening')).toBe(0.5);
    expect(candidatesInPlay({ ...job().candidates, hired: 2 })).toBe(7);
  });

  it('draws nothing rather than dividing by zero when nobody is in play', () => {
    const empty = { toScreen: 0, screening: 0, interview: 0, offer: 0, hired: 0, ended: 3 };
    expect(stageShare(empty, 'offer')).toBe(0);
  });

  it('says in words how a job stands against its target', () => {
    expect(targetLabel(job())).toEqual({ figure: '39 / 45', says: '6 working days left', late: false });
    expect(targetLabel(job({ workingDaysElapsed: 45 }))?.says).toBe('Due today');
    expect(targetLabel(job({ workingDaysElapsed: 46 }))).toEqual({ figure: '46 / 45', says: '1 working day over', late: true });
    expect(targetLabel(job({ targetWorkingDays: null }))?.says).toBe('No target set');
    expect(targetLabel(job({ workingDaysElapsed: null }))).toBeNull();
  });

  it('says whether it is advertised, and until when', () => {
    expect(advertLabel(job({ closesAt: '2026-12-28T12:00:00' }))).toMatch(/^Closes .*28/);
    expect(advertLabel(job())).toBe('Advert open');
    expect(advertLabel(job({ advert: 'CLOSED' }))).toBe('Advert closed');
    expect(advertLabel(job({ advert: 'NOT_ADVERTISED' }))).toBe('Not advertised');
  });

  it('opens the requisition, or the advert when there is none', () => {
    expect(jobHref(job())).toBe('/requisitions/r1');
    expect(jobHref(job({ requisitionId: null }))).toBe('/job-postings/p1');
  });

  it('refuses an error body', () => {
    expect(isRecruiterJobs({ error: 'Forbidden' })).toBe(false);
    expect(isRecruiterJobs({ jobs: [], timeToHire: {} })).toBe(true);
  });
});
