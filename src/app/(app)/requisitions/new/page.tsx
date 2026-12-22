'use client';

import { useAuth } from '@/contexts/AuthContext';
import { isHrAdministrator } from '@/config/permissions';
import { Suspense, useCallback, useEffect, useState } from 'react';
import { useRouter, useSearchParams } from 'next/navigation';
import { useViewOnly } from '@/hooks/useViewOnly';
import PageWrapper from '@/components/PageWrapper';
import IdentityBand from '@/components/record/IdentityBand';
import RequisitionForm from '@/components/RequisitionForm';
import { apiFetch } from '@/lib/api-fetch';
import { useToast } from '@/components/Toast';
import { requisitionToFormData } from './fromRequisition';

/** `?edit=<id>` edits an existing DRAFT requisition — mirrors job-postings/new's `?edit=` convention. */
function NewRequisitionPageInner() {
  const { user } = useAuth();
  // An HR Administrator reads approved requisitions and raises none.
  const viewOnly = useViewOnly() || isHrAdministrator(user?.role);
  const router = useRouter();
  const params = useSearchParams();
  const { toast } = useToast();

  const editId = params.get('edit') ?? undefined;

  const [editData, setEditData] = useState<Record<string, unknown> | undefined>();
  const [loadingEdit, setLoadingEdit] = useState(Boolean(editId));

  const loadForEdit = useCallback(async () => {
    if (!editId) return;
    try {
      const response = await apiFetch(`/api/requisitions/${editId}`);
      if (!response.ok) {
        toast('Could not load that requisition to edit', 'error');
        return;
      }
      setEditData(requisitionToFormData(await response.json()));
    } catch {
      toast('Could not load that requisition to edit', 'error');
    } finally {
      setLoadingEdit(false);
    }
  }, [editId, toast]);

  useEffect(() => {
    loadForEdit();
  }, [loadForEdit]);

  const title = editId ? 'Edit Requisition' : 'New Requisition';
  const subtitle = editId
    ? 'Changes take effect once saved.'
    : 'Create a new job requisition for your department';

  if (loadingEdit) {
    return (
      <PageWrapper>
        <IdentityBand eyebrow="Recruitment" title={title} subtitle={subtitle} />
        <div className="flex items-center justify-center py-16">
          <div className="h-8 w-8 animate-spin rounded-full border-b-2 border-primary" />
        </div>
      </PageWrapper>
    );
  }

  if (viewOnly) {
    return (
      <PageWrapper>
        <IdentityBand eyebrow="Recruitment" title="Requisitions" subtitle="You have view-only access." />
        <p className="py-16 text-center text-sm text-muted-foreground">
          Your role can view requisitions but not raise or edit them.
        </p>
      </PageWrapper>
    );
  }

  return (
    <PageWrapper>
      <IdentityBand eyebrow="Recruitment" title={title} subtitle={subtitle} />
      <RequisitionForm
        requisitionId={editId}
        initialData={editData}
        onSuccess={() => router.push('/requisitions')}
        onCancel={() => router.push(editId ? `/requisitions/${editId}` : '/requisitions')}
      />
    </PageWrapper>
  );
}

export default function NewRequisitionPage() {
  // useSearchParams needs a Suspense boundary for a statically exported route.
  return (
    <Suspense fallback={null}>
      <NewRequisitionPageInner />
    </Suspense>
  );
}
