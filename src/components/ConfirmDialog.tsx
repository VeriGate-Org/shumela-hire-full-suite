'use client';

import { useEffect, useRef, useState } from 'react';
import { ExclamationTriangleIcon } from '@heroicons/react/24/outline';

/**
 * Register #126: this dialog had no way to capture a reason, and that absence is the whole
 * register.
 *
 * <p>Eight destructive call sites each needed "confirm, and say why". With nowhere to put the
 * second half, five of them invented their own answer: offer reject and shortlist removal sent a
 * hardcoded sentence and skipped the confirmation entirely, interview cancel defaulted a blank box
 * to the literal `'Cancelled'`, and the job-posting detail page reached for `window.prompt`. A
 * fabricated reason is worse than an empty one — it is persisted, exported to the audit trail, and
 * in two cases emailed onward, reading as a decision somebody recorded when nobody did.
 *
 * <p>So the reason lives here, once, rather than being re-improvised per screen. `reasonLabel`
 * turns the field on; `reasonRequired` is what actually holds the line, because an optional reason
 * on a terminal action is how the blank-defaulting started.
 */
interface ConfirmDialogProps {
  open: boolean;
  title: string;
  message: string;
  confirmLabel?: string;
  cancelLabel?: string;
  variant?: 'danger' | 'warning' | 'default';
  /** Presence of a label turns the reason field on. Omit it and the dialog renders exactly as before. */
  reasonLabel?: string;
  /** Holds confirm disabled until the reason is non-blank. */
  reasonRequired?: boolean;
  reasonPlaceholder?: string;
  /**
   * Receives the trimmed reason, or `undefined` when no reason field is shown.
   *
   * <p>Callers predating register #126 declare `() => void` and simply ignore the argument, which
   * is why this widened rather than becoming a second component.
   */
  onConfirm: (reason?: string) => void;
  onCancel: () => void;
}

export default function ConfirmDialog({
  open,
  title,
  message,
  confirmLabel = 'Confirm',
  cancelLabel = 'Cancel',
  variant = 'default',
  reasonLabel,
  reasonRequired = false,
  reasonPlaceholder,
  onConfirm,
  onCancel,
}: ConfirmDialogProps) {
  const cancelRef = useRef<HTMLButtonElement>(null);
  const reasonRef = useRef<HTMLTextAreaElement>(null);
  const [reason, setReason] = useState('');

  const wantsReason = reasonLabel !== undefined;
  const trimmed = reason.trim();
  const blocked = wantsReason && reasonRequired && trimmed === '';

  // Each opening starts clean. The same dialog instance serves every row on a list page, so a
  // reason left behind by the last confirmation would otherwise be submitted against the next one.
  useEffect(() => {
    if (open) {
      setReason('');
    }
  }, [open]);

  useEffect(() => {
    if (open) {
      // Focus the field they have to fill when there is one; confirm is disabled until they do,
      // so this costs none of the safety that focusing cancel buys on a plain danger dialog.
      if (wantsReason) {
        reasonRef.current?.focus();
      } else {
        cancelRef.current?.focus();
      }
    }
  }, [open, wantsReason]);

  useEffect(() => {
    if (!open) return;
    const handleKey = (e: KeyboardEvent) => {
      if (e.key === 'Escape') onCancel();
    };
    document.addEventListener('keydown', handleKey);
    return () => document.removeEventListener('keydown', handleKey);
  }, [open, onCancel]);

  if (!open) return null;

  const confirmColors =
    variant === 'danger'
      ? 'bg-red-600 hover:bg-red-700 text-white'
      : variant === 'warning'
        ? 'bg-yellow-600 hover:bg-yellow-700 text-white'
        : 'bg-cta hover:bg-cta/90 text-cta-foreground';

  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/50">
      <div
        className="mx-4 w-full max-w-md rounded-card border border-gray-200 bg-white p-6 shadow-lg dark:border-gray-700 dark:bg-gray-800"
        role="dialog"
        aria-modal="true"
        aria-labelledby="confirm-dialog-title"
      >
        <div className="flex items-start space-x-3">
          {variant === 'danger' && (
            <div className="flex-shrink-0 mt-0.5">
              <ExclamationTriangleIcon className="w-5 h-5 text-red-500" />
            </div>
          )}
          <div className="flex-1">
            <h3 id="confirm-dialog-title" className="text-lg font-medium text-foreground">
              {title}
            </h3>
            <p className="mt-2 text-sm text-muted-foreground">{message}</p>
          </div>
        </div>
        {wantsReason && (
          <div className="mt-4">
            <label
              htmlFor="confirm-dialog-reason"
              className="block text-sm font-medium text-foreground"
            >
              {reasonLabel}
              {reasonRequired && <span className="ml-1 text-red-500">*</span>}
            </label>
            <textarea
              id="confirm-dialog-reason"
              ref={reasonRef}
              value={reason}
              onChange={(e) => setReason(e.target.value)}
              rows={3}
              required={reasonRequired}
              aria-required={reasonRequired}
              placeholder={reasonPlaceholder}
              className="mt-1.5 w-full rounded-control border border-border bg-card px-3 py-2 text-sm text-foreground outline-none transition-colors focus:border-primary focus:ring-2 focus:ring-primary/20"
            />
          </div>
        )}
        <div className="mt-6 flex justify-end space-x-3">
          <button
            ref={cancelRef}
            onClick={onCancel}
            className="px-4 py-2 text-sm font-medium text-foreground border border-border rounded-full hover:bg-accent"
          >
            {cancelLabel}
          </button>
          <button
            // Not `onClick={onConfirm}`: React would hand the click event to the first parameter,
            // which is now the reason. Every caller would have reported a SyntheticEvent as the
            // recorded reason for the decision.
            onClick={() => onConfirm(wantsReason ? trimmed : undefined)}
            disabled={blocked}
            className={`px-4 py-2 text-sm font-medium rounded-full disabled:cursor-not-allowed disabled:opacity-50 ${confirmColors}`}
          >
            {confirmLabel}
          </button>
        </div>
      </div>
    </div>
  );
}
