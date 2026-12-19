'use client';

import React from 'react';
import { formatEnumValue } from '@/utils/enumLabels';
import { resolveCheckTypeStatus, CheckTypeStatus } from '@/utils/checkStatus';
import StatusCard, { StatusRowState } from '@/components/verification/StatusCard';

export interface VerificationSummary {
  applicationId: number;
  requiredCheckTypes: string[];
  enforceCheckCompletion: boolean;
  checks: Array<{
    id: number;
    referenceId: string;
    checkTypes: string;
    status: string;
    overallResult: string | null;
    resultsJson?: string | null;
  }>;
  clearCount: number;
  totalRequired: number;
  hasAdverse: boolean;
  allClear: boolean;
  noneStarted: boolean;
}

interface VerificationStatusSummaryProps {
  summary: VerificationSummary;
  onInitiateChecks?: () => void;
}

const ROW_STATE: Record<CheckTypeStatus, StatusRowState> = {
  CLEAR: 'done',
  IN_PROGRESS: 'wait',
  ADVERSE: 'blocked',
  PENDING: 'idle',
};

const ROW_STATE_LABEL: Record<CheckTypeStatus, string> = {
  CLEAR: 'Completed',
  IN_PROGRESS: 'In progress',
  ADVERSE: 'Adverse',
  PENDING: 'Not started',
};

export default function VerificationStatusSummary({ summary, onInitiateChecks }: VerificationStatusSummaryProps) {
  const { requiredCheckTypes, checks, clearCount, totalRequired, hasAdverse, allClear, noneStarted } = summary;

  if (totalRequired === 0) {
    return <p className="text-xs text-muted-foreground">No verification checks configured</p>;
  }

  const rows = requiredCheckTypes.map((checkType) => {
    const checkTypeStatus = resolveCheckTypeStatus(checkType, checks);
    return {
      key: checkType,
      label: formatEnumValue(checkType),
      state: ROW_STATE[checkTypeStatus],
      stateLabel: ROW_STATE_LABEL[checkTypeStatus],
    };
  });

  const badgeTone = allClear ? 'ok' : hasAdverse ? 'block' : 'wait';
  const badgeLabel = allClear ? 'All clear' : hasAdverse ? 'Adverse' : `${clearCount} of ${totalRequired}`;

  const footer =
    summary.enforceCheckCompletion && !allClear
      ? {
          tone: hasAdverse ? ('block' as const) : ('wait' as const),
          text: hasAdverse
            ? 'Adverse findings detected — review required before progression.'
            : noneStarted
              ? 'Verification checks must be completed before moving to Offer stage.'
              : `${totalRequired - clearCount} check${totalRequired - clearCount !== 1 ? 's' : ''} still pending — all must be clear before progression.`,
        }
      : undefined;

  return (
    <StatusCard
      icon={<span aria-hidden="true">✓</span>}
      title="Background check"
      subtitle={`${totalRequired} required check${totalRequired !== 1 ? 's' : ''} for this role${summary.enforceCheckCompletion ? ' · Enforced' : ''}`}
      badge={{ label: badgeLabel, tone: badgeTone }}
      rows={rows}
      footer={footer}
      action={
        noneStarted && onInitiateChecks ? (
          <button
            onClick={onInitiateChecks}
            className="w-full rounded-full border-2 border-cta bg-transparent py-2 text-center text-xs font-semibold uppercase tracking-wider text-cta-foreground transition-colors hover:bg-cta hover:text-cta-foreground"
          >
            Initiate Verification Checks
          </button>
        ) : undefined
      }
    />
  );
}
