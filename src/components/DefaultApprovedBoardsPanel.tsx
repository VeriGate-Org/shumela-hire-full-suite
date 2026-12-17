'use client';

import React, { useCallback, useEffect, useState } from 'react';
import { jobBoardService } from '@/services/jobBoardService';
import { AvailableBoard } from '@/types/jobBoard';
import { useToast } from '@/components/Toast';

/**
 * Register #42 — lets an ADMIN/HR_MANAGER tick which of the tenant's available boards are the
 * default-approved set, so "publish externally" stops pre-checking every connected board and
 * starts pre-checking only the ones actually approved for external use.
 */
export default function DefaultApprovedBoardsPanel() {
  const { toast } = useToast();
  const [boards, setBoards] = useState<AvailableBoard[]>([]);
  const [selected, setSelected] = useState<Set<string>>(new Set());
  const [loading, setLoading] = useState(true);
  const [saving, setSaving] = useState(false);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      const available = await jobBoardService.getAvailableBoards();
      setBoards(available);
      setSelected(new Set(available.filter((b) => b.isDefaultApproved).map((b) => b.type)));
    } catch {
      setBoards([]);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const toggle = (type: string) => {
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(type)) next.delete(type); else next.add(type);
      return next;
    });
  };

  const save = async () => {
    setSaving(true);
    try {
      await jobBoardService.setDefaultApprovedBoards([...selected]);
      toast('Default approved boards saved', 'success');
    } catch {
      toast('Failed to save default approved boards', 'error');
    } finally {
      setSaving(false);
    }
  };

  if (loading) {
    return <p className="text-sm text-muted-foreground">Loading…</p>;
  }

  return (
    <div>
      <p className="text-sm text-muted-foreground mb-4">
        When someone publishes a vacancy externally, these are the boards pre-checked by default.
        Staff can still tick additional boards per job — this only sets what&apos;s pre-checked.
      </p>
      <div className="space-y-2">
        {boards.map((board) => (
          <label key={board.type} className="flex items-center gap-2 text-sm">
            <input
              type="checkbox"
              checked={selected.has(board.type)}
              onChange={() => toggle(board.type)}
            />
            {board.displayName}
          </label>
        ))}
      </div>
      <button
        onClick={save}
        disabled={saving}
        className="mt-4 inline-flex items-center gap-2 px-4 py-2 rounded-button border-2 border-cta text-cta-on-surface hover:bg-cta hover:text-cta-foreground text-xs font-bold uppercase tracking-[0.06em] transition-colors disabled:opacity-40"
      >
        {saving ? 'Saving…' : 'Save default approved boards'}
      </button>
    </div>
  );
}
