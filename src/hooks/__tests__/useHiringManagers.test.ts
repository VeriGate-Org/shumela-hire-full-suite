import { filterHiringManagers } from '../useHiringManagers';

describe('filterHiringManagers', () => {
  // GET /api/auth/interviewers answers for all four roles at once; "Hiring Manager" is
  // User.Role.HIRING_MANAGER.getDisplayName() — these are the real display-name strings.
  const rows = [
    { id: 1, name: 'Thandi Nkosi', email: 'thandi@example.com', role: 'HR Manager' },
    { id: 2, name: 'Sipho Dlamini', email: 'sipho@example.com', role: 'Hiring Manager' },
    { id: 3, name: 'Naledi Mokoena', email: 'naledi@example.com', role: 'Recruiter' },
    { id: 4, name: 'Rian Botha', email: 'rian@example.com', role: 'Interviewer' },
    { id: 5, name: 'Zanele Khumalo', email: 'zanele@example.com', role: 'Hiring Manager' },
  ];

  it('keeps only rows whose role displays as "Hiring Manager"', () => {
    const result = filterHiringManagers(rows);

    expect(result.map(r => r.name)).toEqual(['Sipho Dlamini', 'Zanele Khumalo']);
  });

  it('excludes HR Manager, Recruiter and Interviewer rows', () => {
    const result = filterHiringManagers(rows);

    expect(result.some(r => r.name === 'Thandi Nkosi')).toBe(false);
    expect(result.some(r => r.name === 'Naledi Mokoena')).toBe(false);
    expect(result.some(r => r.name === 'Rian Botha')).toBe(false);
  });

  it('coerces a numeric id to a string', () => {
    const result = filterHiringManagers(rows);

    expect(result[0].id).toBe('2');
    expect(typeof result[0].id).toBe('string');
  });

  it('returns an empty array when nothing matches', () => {
    expect(filterHiringManagers([{ id: 9, name: 'X', email: 'x@example.com', role: 'Recruiter' }])).toEqual([]);
  });
});
