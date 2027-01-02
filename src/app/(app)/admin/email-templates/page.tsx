'use client';

import React, { useCallback, useState } from 'react';
import PageWrapper from '@/components/PageWrapper';
import IdentityBand from '@/components/record/IdentityBand';
import EmailTemplateList from '@/components/templates/EmailTemplateList';
import EmailTemplateEditor from '@/components/templates/EmailTemplateEditor';
import EmailTemplatePreview from '@/components/templates/EmailTemplatePreview';
import EmailTemplateHistory from '@/components/templates/EmailTemplateHistory';
import { EmailClause, EmailTemplate, EmailTemplateKind } from '@/types/emailTemplate';

type View = 'list' | 'editor' | 'preview' | 'history';

export default function EmailTemplatesPage() {
  const [view, setView] = useState<View>('list');
  const [selectedKind, setSelectedKind] = useState<EmailTemplateKind | null>(null);
  const [editingTemplate, setEditingTemplate] = useState<EmailTemplate | null>(null);
  const [previewClauses, setPreviewClauses] = useState<EmailClause[]>([]);
  const [refreshKey, setRefreshKey] = useState(0);

  const handleEdit = useCallback((kind: EmailTemplateKind, template: EmailTemplate | null) => {
    setSelectedKind(kind);
    setEditingTemplate(template);
    setView('editor');
  }, []);

  const handleHistory = useCallback((kind: EmailTemplateKind) => {
    setSelectedKind(kind);
    setView('history');
  }, []);

  const handleSaved = useCallback(() => {
    setView('list');
    setRefreshKey((k) => k + 1);
  }, []);

  const handleCancel = useCallback(() => {
    setView('list');
  }, []);

  const handlePreview = useCallback((clauses: EmailClause[]) => {
    setPreviewClauses(clauses);
    setView('preview');
  }, []);

  const handleBackFromPreview = useCallback(() => {
    setView('editor');
  }, []);

  const handleOpenFromHistory = useCallback((template: EmailTemplate) => {
    setEditingTemplate(template);
    setView('editor');
  }, []);

  const handleHistoryChanged = useCallback(() => {
    setRefreshKey((k) => k + 1);
  }, []);

  return (
    <PageWrapper>
      {view === 'list' && (
        <IdentityBand
          eyebrow="Administration"
          title="Email templates"
          subtitle="What candidates and staff receive for each notification"
        />
      )}

      {view === 'list' && (
        <EmailTemplateList onEdit={handleEdit} onHistory={handleHistory} refreshKey={refreshKey} />
      )}

      {view === 'editor' && selectedKind && (
        <EmailTemplateEditor
          kind={selectedKind}
          template={editingTemplate}
          onSaved={handleSaved}
          onCancel={handleCancel}
          onPreview={handlePreview}
        />
      )}

      {view === 'preview' && selectedKind && (
        <EmailTemplatePreview kind={selectedKind} clauses={previewClauses} onBack={handleBackFromPreview} />
      )}

      {view === 'history' && selectedKind && (
        <EmailTemplateHistory
          kind={selectedKind}
          onBack={handleCancel}
          onOpen={handleOpenFromHistory}
          onChanged={handleHistoryChanged}
        />
      )}
    </PageWrapper>
  );
}
