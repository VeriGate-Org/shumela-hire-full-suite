'use client';

import { useEffect, useMemo, useState } from 'react';
import { usePathname } from 'next/navigation';
import { referenceCheckService } from '@/services/referenceCheckService';
import ReferenceCheckForm from '@/components/referenceCheck/ReferenceCheckForm';

/**
 * The referee-facing self-service reference check — register #82. Deliberately a standalone
 * top-level route, outside the `(app)` route group: that group's layout mounts AuthProvider/
 * TenantProvider, which redirect an unauthenticated visitor (the same behaviour that sends
 * `/apply/{id}` to `/register` — register #61). A referee has no account and must never be asked
 * to create one. This page mounts only the root layout (global font/CSS), nothing else.
 * <p>
 * Reads the real token from the URL path client-side, same technique as
 * `/apply/[requisitionId]/ClientPage.tsx` — under static export every
 * `/reference-check/<token>` request is served the same prebuilt shell, so the server-side
 * `params` value is never the real token.
 */
export default function ClientPage() {
  const pathname = usePathname();

  const token = useMemo(() => {
    // pathname.split('/') -> ['', 'reference-check', '<token>']
    const segments = pathname.split('/').filter(Boolean);
    return segments.length >= 2 ? segments[1] : '';
  }, [pathname]);

  const [state, setState] = useState<'loading' | 'invalid' | 'error' | 'ready' | 'submitted'>('loading');
  const [data, setData] = useState<{
    candidateName: string;
    jobTitle: string;
    refereeName: string;
    questions: string[];
  } | null>(null);

  useEffect(() => {
    if (!token) return;
    let cancelled = false;
    referenceCheckService
      .getByToken(token)
      .then((result) => {
        if (cancelled) return;
        if (!result) {
          setState('invalid');
        } else {
          setData(result);
          setState('ready');
        }
      })
      .catch(() => {
        // A thrown error means the request failed for some other reason (backend error,
        // network issue) — distinct from a confirmed not-found/expired/used token, which
        // getByToken reports by resolving to null rather than throwing.
        if (!cancelled) setState('error');
      });
    return () => {
      cancelled = true;
    };
  }, [token]);

  const handleSubmit = async (answers: string[]) => {
    try {
      const ok = await referenceCheckService.submitByToken(token, answers);
      if (!ok) {
        setState('invalid');
        return;
      }
      setState('submitted');
    } catch {
      setState('error');
    }
  };

  return (
    <div className="min-h-screen bg-gray-50 flex items-start justify-center px-4 py-12">
      <div className="w-full max-w-xl bg-white rounded-lg shadow-sm border border-gray-200 p-8">
        <div className="mb-6">
          <span className="text-lg font-bold">
            <span className="text-[#05527E]">Shumela</span>
            <span className="text-[#F1C54B]">Hire</span>
          </span>
        </div>

        {state === 'loading' && (
          <p className="text-sm text-gray-500">Loading…</p>
        )}

        {state === 'invalid' && (
          <div>
            <h1 className="text-lg font-semibold text-gray-900">This link is no longer valid</h1>
            <p className="mt-2 text-sm text-gray-600">
              It may have already been used, or it has expired. If you believe this is a mistake,
              please contact the person who sent you this request.
            </p>
          </div>
        )}

        {state === 'error' && (
          <div>
            <h1 className="text-lg font-semibold text-gray-900">Something went wrong</h1>
            <p className="mt-2 text-sm text-gray-600">
              We couldn&apos;t load this reference request. Please try again in a few minutes, or
              contact the person who sent you this request.
            </p>
          </div>
        )}

        {state === 'submitted' && (
          <div>
            <h1 className="text-lg font-semibold text-gray-900">Thank you</h1>
            <p className="mt-2 text-sm text-gray-600">
              Your reference has been submitted. You can close this page now.
            </p>
          </div>
        )}

        {state === 'ready' && data && (
          <div>
            <h1 className="text-lg font-semibold text-gray-900">Reference request</h1>
            <p className="mt-2 text-sm text-gray-600">
              Dear {data.refereeName}, {data.candidateName} has listed you as a reference for their
              application for the role of <strong>{data.jobTitle}</strong>. Please answer the
              questions below.
            </p>
            <div className="mt-6">
              <ReferenceCheckForm questions={data.questions} onSubmit={handleSubmit} submitLabel="Submit reference" />
            </div>
          </div>
        )}
      </div>
    </div>
  );
}
