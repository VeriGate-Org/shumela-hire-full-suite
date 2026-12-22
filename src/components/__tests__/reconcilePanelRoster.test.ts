import { reconcilePanelRoster } from '@/components/InterviewScheduler';

describe('reconcilePanelRoster', () => {
  it('adds a newly selected panelist not yet on the real roster', () => {
    const { toAdd, toRemove } = reconcilePanelRoster([], ['user-1']);
    expect(toAdd).toEqual(['user-1']);
    expect(toRemove).toEqual([]);
  });

  it('removes a real panelist no longer in the picker selection', () => {
    const { toAdd, toRemove } = reconcilePanelRoster([{ userId: 'user-1' }], []);
    expect(toRemove).toEqual(['user-1']);
    expect(toAdd).toEqual([]);
  });

  it('leaves an unchanged panelist alone — not in either list', () => {
    const { toAdd, toRemove } = reconcilePanelRoster([{ userId: 'user-1' }], ['user-1']);
    expect(toAdd).toEqual([]);
    expect(toRemove).toEqual([]);
  });

  it('handles a mixed change: one kept, one removed, one added', () => {
    const { toAdd, toRemove } = reconcilePanelRoster(
      [{ userId: 'user-1' }, { userId: 'user-2' }],
      ['user-1', 'user-3'],
    );
    expect(toRemove).toEqual(['user-2']);
    expect(toAdd).toEqual(['user-3']);
  });
});
