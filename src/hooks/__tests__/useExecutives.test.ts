import { filterExecutives } from '../useExecutives';

describe('filterExecutives', () => {
  const rows = [
    { id: 1, name: 'Thandi Nkosi', email: 'thandi@example.com', role: 'HR Manager' },
    { id: 2, name: 'Sipho Dlamini', email: 'sipho@example.com', role: 'Hiring Manager' },
    { id: 3, name: 'Naledi Mokoena', email: 'naledi@example.com', role: 'Recruiter' },
    { id: 4, name: 'Rian Botha', email: 'rian@example.com', role: 'Interviewer' },
    { id: 5, name: 'Nomsa Dube', email: 'nomsa@example.com', role: 'Executive' },
  ];

  it('keeps only rows whose role displays as "Executive"', () => {
    const result = filterExecutives(rows);

    expect(result.map(r => r.name)).toEqual(['Nomsa Dube']);
  });

  it('excludes HR Manager, Hiring Manager, Recruiter and Interviewer rows', () => {
    const result = filterExecutives(rows);

    expect(result.some(r => r.name === 'Thandi Nkosi')).toBe(false);
    expect(result.some(r => r.name === 'Sipho Dlamini')).toBe(false);
    expect(result.some(r => r.name === 'Naledi Mokoena')).toBe(false);
    expect(result.some(r => r.name === 'Rian Botha')).toBe(false);
  });

  it('coerces a numeric id to a string', () => {
    const result = filterExecutives(rows);

    expect(result[0].id).toBe('5');
    expect(typeof result[0].id).toBe('string');
  });

  it('falls back to the email when no name is recorded', () => {
    expect(filterExecutives([{ id: 9, name: ' ', email: 'x@example.com', role: 'Executive' }])[0].name)
      .toBe('x@example.com');
  });

  it('returns an empty array when nothing matches', () => {
    expect(filterExecutives([{ id: 9, name: 'X', email: 'x@example.com', role: 'Recruiter' }])).toEqual([]);
  });
});
