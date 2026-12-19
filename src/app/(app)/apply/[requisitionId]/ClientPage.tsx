'use client';

import { useEffect, useMemo, useState } from 'react';
import { usePathname, useRouter, useSearchParams } from 'next/navigation';
import { useAuth } from '@/contexts/AuthContext';
import PublicApplicationForm, { profileToForm, type FormState } from '@/components/jobs/PublicApplicationForm';
import { getMyApplicant } from '@/services/candidateService';

export default function PublicApplyPage() {
  // Static export: every /apply/<requisitionId> URL is served the same
  // pre-rendered shell (built with the placeholder id "_" — see the
  // CloudFront "/apply/*" rewrite behavior in ShumelaHireFrontendStack.cs).
  // useParams() would read that build-time placeholder instead of the real
  // id on a hard page load / refresh, so the real id is read from the
  // actual browser URL instead (same fix as requisitions/[id], #187).
  const pathname = usePathname();
  const router = useRouter();
  const searchParams = useSearchParams();
  const { isAuthenticated, isLoading, user } = useAuth();
  const isApplicant = user?.role === 'APPLICANT';
  const requisitionId = useMemo(() => {
    const parts = pathname.split('/').filter(Boolean);
    // ['apply', '<requisitionId>']
    return parts.length >= 2 ? parts[1] : '';
  }, [pathname]);

  // The advert carries jobId and title in the query string, and the form on the
  // far side needs both — jobId becomes the jobAdId on the submitted
  // application. This hop used to rebuild the URL from scratch and drop them,
  // so a candidate who came from a live advert arrived at a form that no longer
  // knew which job it was for.
  const forwardedQuery = useMemo(() => {
    const params = new URLSearchParams();
    const jobId = searchParams.get('jobId');
    const title = searchParams.get('title');
    if (jobId) params.set('jobId', jobId);
    if (title) params.set('title', title);
    return params.toString();
  }, [searchParams]);

  // Where "Create an account" and "Sign in" bring the candidate back to: this page, which
  // forwards a signed-in candidate to the signed-in application flow.
  const returnTo = forwardedQuery ? `/apply/${requisitionId}?${forwardedQuery}` : `/apply/${requisitionId}`;

  // A signed-in applicant gets the same form as a guest, pre-filled from their profile. Staff and
  // employees keep the internal application flow.
  const [profile, setProfile] = useState<{ initial: Partial<FormState>; name: string } | null>(null);
  const [profileFailed, setProfileFailed] = useState(false);

  useEffect(() => {
    if (isLoading || !isAuthenticated) return;
    if (isApplicant) {
      let cancelled = false;
      getMyApplicant()
        .then(applicant => {
          if (cancelled) return;
          const initial = profileToForm(applicant);
          const name = [initial.firstName, initial.lastName].filter(Boolean).join(' ') || user?.name || '';
          setProfile({ initial, name });
        })
        .catch(() => {
          // An unreadable profile only costs the pre-fill; the form still works.
          if (!cancelled) setProfileFailed(true);
        });
      return () => {
        cancelled = true;
      };
    }

    const query = forwardedQuery ? `${forwardedQuery}&source=external` : 'source=external';
    router.replace(`/internal/apply/${requisitionId}?${query}`);
  }, [isAuthenticated, isLoading, isApplicant, requisitionId, forwardedQuery, router, user?.name]);

  if (!isLoading && isAuthenticated && isApplicant && (profile || profileFailed) && user?.email) {
    return (
      <PublicApplicationForm
        jobId={searchParams.get('jobId') || requisitionId}
        jobTitle={searchParams.get('title') || undefined}
        returnTo={returnTo}
        signedIn={{
          name: profile?.name || user.name || user.email,
          email: user.email,
          initial: profile?.initial,
        }}
      />
    );
  }

  // Not signed in: apply right here, no account needed (the TalentLink-style public form).
  // Registering is offered on the form, never required.
  if (!isLoading && !isAuthenticated) {
    return (
      <PublicApplicationForm
        jobId={searchParams.get('jobId') || requisitionId}
        jobTitle={searchParams.get('title') || undefined}
        returnTo={returnTo}
      />
    );
  }

  return (
    <div className="flex items-center justify-center py-24">
      <div className="text-center">
        <div className="animate-spin rounded-full h-8 w-8 border-b-2 border-gold-500 mx-auto" />
        <p className="mt-4 text-gray-600">Preparing your application...</p>
      </div>
    </div>
  );
}
