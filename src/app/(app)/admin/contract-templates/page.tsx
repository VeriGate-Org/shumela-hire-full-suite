'use client';

import React, { useCallback, useState } from 'react';
import PageWrapper from '@/components/PageWrapper';
import IdentityBand from '@/components/record/IdentityBand';
import ContractTemplateList from '@/components/templates/ContractTemplateList';
import ContractTemplateEditor from '@/components/templates/ContractTemplateEditor';
import ContractTemplateHistory from '@/components/templates/ContractTemplateHistory';
import { ContractDocumentKind, ContractTemplate } from '@/types/contractTemplate';

type View = 'list' | 'editor' | 'history';

export default function ContractTemplatesPage() {
  const [view, setView] = useState<View>('list');
  const [selectedKind, setSelectedKind] = useState<ContractDocumentKind | null>(null);
  const [editingTemplate, setEditingTemplate] = useState<ContractTemplate | null>(null);
  const [refreshKey, setRefreshKey] = useState(0);

  const handleEdit = useCallback((kind: ContractDocumentKind, template: ContractTemplate | null) => {
    setSelectedKind(kind);
    setEditingTemplate(template);
    setView('editor');
  }, []);

  const handleHistory = useCallback((kind: ContractDocumentKind) => {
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

  const handleOpenFromHistory = useCallback((template: ContractTemplate) => {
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
          title="Contract templates"
          subtitle="The clause library behind offer letters and service contracts"
        />
      )}

      {view === 'list' && (
        <ContractTemplateList onEdit={handleEdit} onHistory={handleHistory} refreshKey={refreshKey} />
      )}

      {view === 'editor' && selectedKind && (
        <ContractTemplateEditor
          documentKind={selectedKind}
          template={editingTemplate}
          onSaved={handleSaved}
          onCancel={handleCancel}
        />
      )}

      {view === 'history' && selectedKind && (
        <ContractTemplateHistory
          documentKind={selectedKind}
          onBack={handleCancel}
          onOpen={handleOpenFromHistory}
          onChanged={handleHistoryChanged}
        />
      )}
    </PageWrapper>
  );
}
