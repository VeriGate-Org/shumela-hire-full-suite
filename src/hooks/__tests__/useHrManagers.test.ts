import { filterHrManagers } from '@/hooks/useHrManagers';

describe('filterHrManagers', () => {
  it('keeps only HR Managers, with string ids', () => {
    const rows = [
      { id: 7, name: 'Thandi Nkosi', email: 'thandi@example.com', role: 'HR Manager' },
      { id: 'r1', name: 'Recruiter One', email: 'r1@example.com', role: 'Recruiter' },
    ];

    expect(filterHrManagers(rows)).toEqual([
      { id: '7', name: 'Thandi Nkosi', email: 'thandi@example.com' },
    ]);
  });

  it('falls back to the email when no name is recorded', () => {
    expect(filterHrManagers([{ id: 'h', name: ' ', email: 'h@example.com', role: 'HR Manager' }])[0].name)
      .toBe('h@example.com');
  });
});
