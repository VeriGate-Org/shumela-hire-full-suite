'use client';

import React, { useState } from 'react';
import PageWrapper from '@/components/PageWrapper';
import IdentityBand from '@/components/record/IdentityBand';
import { useAuth } from '@/contexts/AuthContext';
import { useToast } from '@/components/Toast';
import { delinquentRegisterService } from '@/services/delinquentRegisterService';
import FileUploadDropzone from '@/components/documents/FileUploadDropzone';

/**
 * Register #17 — replaces IDC's internal fraud/non-delivery register in one sweep. Narrower
 * access than the check itself (ADMIN/HR_MANAGER only): this is a compliance dataset, and a
 * replace-not-merge upload is a bigger action than most document uploads in this product.
 */
export default function DelinquentRegisterAdminPage() {
  const { user } = useAuth();
  const { toast } = useToast();
  const hasAccess = ['ADMIN', 'HR_MANAGER'].includes(user?.role ?? '');

  const [uploading, setUploading] = useState(false);
  const [lastUpload, setLastUpload] = useState<{ entryCount: number; at: Date } | null>(null);

  if (!hasAccess) {
    return (
      <PageWrapper>
        <IdentityBand eyebrow="Compliance" title="Delinquent Register" subtitle="You do not have permission to view this page" />
        <div className="enterprise-card p-8 text-center">
          <p className="text-sm text-muted-foreground">Managed by administrators and HR managers only.</p>
        </div>
      </PageWrapper>
    );
  }

  const handleUpload = async (file: File) => {
    setUploading(true);
    try {
      const result = await delinquentRegisterService.upload(file);
      setLastUpload({ entryCount: result.entryCount, at: new Date() });
      toast(`Register replaced — ${result.entryCount} ${result.entryCount === 1 ? 'entry' : 'entries'}`, 'success');
    } catch {
      toast('Failed to upload the delinquent register', 'error');
    } finally {
      setUploading(false);
    }
  };

  return (
    <PageWrapper>
      <IdentityBand
        eyebrow="Compliance"
        title="Delinquent Register"
        subtitle="IDC's internal fraud/non-delivery register, checked by ID number on an application"
      />

      <div className="space-y-6">
        <div className="enterprise-card p-5">
          <h2 className="text-sm font-bold text-foreground mb-1">Upload the latest register</h2>
          {/* Replace, not merge — an entry CompSec has cleared must actually disappear, not
              accumulate forever as a stale flag. */}
          <p className="text-xs text-muted-foreground mb-3">
            This replaces the entire register with the contents of the uploaded file. Expected
            columns: idNumber (required), name, category, reason, source.
          </p>
          <FileUploadDropzone onFileSelect={handleUpload} selectedFile={null} onClear={() => {}} uploading={uploading} />
        </div>

        {lastUpload && (
          <div className="enterprise-card p-5">
            <p className="text-sm text-foreground">
              Last replaced {lastUpload.at.toLocaleString('en-ZA')} — {lastUpload.entryCount}{' '}
              {lastUpload.entryCount === 1 ? 'entry' : 'entries'} on the register now.
            </p>
          </div>
        )}
      </div>
    </PageWrapper>
  );
}
