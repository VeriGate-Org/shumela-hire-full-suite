'use client';

import { Suspense } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import PageWrapper from '@/components/PageWrapper';
import IdentityBand from '@/components/record/IdentityBand';
import JobPostingForm from '@/components/JobPostingForm';
import PublishFromRequisitionWizard from '@/components/job-postings/PublishFromRequisitionWizard';
import { useAuth } from '@/contexts/AuthContext';

/**
 * Raising a vacancy, or editing one, as a page.
 *
 * <p>One route with query parameters rather than `[id]` segments. Each dynamic segment in this app
 * needs its own CloudFront rewrite function to survive static export. A query parameter is just as
 * linkable and costs neither.
 *
 * <p>A new vacancy always starts from an approved requisition: its details are read-only, only the
 * advertising channels are chosen, and it is submitted for approval (`?requisitionId=<id>`
 * pre-selects one). Approving it publishes it. `?edit=<id>` still opens the full form for a posting that already exists. Copying an
 * existing vacancy is no longer offered, since every new posting must trace to a requisition.
 */
function NewJobPostingPage() {
  const router = useRouter();
  const params = useSearchParams();
  const { user } = useAuth();

  const editId = params.get('edit') ?? undefined;
  const requisitionId = params.get('requisitionId') ?? undefined;

  if (editId) {
    return (
      <PageWrapper>
        <IdentityBand eyebrow="Recruitment" title="Edit vacancy" subtitle="Changes take effect once saved." />
        <JobPostingForm
          jobPostingId={editId}
          currentUserId={user?.id}
          onSuccess={() => router.push('/job-postings')}
          onCancel={() => router.push('/job-postings')}
        />
      </PageWrapper>
    );
  }

  return (
    <PageWrapper>
      <IdentityBand
        eyebrow="Recruitment"
        title="New vacancy"
        subtitle="Starts from an approved requisition. Its details carry over unchanged; you choose where it is advertised, and it goes live once approved."
      />
      <PublishFromRequisitionWizard
        initialRequisitionId={requisitionId}
        onSubmitted={(id) => router.push(`/job-postings/${id}`)}
        onCancel={() => router.push('/job-postings')}
      />
    </PageWrapper>
  );
}

export default function Page() {
  // useSearchParams needs a Suspense boundary for a statically exported route.
  return (
    <Suspense fallback={null}>
      <NewJobPostingPage />
    </Suspense>
  );
}
