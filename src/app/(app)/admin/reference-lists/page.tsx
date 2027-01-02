'use client';

import React, { useCallback, useEffect, useMemo, useState } from 'react';
import PageWrapper from '@/components/PageWrapper';
import IdentityBand from '@/components/record/IdentityBand';
import EmptyState from '@/components/EmptyState';
import ErrorState from '@/components/ErrorState';
import Modal from '@/components/Modal';
import ConfirmDialog from '@/components/ConfirmDialog';
import { TableSkeleton } from '@/components/LoadingComponents';
import { useToast } from '@/components/Toast';
import { useAuth } from '@/contexts/AuthContext';
import {
  ListBulletIcon,
  PlusIcon,
  PencilSquareIcon,
  CheckCircleIcon,
  XCircleIcon,
} from '@heroicons/react/24/outline';
import {
  referenceListService,
  type ReferenceListMeta,
  type ReferenceValue,
} from '@/services/referenceListService';

/**
 * The tenant's controlled lists.
 *
 * <p>Register #140. Register #139 built the tables, the repository, the service and a full CRUD
 * API, and then nothing called any of it — <em>"retired by hand in the admin screen"</em> appears
 * in two of my own comments describing a screen that did not exist. This is that screen.
 *
 * <p><b>An empty list permits everything.</b> That is the rule `ReferenceValueService.permits()`
 * enforces, and it is the first thing this page says, because it is the thing an administrator
 * cannot otherwise know: a list with no values is not a broken list, it is an unconstrained field.
 * Saying so is what makes populating one a deliberate act rather than a discovery.
 *
 * <p>Retired values stay on screen. Retiring is not deleting — the API has no DELETE — and a
 * retired value has to remain visible or reinstating it is impossible.
 */
export default function AdminReferenceListsPage() {
  const [lists, setLists] = useState<ReferenceListMeta[]>([]);
  const [selected, setSelected] = useState<ReferenceListMeta | null>(null);
  const [values, setValues] = useState<ReferenceValue[]>([]);
  const [loading, setLoading] = useState(true);
  const [loadingValues, setLoadingValues] = useState(false);
  const [loadError, setLoadError] = useState<string | null>(null);

  const [editing, setEditing] = useState<ReferenceValue | null>(null);
  const [showForm, setShowForm] = useState(false);
  const [formValue, setFormValue] = useState('');
  const [formLabel, setFormLabel] = useState('');
  const [formParentId, setFormParentId] = useState('');
  const [saving, setSaving] = useState(false);

  const [toggling, setToggling] = useState<ReferenceValue | null>(null);

  const { toast } = useToast();
  const { user } = useAuth();

  // Matches the write half of ReferenceValueController: reads admit five roles, create/update/
  // setActive admit ADMIN and HR_MANAGER. The console tile is narrower still (ADMIN only, the
  // same narrowing departments carries), so HR_MANAGER reaching this page by URL still works.
  const canManage =
    user?.role === 'PLATFORM_OWNER' || user?.role === 'ADMIN' || user?.role === 'HR_MANAGER';

  const loadLists = useCallback(async () => {
    setLoading(true);
    setLoadError(null);
    try {
      const data = await referenceListService.getLists();
      setLists(data);
      setSelected((current) => current ?? data[0] ?? null);
    } catch {
      setLoadError('Failed to load the reference lists');
    } finally {
      setLoading(false);
    }
  }, []);

  const loadValues = useCallback(async (list: ReferenceListMeta | null) => {
    if (!list) return;
    setLoadingValues(true);
    try {
      setValues(await referenceListService.getValues(list.listType));
    } catch {
      toast(`Failed to load ${list.displayName.toLowerCase()} values`, 'error');
      setValues([]);
    } finally {
      setLoadingValues(false);
    }
  }, [toast]);

  useEffect(() => {
    void loadLists();
  }, [loadLists]);

  useEffect(() => {
    void loadValues(selected);
  }, [selected, loadValues]);

  const active = useMemo(() => values.filter((v) => v.isActive !== false), [values]);
  const retired = useMemo(() => values.filter((v) => v.isActive === false), [values]);

  /** Candidate parents: active values in this list, excluding the one being edited. */
  const parentOptions = useMemo(
    () => active.filter((v) => v.id !== editing?.id),
    [active, editing],
  );

  const openCreate = () => {
    setEditing(null);
    setFormValue('');
    setFormLabel('');
    setFormParentId('');
    setShowForm(true);
  };

  const openEdit = (value: ReferenceValue) => {
    setEditing(value);
    setFormValue(value.value);
    setFormLabel(value.label || '');
    setFormParentId(value.parentId || '');
    setShowForm(true);
  };

  const closeForm = () => {
    setShowForm(false);
    setEditing(null);
    setFormValue('');
    setFormLabel('');
    setFormParentId('');
  };

  const handleSave = async () => {
    if (!selected) return;
    const trimmed = formValue.trim();
    if (!editing && !trimmed) {
      toast('A value is required', 'error');
      return;
    }

    setSaving(true);
    try {
      if (editing) {
        // `value` is deliberately not sent: the API refuses to rename a stored value, and sending
        // it would imply to the next reader that renaming is possible.
        await referenceListService.update(selected.listType, editing.id, {
          label: formLabel.trim() || undefined,
          parentId: selected.supportsHierarchy ? formParentId || null : undefined,
        });
        toast(`${editing.value} updated`, 'success');
      } else {
        await referenceListService.create(selected.listType, {
          value: trimmed,
          label: formLabel.trim() || undefined,
          // Next in line, so a new value lands at the end of the picker rather than in front of
          // values somebody has already ordered.
          displayOrder: values.length + 1,
          parentId: selected.supportsHierarchy ? formParentId || null : undefined,
        });
        toast(`${trimmed} added to ${selected.displayName.toLowerCase()}`, 'success');
      }
      closeForm();
      await loadValues(selected);
    } catch (err) {
      toast(err instanceof Error ? err.message : 'Failed to save', 'error');
    } finally {
      setSaving(false);
    }
  };

  const confirmToggle = async () => {
    if (!selected || !toggling) return;
    const target = toggling;
    const reinstating = target.isActive === false;
    setToggling(null);
    try {
      await referenceListService.setActive(selected.listType, target.id, reinstating);
      toast(`${target.value} ${reinstating ? 'reinstated' : 'retired'}`, 'success');
      await loadValues(selected);
    } catch (err) {
      toast(err instanceof Error ? err.message : 'Failed to update', 'error');
    }
  };

  const actions = canManage && selected ? (
    <button onClick={openCreate} className="btn-cta inline-flex items-center gap-2">
      <PlusIcon className="w-4 h-4" />
      Add value
    </button>
  ) : null;

  const band = (
    <IdentityBand
      eyebrow="Administration"
      title="Reference lists"
      subtitle="The values each field may hold"
      actions={actions}
    />
  );

  if (loading) {
    return (
      <PageWrapper>
        {band}
        <div className="enterprise-card overflow-hidden mt-6">
          <TableSkeleton rows={6} columns={5} />
        </div>
      </PageWrapper>
    );
  }

  if (loadError) {
    return (
      <PageWrapper>
        {band}
        <ErrorState
          title="Failed to load the reference lists"
          message={loadError}
          onRetry={loadLists}
        />
      </PageWrapper>
    );
  }

  return (
    <PageWrapper>
      {band}

      <div className="space-y-6">
        {/* Which list. */}
        <div className="enterprise-card p-4">
          <div className="flex items-center gap-2 flex-wrap" role="tablist" aria-label="Reference lists">
            {lists.map((list) => {
              const isSelected = selected?.listType === list.listType;
              return (
                <button
                  key={list.listType}
                  role="tab"
                  aria-selected={isSelected}
                  onClick={() => setSelected(list)}
                  className={`px-3.5 py-2 text-sm font-semibold rounded-control border transition-colors ${
                    isSelected
                      ? 'border-[var(--accent-navy)] bg-[var(--icon-bg-navy)] text-[var(--accent-navy)]'
                      : 'border-border text-muted-foreground hover:bg-muted hover:text-foreground'
                  }`}
                >
                  {list.displayName}
                </button>
              );
            })}
          </div>
        </div>

        {selected && (
          loadingValues ? (
            <div className="enterprise-card overflow-hidden">
              <TableSkeleton rows={5} columns={5} />
            </div>
          ) : values.length === 0 ? (
            <EmptyState
              icon={ListBulletIcon}
              title={`${selected.displayName} is not yet controlled`}
              // The single most useful sentence on this page. An empty list is not broken, and an
              // administrator who does not know that will read a blank table as a fault.
              description={
                `While this list is empty, anything may be entered in the ${selected.displayName.toLowerCase()} `
                + 'field. Adding the first value is what begins constraining it.'
              }
              action={canManage ? { label: 'Add the first value', onClick: openCreate } : undefined}
            />
          ) : (
            <>
              <div className="enterprise-card p-4">
                <p className="text-[0.8125rem] font-medium text-muted-foreground">
                  <span className="font-semibold text-foreground">{active.length}</span> in use
                  {retired.length > 0 && (
                    <> · <span className="font-semibold text-foreground">{retired.length}</span> retired</>
                  )}
                  {' · '}
                  Retiring takes a value out of the picker and leaves it on records that already hold it.
                </p>
              </div>

              <div className="enterprise-card overflow-hidden">
                <div className="overflow-x-auto">
                  <table className="min-w-full text-sm">
                    <thead className="bg-muted/50 border-b border-border">
                      <tr>
                        <th className="px-4 py-3 text-left text-xs font-semibold text-muted-foreground uppercase tracking-wider whitespace-nowrap">Value</th>
                        <th className="px-4 py-3 text-left text-xs font-semibold text-muted-foreground uppercase tracking-wider whitespace-nowrap">Label</th>
                        {selected.supportsHierarchy && (
                          <th className="px-4 py-3 text-left text-xs font-semibold text-muted-foreground uppercase tracking-wider whitespace-nowrap">Beneath</th>
                        )}
                        <th className="px-4 py-3 text-left text-xs font-semibold text-muted-foreground uppercase tracking-wider whitespace-nowrap">Source</th>
                        <th className="px-4 py-3 text-left text-xs font-semibold text-muted-foreground uppercase tracking-wider whitespace-nowrap">Status</th>
                        {canManage && (
                          <th className="px-4 py-3 text-right text-xs font-semibold text-muted-foreground uppercase tracking-wider whitespace-nowrap">Actions</th>
                        )}
                      </tr>
                    </thead>
                    <tbody className="bg-card divide-y divide-border">
                      {values.map((value, idx) => {
                        const isRetired = value.isActive === false;
                        const parent = values.find((v) => v.id === value.parentId);
                        return (
                          <tr
                            key={value.id}
                            className={`transition-colors hover:bg-accent ${idx % 2 === 1 ? 'bg-muted/30' : ''}`}
                          >
                            <td className="px-4 py-3 whitespace-nowrap">
                              <span className={isRetired ? 'font-medium text-muted-foreground' : 'font-semibold text-foreground'}>
                                {value.value}
                              </span>
                            </td>
                            <td className="px-4 py-3">
                              <span className="text-muted-foreground">{value.label || '—'}</span>
                            </td>
                            {selected.supportsHierarchy && (
                              <td className="px-4 py-3 whitespace-nowrap">
                                <span className="text-muted-foreground">{parent?.value || '—'}</span>
                              </td>
                            )}
                            <td className="px-4 py-3">
                              <span className="text-muted-foreground text-xs">{value.source || '—'}</span>
                            </td>
                            <td className="px-4 py-3 whitespace-nowrap">
                              {isRetired ? (
                                <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-xs font-semibold bg-muted text-muted-foreground">
                                  <XCircleIcon className="w-3.5 h-3.5" />
                                  Retired
                                </span>
                              ) : (
                                <span className="inline-flex items-center gap-1 px-2.5 py-0.5 rounded-full text-xs font-semibold bg-[var(--icon-bg-teal)] text-[var(--accent-teal)]">
                                  <CheckCircleIcon className="w-3.5 h-3.5" />
                                  In use
                                </span>
                              )}
                            </td>
                            {canManage && (
                              <td className="px-4 py-3 whitespace-nowrap text-right">
                                <div className="flex items-center justify-end gap-1">
                                  <button
                                    onClick={() => openEdit(value)}
                                    title={`Edit ${value.value}`}
                                    aria-label={`Edit ${value.value}`}
                                    className="w-8 h-8 rounded-md flex items-center justify-center text-muted-foreground hover:bg-muted hover:text-[var(--accent-navy)] transition-colors"
                                  >
                                    <PencilSquareIcon className="w-4 h-4" />
                                  </button>
                                  <button
                                    onClick={() => setToggling(value)}
                                    className={`inline-flex items-center px-3 py-1.5 text-xs font-semibold rounded-full border-2 transition-colors ${
                                      isRetired
                                        ? 'border-[var(--accent-teal)] text-[var(--accent-teal)] hover:bg-[var(--icon-bg-teal)]'
                                        : 'border-[var(--accent-pink)] text-[var(--accent-pink)] hover:bg-[var(--icon-bg-pink)]'
                                    }`}
                                  >
                                    {isRetired ? 'Reinstate' : 'Retire'}
                                  </button>
                                </div>
                              </td>
                            )}
                          </tr>
                        );
                      })}
                    </tbody>
                  </table>
                </div>
              </div>
            </>
          )
        )}
      </div>

      <Modal
        open={showForm}
        onClose={closeForm}
        title={editing ? `Edit ${editing.value}` : `Add to ${selected?.displayName.toLowerCase() ?? 'list'}`}
        subtitle={editing ? 'The stored value cannot change — only how it reads.' : undefined}
        footer={
          <>
            <button onClick={closeForm} disabled={saving} className="btn-secondary">
              Cancel
            </button>
            <button
              onClick={handleSave}
              disabled={saving || (!editing && !formValue.trim())}
              className="btn-cta inline-flex items-center gap-2 disabled:opacity-50 disabled:cursor-not-allowed"
            >
              {saving ? 'Saving…' : editing ? 'Update' : 'Add value'}
            </button>
          </>
        }
      >
        <div className="space-y-4">
          <div>
            <label htmlFor="ref-value" className="block text-[0.8125rem] font-semibold text-foreground mb-1.5">
              Value {!editing && <span className="text-destructive">*</span>}
            </label>
            <input
              id="ref-value"
              type="text"
              value={formValue}
              onChange={(e) => setFormValue(e.target.value)}
              disabled={!!editing}
              placeholder="e.g. Sandton"
              className="w-full px-3.5 py-2.5 text-sm font-medium border border-border rounded-control bg-card text-foreground focus:outline-none focus:ring-2 focus:ring-ring/40 focus:border-ring transition-all disabled:opacity-60 disabled:cursor-not-allowed"
            />
            <p className="mt-1 text-xs text-muted-foreground">
              {editing
                ? 'Renaming this would orphan every record holding the old spelling. Retire it and add a replacement instead.'
                : 'What gets stored on the record. Choose the spelling you want to live with.'}
            </p>
          </div>

          <div>
            <label htmlFor="ref-label" className="block text-[0.8125rem] font-semibold text-foreground mb-1.5">
              Label
            </label>
            <input
              id="ref-label"
              type="text"
              value={formLabel}
              onChange={(e) => setFormLabel(e.target.value)}
              placeholder="Optional — how it reads in the picker"
              className="w-full px-3.5 py-2.5 text-sm font-medium border border-border rounded-control bg-card text-foreground focus:outline-none focus:ring-2 focus:ring-ring/40 focus:border-ring transition-all"
            />
          </div>

          {selected?.supportsHierarchy && (
            <div>
              <label htmlFor="ref-parent" className="block text-[0.8125rem] font-semibold text-foreground mb-1.5">
                Sits beneath
              </label>
              <select
                id="ref-parent"
                value={formParentId}
                onChange={(e) => setFormParentId(e.target.value)}
                className="w-full px-3.5 py-2.5 text-sm font-medium border border-border rounded-control bg-card text-foreground focus:outline-none focus:ring-2 focus:ring-ring/40 focus:border-ring transition-all"
              >
                <option value="">Nothing — this is a top-level value</option>
                {parentOptions.map((option) => (
                  <option key={option.id} value={option.id}>{option.value}</option>
                ))}
              </select>
            </div>
          )}
        </div>
      </Modal>

      <ConfirmDialog
        open={toggling !== null}
        title={toggling?.isActive === false ? 'Reinstate value' : 'Retire value'}
        message={
          toggling?.isActive === false
            ? `"${toggling?.value}" will be offered again wherever this list is used.`
            : `"${toggling?.value}" will no longer be offered for new entries. Records already holding it keep it, and you can reinstate it at any time.`
        }
        confirmLabel={toggling?.isActive === false ? 'Reinstate' : 'Retire'}
        variant={toggling?.isActive === false ? 'default' : 'warning'}
        onConfirm={confirmToggle}
        onCancel={() => setToggling(null)}
      />
    </PageWrapper>
  );
}
