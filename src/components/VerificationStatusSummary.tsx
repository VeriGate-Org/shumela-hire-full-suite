'use client';

import React, { useEffect, useState } from 'react';
import Link from 'next/link';
import { formatEnumValue } from '@/utils/enumLabels';
import { resolveCheckTypeStatus, CheckTypeStatus } from '@/utils/checkStatus';
import StatusCard, { StatusRowState } from '@/components/verification/StatusCard';
import { consentRequestService, ConsentRequest } from '@/services/consentRequestService';
import { verificationReportService } from '@/services/verificationReportService';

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
  candidateName?: string;
  candidateEmail?: string;
  onChecksUpdated?: () => void;
  readOnly?: boolean;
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

// A check can only be cancelled in these statuses — mirrors BackgroundCheck.canBeCancelled() on
// the backend, so the button is never offered somewhere the server would refuse it anyway.
const CANCELLABLE_STATUSES = ['INITIATED', 'PENDING_CONSENT', 'IN_PROGRESS'];
const DOWNLOADABLE_STATUSES = ['COMPLETED', 'PARTIAL_RESULTS'];

/*
 * At rest these sit on the page, not on gold — so the ink is --cta-on-surface (navy in light mode,
 * gold in dark), not --cta-foreground, which is the ink for sitting ON the gold and only becomes
 * correct once :hover paints the fill. Using the on-gold token at rest made them invisible in dark
 * mode: navy text on a navy card, reading as an empty outline. `.btn-primary` in globals.css has
 * carried a comment saying precisely this the whole time; these hand-rolled copies did not follow
 * it. The ghost variant below is the same mistake one step further on — its hover changes only the
 * border, so there is never a fill and the on-gold ink was wrong in both states.
 */
const PRIMARY_ACTION_CLASS =
  'w-full rounded-full border-2 border-cta bg-transparent py-2 text-center text-xs font-semibold uppercase tracking-wider text-cta-on-surface transition-colors hover:bg-cta hover:text-cta-foreground disabled:opacity-50';
const GHOST_ACTION_CLASS =
  'block w-full rounded-full border-2 border-dashed border-muted-foreground bg-transparent py-2 text-center text-xs font-semibold uppercase tracking-wider text-muted-foreground transition-colors hover:border-cta hover:text-cta-on-surface disabled:opacity-50';
const DOWNLOAD_ACTION_CLASS =
  'w-full rounded-full border border-border bg-transparent py-2 text-center text-xs font-semibold uppercase tracking-wider text-muted-foreground transition-colors hover:bg-muted disabled:opacity-50';
const DANGER_ACTION_CLASS =
  'w-full rounded-full border-2 border-dashed border-red-500 bg-transparent py-2 text-center text-xs font-semibold uppercase tracking-wider text-red-600 transition-colors hover:bg-red-50 disabled:opacity-50';

export default function VerificationStatusSummary({
  summary,
  candidateName,
  candidateEmail,
  onChecksUpdated,
  readOnly = false,
}: VerificationStatusSummaryProps) {
  const { requiredCheckTypes, checks, clearCount, totalRequired, hasAdverse, allClear, noneStarted } = summary;

  const [consents, setConsents] = useState<ConsentRequest[] | null>(null);
  const [consentLoading, setConsentLoading] = useState(false);
  const [actionLoading, setActionLoading] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);

  // Only fetched while nothing has run yet — this is the one state where the gate actually
  // matters. Once a check exists, whether consent was signed is already a settled fact on it.
  useEffect(() => {
    if (readOnly || !noneStarted || totalRequired === 0) return;
    let cancelled = false;
    setConsentLoading(true);
    consentRequestService
      .getConsentsForApplication(String(summary.applicationId))
      .then((list) => { if (!cancelled) setConsents(list); })
      .catch(() => { if (!cancelled) setConsents([]); })
      .finally(() => { if (!cancelled) setConsentLoading(false); });
    return () => { cancelled = true; };
  }, [readOnly, noneStarted, totalRequired, summary.applicationId]);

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

  const latestBackgroundConsent = consents?.find((c) => c.consentType === 'DOTS_BACKGROUND_CHECK');
  const consentSigned = latestBackgroundConsent?.status === 'SIGNED' || latestBackgroundConsent?.status === 'MANUALLY_COMPLETED';

  const cancellableCheck = checks.find((c) => CANCELLABLE_STATUSES.includes(c.status));
  const downloadableCheck = checks.find((c) => DOWNLOADABLE_STATUSES.includes(c.status));

  const runAction = async (key: string, fn: () => Promise<void>) => {
    setActionLoading(key);
    setActionError(null);
    try {
      await fn();
      onChecksUpdated?.();
    } catch (err) {
      setActionError(err instanceof Error ? err.message : 'That action could not be completed.');
    } finally {
      setActionLoading(null);
    }
  };

  const handleInitiate = () =>
    runAction('initiate', () =>
      verificationReportService.initiateChecks(summary.applicationId, {
        candidateName,
        candidateEmail,
        checkTypes: requiredCheckTypes,
      }),
    );

  const handleCancel = (referenceId: string) =>
    runAction('cancel', () => verificationReportService.cancelCheck(referenceId));

  const handleDownload = (referenceId: string) =>
    runAction('download', () => verificationReportService.downloadReport(referenceId));

  let action: React.ReactNode;
  if (!readOnly) {
    if (noneStarted) {
      if (!consentLoading && consents !== null) {
        action = consentSigned ? (
          <button onClick={handleInitiate} disabled={actionLoading !== null} className={PRIMARY_ACTION_CLASS}>
            {actionLoading === 'initiate' ? 'Initiating...' : 'Initiate Checks'}
          </button>
        ) : (
          <Link href={`/applications/${summary.applicationId}`} className={GHOST_ACTION_CLASS}>
            Manage Consent to Proceed
          </Link>
        );
      }
    } else if (cancellableCheck) {
      action = (
        <button
          onClick={() => handleCancel(cancellableCheck.referenceId)}
          disabled={actionLoading !== null}
          className={DANGER_ACTION_CLASS}
        >
          {actionLoading === 'cancel' ? 'Cancelling...' : 'Cancel'}
        </button>
      );
    } else if (downloadableCheck) {
      action = (
        <button
          onClick={() => handleDownload(downloadableCheck.referenceId)}
          disabled={actionLoading !== null}
          className={DOWNLOAD_ACTION_CLASS}
        >
          {actionLoading === 'download' ? 'Preparing...' : 'Download Report'}
        </button>
      );
    }
  }

  return (
    <div className="space-y-2">
      <StatusCard
        icon={<img src="/icons/dots-africa-logo.png" alt="Dots Africa" className="h-full w-full object-cover" />}
        iconIsBrandMark
        title="Background check"
        subtitle={`${totalRequired} required check${totalRequired !== 1 ? 's' : ''} for this role${summary.enforceCheckCompletion ? ' · Enforced' : ''}`}
        meta="Powered by Dots Africa (NCR: NCRCB38)"
        badge={{ label: badgeLabel, tone: badgeTone }}
        rows={rows}
        footer={footer}
        action={action}
      />
      {actionError && <p className="text-xs text-red-600">{actionError}</p>}
    </div>
  );
}
