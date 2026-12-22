import { isPendingApprovalsResult, KIND_LABEL, daysLabel, daysWaiting, recordHref } from '@/components/approvals/queue';
import type { PendingApproval, PendingApprovalsResult } from '@/components/approvals/queue';
import { derive, useReading } from './desk';
import type { ListRow, Reading } from './desk';

function row(item: PendingApproval, detail?: string): ListRow {
  return {
    id: `${item.kind}-${item.id}`,
    primary: item.title || `Untitled ${(KIND_LABEL[item.kind] ?? 'item').toLowerCase()}`,
    secondary: [detail, item.waitingSince ? `waiting ${daysLabel(daysWaiting(item.waitingSince)).toLowerCase()}` : undefined]
      .filter(Boolean)
      .join(' · '),
    badge: KIND_LABEL[item.kind],
    href: recordHref(item),
  };
}

/**
 * The Approvals page's own figures, so the dashboard and that page cannot disagree.
 *
 * <p>When the server could not read one of its sources the list may be short, so the count is
 * reported as unavailable rather than as a smaller number.
 */
export function useApprovals(): { waiting: Reading<ListRow[]>; waitingCount: Reading<number>; raised: Reading<ListRow[]> } {
  const result = useReading<PendingApprovalsResult>('/api/approvals/pending', (body) =>
    isPendingApprovalsResult(body) ? body : null);
  const failed = (body: PendingApprovalsResult, raised: boolean) =>
    Object.keys(body.unavailableSources ?? {}).some((source) => source.startsWith('raisedByYou') === raised);
  return {
    waiting: derive(result, (body) => body.items.map((item) => row(item, item.raisedBy ? `raised by ${item.raisedBy}` : item.subtitle))),
    waitingCount: result && result.items.length === 0 && failed(result, false) ? null : derive(result, (body) => body.items.length),
    raised: result && !result.raisedByYou?.length && failed(result, true)
      ? null
      : derive(result, (body) => (body.raisedByYou ?? []).map((item) => row(item, item.waitingOn ? `with ${item.waitingOn}` : item.subtitle))),
  };
}
