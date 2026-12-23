'use client';

import React, { useState } from 'react';
import Link from 'next/link';
import type { Reading } from './desk';
import {
  JOB_STAGES,
  RecruiterJob,
  RecruiterJobs,
  advertLabel,
  candidatesInPlay,
  jobHref,
  stageShare,
  targetLabel,
} from './recruiterJobs';

const FIRST_SHOWN = 10;
const HEAD = 'whitespace-nowrap border-b border-border bg-muted/40 px-3 py-2.5 text-[0.5625rem] font-extrabold uppercase tracking-[0.12em] text-muted-foreground';

function StageCell({ job, stage }: { job: RecruiterJob; stage: (typeof JOB_STAGES)[number] }) {
  const count = job.candidates[stage.key];
  return (
    <td className="px-3 py-3 align-middle" title={`${stage.label}: ${count}`}>
      <span className={`block text-right tabular-nums ${count > 0 ? 'font-bold text-foreground' : 'text-muted-foreground'}`}>
        {count}
      </span>
      <span aria-hidden="true" className="mt-1 block h-1.5 w-full min-w-12 overflow-hidden rounded-full bg-border">
        <span
          className="block h-full rounded-full bg-primary"
          style={{ width: count > 0 ? `max(4px, ${Math.round(stageShare(job.candidates, stage.key) * 100)}%)` : 0 }}
        />
      </span>
    </td>
  );
}

function JobRow({ job }: { job: RecruiterJob }) {
  const target = targetLabel(job);
  return (
    <tr className="border-b border-border last:border-b-0 hover:bg-muted/40">
      <th scope="row" className="px-5 py-3 text-left font-normal">
        <Link href={jobHref(job)} className="font-extrabold text-foreground hover:text-primary hover:underline">
          {job.jobTitle || 'Title not recorded'}
        </Link>
        <p className="mt-0.5 text-[0.6875rem] text-muted-foreground">
          {[job.department, job.grade, advertLabel(job)].filter(Boolean).join(' · ')}
        </p>
      </th>
      <td className="px-3 py-3 text-right font-extrabold tabular-nums text-foreground">{candidatesInPlay(job.candidates)}</td>
      {JOB_STAGES.map((stage) => (
        <StageCell key={stage.key} job={job} stage={stage} />
      ))}
      <td className="px-3 py-3 text-right tabular-nums text-muted-foreground">{job.candidates.ended}</td>
      <td className="whitespace-nowrap px-3 py-3 text-right tabular-nums text-foreground">
        {typeof job.daysOpen === 'number' ? job.daysOpen : <span className="text-muted-foreground">—</span>}
      </td>
      <td className="whitespace-nowrap px-5 py-3 text-right">
        {target ? (
          <>
            <span className="font-extrabold tabular-nums text-foreground">{target.figure}</span>
            <p className={`mt-0.5 text-[0.6875rem] ${target.late ? 'font-bold text-error-on-tint' : 'text-muted-foreground'}`}>
              {target.says}
            </p>
          </>
        ) : (
          <span className="text-muted-foreground">—</span>
        )}
      </td>
    </tr>
  );
}

/** Each open vacancy: who is in it and where, and whether it is late. */
export default function JobsPanel({ reading, mine }: { reading: Reading<RecruiterJobs>; mine: boolean }) {
  const [all, setAll] = useState(false);
  const title = mine ? 'Your open jobs' : 'Open jobs';
  const jobs = reading?.jobs ?? [];
  const message = reading === undefined ? 'Loading…'
    : reading === null ? 'The job list could not be loaded.'
      : jobs.length === 0 ? (mine ? 'You have no open jobs.' : 'There are no open jobs.') : null;

  return (
    <section aria-label={title} className="enterprise-card min-w-0">
      <div className="flex flex-wrap items-baseline justify-between gap-3 border-b border-border px-5 py-4">
        <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">
          {title}{jobs.length > 0 && ` (${jobs.length})`}
        </h2>
        {jobs.length > 0 && <span className="text-xs text-muted-foreground">Furthest past target first</span>}
      </div>
      {message ? (
        <p className="px-5 py-5 text-sm text-muted-foreground">{message}</p>
      ) : (
        <div className="overflow-x-auto">
          <table className="w-full min-w-[960px] border-collapse text-[0.8125rem]">
            <thead>
              <tr>
                <th scope="col" className={`${HEAD} pl-5 text-left`}>Job</th>
                <th scope="col" className={`${HEAD} text-right`}>In play</th>
                {JOB_STAGES.map((stage) => (
                  <th key={stage.key} scope="col" className={`${HEAD} text-right`}>{stage.label}</th>
                ))}
                <th scope="col" className={`${HEAD} text-right`} title="Rejected, withdrawn or declined the offer">Ended</th>
                <th scope="col" className={`${HEAD} text-right`} title="Calendar days since approval">Days open</th>
                <th scope="col" className={`${HEAD} pr-5 text-right`} title="Working days since approval, against the target">
                  Time to hire
                </th>
              </tr>
            </thead>
            <tbody>
              {(all ? jobs : jobs.slice(0, FIRST_SHOWN)).map((job) => (
                <JobRow key={job.requisitionId ?? job.postingId} job={job} />
              ))}
            </tbody>
          </table>
        </div>
      )}
      {jobs.length > FIRST_SHOWN && (
        <div className="border-t border-border px-5 py-3">
          <button type="button" onClick={() => setAll(!all)} className="text-xs font-semibold text-primary hover:underline">
            {all ? `Show the first ${FIRST_SHOWN}` : `Show all ${jobs.length} jobs`}
          </button>
        </div>
      )}
    </section>
  );
}
