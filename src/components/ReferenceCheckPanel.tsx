'use client';

import { useState, useEffect, useCallback } from 'react';
import { referenceCheckService, ReferenceCheck } from '@/services/referenceCheckService';
import ReferenceCheckForm from '@/components/referenceCheck/ReferenceCheckForm';
import Modal from '@/components/Modal';
import StatusPill from '@/components/StatusPill';
import { PlusIcon, PhoneIcon, ChevronDownIcon, ChevronRightIcon } from '@heroicons/react/24/outline';

interface ReferenceCheckPanelProps {
  applicationId: string;
  /** The number required before the pipeline will let this candidate leave Reference Check —
   *  display only; the actual gate is enforced server-side regardless of what's shown here. */
  requiredCount?: number;
  readOnly?: boolean;
}

/**
 * Staff-facing side of the in-house reference-check workflow — register #82. Request a
 * self-service check (emails the referee a link), or complete one live by phone using the exact
 * same question form the referee would otherwise fill in themselves.
 */
export default function ReferenceCheckPanel({
  applicationId,
  requiredCount = 2,
  readOnly = false,
}: ReferenceCheckPanelProps) {
  const [checks, setChecks] = useState<ReferenceCheck[]>([]);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [actionLoading, setActionLoading] = useState(false);

  const [showRequestForm, setShowRequestForm] = useState(false);
  const [refereeName, setRefereeName] = useState('');
  const [refereeEmail, setRefereeEmail] = useState('');
  const [refereePhone, setRefereePhone] = useState('');
  const [relationship, setRelationship] = useState('');

  const [phoneCompletionId, setPhoneCompletionId] = useState<string | null>(null);
  const [phoneQuestions, setPhoneQuestions] = useState<string[]>([]);

  const [expandedId, setExpandedId] = useState<string | null>(null);

  const load = useCallback(async () => {
    setLoading(true);
    setError(null);
    try {
      setChecks(await referenceCheckService.getReferenceChecksForApplication(applicationId));
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load reference checks');
    } finally {
      setLoading(false);
    }
  }, [applicationId]);

  useEffect(() => {
    load();
  }, [load]);

  const completedCount = checks.filter((c) => c.status === 'COMPLETED').length;

  const handleRequest = async () => {
    if (!refereeName.trim() || !refereeEmail.trim()) {
      setError('Referee name and email are required');
      return;
    }
    setActionLoading(true);
    setError(null);
    try {
      await referenceCheckService.requestReferenceCheck(applicationId, {
        refereeName,
        refereeEmail,
        refereePhone: refereePhone || undefined,
        relationshipToApplicant: relationship || undefined,
      });
      setShowRequestForm(false);
      setRefereeName('');
      setRefereeEmail('');
      setRefereePhone('');
      setRelationship('');
      await load();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to request reference check');
    } finally {
      setActionLoading(false);
    }
  };

  const phoneCheck = checks.find((c) => c.id === phoneCompletionId);

  const openPhoneCompletion = async (checkId: string) => {
    setError(null);
    try {
      // Not sourced from the check's own `responses` — those are empty until completion exists,
      // which is exactly the state this screen resolves.
      setPhoneQuestions(await referenceCheckService.getCurrentQuestions());
      setPhoneCompletionId(checkId);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to load the reference-check questions');
    }
  };

  const handlePhoneSubmit = async (answers: string[]) => {
    if (!phoneCompletionId) return;
    await referenceCheckService.completeByPhone(phoneCompletionId, answers);
    setPhoneCompletionId(null);
    await load();
  };

  return (
    <div>
      <div className="flex items-center justify-between mb-3">
        <h3 className="text-sm font-semibold text-gray-900">
          Reference Checks{' '}
          <span className="text-gray-500 font-normal">
            ({completedCount}/{requiredCount} completed)
          </span>
        </h3>
        {!readOnly && (
          <button
            type="button"
            onClick={() => setShowRequestForm((v) => !v)}
            className="inline-flex items-center gap-1 text-sm font-medium text-[#05527E] hover:text-[#043f61]"
          >
            <PlusIcon className="h-4 w-4" /> Request reference check
          </button>
        )}
      </div>

      {error && <p className="text-sm text-red-600 mb-2">{error}</p>}

      {showRequestForm && (
        <div className="border border-gray-200 rounded-md p-4 mb-4 space-y-3 bg-gray-50">
          <input
            type="text"
            placeholder="Referee name"
            value={refereeName}
            onChange={(e) => setRefereeName(e.target.value)}
            className="w-full rounded border border-gray-300 px-3 py-1.5 text-sm"
          />
          <input
            type="email"
            placeholder="Referee email"
            value={refereeEmail}
            onChange={(e) => setRefereeEmail(e.target.value)}
            className="w-full rounded border border-gray-300 px-3 py-1.5 text-sm"
          />
          <input
            type="tel"
            placeholder="Referee phone (optional)"
            value={refereePhone}
            onChange={(e) => setRefereePhone(e.target.value)}
            className="w-full rounded border border-gray-300 px-3 py-1.5 text-sm"
          />
          <input
            type="text"
            placeholder="Relationship to candidate (optional)"
            value={relationship}
            onChange={(e) => setRelationship(e.target.value)}
            className="w-full rounded border border-gray-300 px-3 py-1.5 text-sm"
          />
          <div className="flex gap-2">
            <button
              type="button"
              onClick={handleRequest}
              disabled={actionLoading}
              className="rounded bg-[#05527E] px-3 py-1.5 text-sm font-medium text-white disabled:opacity-50"
            >
              {actionLoading ? 'Sending…' : 'Send link'}
            </button>
            <button
              type="button"
              onClick={() => setShowRequestForm(false)}
              className="rounded border border-gray-300 px-3 py-1.5 text-sm font-medium text-gray-700"
            >
              Cancel
            </button>
          </div>
        </div>
      )}

      {loading ? (
        <p className="text-sm text-gray-500">Loading…</p>
      ) : checks.length === 0 ? (
        <p className="text-sm text-gray-500">No reference checks requested yet.</p>
      ) : (
        <ul className="space-y-2">
          {checks.map((check) => {
            const isCompleted = check.status === 'COMPLETED';
            const isExpanded = expandedId === check.id;
            const hasAnswers = isCompleted && (check.responses?.length ?? 0) > 0;
            return (
              <li key={check.id} className="border border-gray-200 rounded-md px-3 py-2">
                <div className="flex items-center justify-between">
                  <button
                    type="button"
                    disabled={!hasAnswers}
                    onClick={() => setExpandedId((id) => (id === check.id ? null : check.id))}
                    className="flex items-center gap-1.5 text-left disabled:cursor-default"
                  >
                    {hasAnswers &&
                      (isExpanded ? (
                        <ChevronDownIcon className="h-4 w-4 shrink-0 text-gray-400" />
                      ) : (
                        <ChevronRightIcon className="h-4 w-4 shrink-0 text-gray-400" />
                      ))}
                    <span>
                      <p className="text-sm font-medium text-gray-900">{check.refereeName}</p>
                      <p className="text-xs text-gray-500">
                        {check.refereeEmail}
                        {check.completionMethod === 'PHONE' && ' · completed by phone'}
                        {check.status !== 'COMPLETED' && check.lastReminderSentAt &&
                          ' · reminder sent, still no response'}
                      </p>
                    </span>
                  </button>
                  <div className="flex items-center gap-2">
                    <StatusPill value={check.status} size="sm" />
                    {!readOnly && check.status !== 'COMPLETED' && (
                      <button
                        type="button"
                        onClick={() => openPhoneCompletion(check.id)}
                        className="inline-flex items-center gap-1 text-xs font-medium text-[#05527E] hover:text-[#043f61]"
                        title="Complete by phone"
                      >
                        <PhoneIcon className="h-4 w-4" /> Complete by phone
                      </button>
                    )}
                  </div>
                </div>

                {isExpanded && hasAnswers && (
                  <dl className="mt-3 space-y-2 border-t border-gray-100 pt-3">
                    {check.responses!.map((response) => (
                      <div key={response.questionId}>
                        <dt className="text-xs font-medium text-gray-700">{response.questionText}</dt>
                        <dd className="text-sm text-gray-900 mt-0.5">{response.answerText || '—'}</dd>
                      </div>
                    ))}
                  </dl>
                )}
              </li>
            );
          })}
        </ul>
      )}

      <Modal
        open={Boolean(phoneCompletionId && phoneCheck)}
        onClose={() => setPhoneCompletionId(null)}
        title={`Complete reference check for ${phoneCheck?.refereeName ?? ''}`}
        subtitle="Ask each question live and type the referee's answer as they speak."
      >
        <ReferenceCheckForm
          questions={phoneQuestions}
          onSubmit={handlePhoneSubmit}
          submitLabel="Save reference"
        />
      </Modal>
    </div>
  );
}
