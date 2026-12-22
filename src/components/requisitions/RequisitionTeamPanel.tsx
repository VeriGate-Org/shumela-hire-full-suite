'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { apiFetch, refusalMessage } from '@/lib/api-fetch';
import { useToast } from '@/components/Toast';
import { TeamMember, useTeamCandidates } from '@/hooks/useTeamCandidates';
import TeamPicker from './TeamPicker';

interface RequisitionTeamPanelProps {
  requisitionId: string;
  canEdit: boolean;
  /** After a change is saved, so the page can refresh its audit trail. */
  onSaved?: (teamMemberIds: string[]) => void;
}

/** Who is working on this requisition. Editable at any status, unlike the rest of the record. */
export default function RequisitionTeamPanel({ requisitionId, canEdit, onSaved }: RequisitionTeamPanelProps) {
  // null: not loaded. Editing waits for it, because saving replaces the whole team.
  const [team, setTeam] = useState<TeamMember[] | null>(null);
  const [failed, setFailed] = useState(false);
  const [editing, setEditing] = useState(false);

  const load = useCallback(async () => {
    setFailed(false);
    try {
      const response = await apiFetch(`/api/requisitions/${requisitionId}/team`);
      const rows = response.ok ? await response.json() : null;
      if (Array.isArray(rows)) setTeam(rows);
      else setFailed(true);
    } catch {
      setFailed(true);
    }
  }, [requisitionId]);

  useEffect(() => { load(); }, [load]);

  return (
    // Not overflow-hidden like its neighbours: that would cut off the open list.
    <section
      data-testid="requisition-team"
      className="rounded-card border border-border bg-card shadow-[var(--shadow-sm)]"
    >
      <div className="flex items-baseline justify-between gap-3 border-b border-border px-5 py-3.5">
        <h2 className="text-[0.8125rem] font-extrabold tracking-[-0.01em] text-foreground">Team</h2>
        {canEdit && team && !editing && (
          <button type="button" onClick={() => setEditing(true)} className="text-xs text-primary hover:underline">
            Edit team
          </button>
        )}
      </div>
      <div className="px-5 py-4">
        {failed ? (
          <p className="text-sm text-muted-foreground">
            Could not load the team.{' '}
            <button type="button" onClick={load} className="text-primary hover:underline">Try again</button>
          </p>
        ) : !team ? (
          <p className="text-sm text-muted-foreground">Loading…</p>
        ) : editing ? (
          <TeamEditor
            requisitionId={requisitionId}
            team={team}
            onCancel={() => setEditing(false)}
            onSaved={(next) => {
              setTeam(next);
              setEditing(false);
              onSaved?.(next.map((p) => p.id));
            }}
          />
        ) : team.length === 0 ? (
          <p className="text-sm text-muted-foreground">Nobody has been added to the team.</p>
        ) : (
          <ul className="flex flex-col gap-2.5">
            {team.map((p) => (
              <li key={p.id} className="flex items-baseline justify-between gap-3 text-sm">
                <span className="min-w-0 truncate text-foreground">{p.name || p.email}</span>
                <span className="shrink-0 text-xs text-muted-foreground">{p.role}</span>
              </li>
            ))}
          </ul>
        )}
      </div>
    </section>
  );
}

function TeamEditor({ requisitionId, team, onCancel, onSaved }: {
  requisitionId: string;
  team: TeamMember[];
  onCancel: () => void;
  onSaved: (team: TeamMember[]) => void;
}) {
  const { toast } = useToast();
  const candidates = useTeamCandidates();
  const [selected, setSelected] = useState(() => team.map((p) => p.id));
  const [saving, setSaving] = useState(false);

  const save = async () => {
    setSaving(true);
    try {
      const response = await apiFetch(`/api/requisitions/${requisitionId}/team`, {
        method: 'PUT',
        body: JSON.stringify({ teamMemberIds: selected }),
      });
      if (!response.ok) throw new Error(await refusalMessage(response));
      const saved = await response.json();
      toast('Team saved', 'success');
      onSaved(saved);
    } catch (error) {
      toast(error instanceof Error ? error.message : 'Could not save the team', 'error');
      setSaving(false);
    }
  };

  return (
    <div>
      <label htmlFor="requisitionTeam" className="sr-only">Team</label>
      <TeamPicker id="requisitionTeam" value={selected} onChange={setSelected} current={team} {...candidates} />
      <p className="mt-1.5 text-xs text-muted-foreground">
        HR Administrators on the team are notified when the requisition is approved and when a
        candidate needs an interview or checks.
      </p>
      <div className="mt-3 flex justify-end gap-2">
        <button type="button" onClick={onCancel} disabled={saving} className="btn-secondary">Cancel</button>
        <button type="button" onClick={save} disabled={saving} className="btn-primary">
          {saving ? 'Saving…' : 'Save team'}
        </button>
      </div>
    </div>
  );
}
