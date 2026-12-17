import {
  diffScalarFields,
  diffRichTextFields,
  diffByKey,
  diffKpaSections,
  diffRequirements,
  diffCompetencies,
} from '../jobProfileDiff';
import { JobProfileVersion, KpaSection } from '@/types/jobProfile';

function version(overrides: Partial<JobProfileVersion> = {}): JobProfileVersion {
  return {
    id: 'v1',
    jobProfileId: 'profile-1',
    versionNumber: 1,
    title: 'Dealmaker',
    department: 'Corporate Finance',
    description: '<p>Originate deals.</p>',
    requirements: '<p>5 years experience.</p>',
    responsibilities: '<p>Structure transactions.</p>',
    qualifications: '<p>CA(SA).</p>',
    createdAt: '2026-01-01T00:00:00Z',
    ...overrides,
  };
}

describe('diffScalarFields', () => {
  it('reports nothing when no scalar field changed', () => {
    const before = version({ jobGrade: 'P-Band' });
    const after = version({ jobGrade: 'P-Band' });

    expect(diffScalarFields(before, after)).toEqual([]);
  });

  it('flags a single changed scalar field, like jobGrade, even when nothing else changed', () => {
    const before = version({ jobGrade: 'P-Band' });
    const after = version({ jobGrade: 'M-Band' });

    const result = diffScalarFields(before, after);
    expect(result).toHaveLength(1);
    expect(result[0]).toMatchObject({ field: 'jobGrade', before: 'P-Band', after: 'M-Band' });
  });

  it('treats an absent field consistently as an empty string on both sides', () => {
    const before = version({ division: undefined });
    const after = version({ division: undefined });

    expect(diffScalarFields(before, after)).toEqual([]);
  });
});

describe('diffRichTextFields', () => {
  it('flags only the field whose text actually changed', () => {
    const before = version({ requirements: '<p>5 years experience.</p>' });
    const after = version({ requirements: '<p>8 years experience.</p>' });

    const result = diffRichTextFields(before, after);
    const requirementsDiff = result.find((r) => r.field === 'requirements')!;
    const descriptionDiff = result.find((r) => r.field === 'description')!;

    expect(requirementsDiff.changed).toBe(true);
    expect(descriptionDiff.changed).toBe(false);
  });

  it('highlights only the changed words, not the whole sentence', () => {
    const before = version({ requirements: '<p>5 years experience.</p>' });
    const after = version({ requirements: '<p>8 years experience.</p>' });

    const result = diffRichTextFields(before, after);
    const requirementsDiff = result.find((r) => r.field === 'requirements')!;
    const added = requirementsDiff.parts.filter((p) => p.added).map((p) => p.value);
    const removed = requirementsDiff.parts.filter((p) => p.removed).map((p) => p.value);

    expect(added.join('')).toContain('8');
    expect(removed.join('')).toContain('5');
    expect(added.join('')).not.toContain('experience');
  });
});

describe('diffByKey', () => {
  interface Item { key: string; value: number }
  const keyFn = (i: Item) => i.key;
  const equalFn = (a: Item, b: Item) => a.value === b.value;

  it('classifies a reordered-but-otherwise-identical list as entirely unchanged', () => {
    const before: Item[] = [{ key: 'a', value: 1 }, { key: 'b', value: 2 }];
    const after: Item[] = [{ key: 'b', value: 2 }, { key: 'a', value: 1 }];

    const result = diffByKey(before, after, keyFn, equalFn);
    expect(result.every((e) => e.kind === 'unchanged')).toBe(true);
  });

  it('classifies a genuinely new item as added, not as a replacement', () => {
    const before: Item[] = [{ key: 'a', value: 1 }];
    const after: Item[] = [{ key: 'a', value: 1 }, { key: 'b', value: 2 }];

    const result = diffByKey(before, after, keyFn, equalFn);
    expect(result.find((e) => e.key === 'b')).toMatchObject({ kind: 'added' });
    expect(result.find((e) => e.key === 'a')).toMatchObject({ kind: 'unchanged' });
  });

  it('classifies a removed item as removed', () => {
    const before: Item[] = [{ key: 'a', value: 1 }, { key: 'b', value: 2 }];
    const after: Item[] = [{ key: 'a', value: 1 }];

    const result = diffByKey(before, after, keyFn, equalFn);
    expect(result.find((e) => e.key === 'b')).toMatchObject({ kind: 'removed' });
  });

  it('classifies a same-key item with different content as changed', () => {
    const before: Item[] = [{ key: 'a', value: 1 }];
    const after: Item[] = [{ key: 'a', value: 99 }];

    const result = diffByKey(before, after, keyFn, equalFn);
    expect(result).toEqual([{ key: 'a', kind: 'changed', before: before[0], after: after[0] }]);
  });
});

describe('diffKpaSections / diffRequirements / diffCompetencies', () => {
  it('flags a KPA whose objectives changed as "changed", keyed by category+subheading', () => {
    const kpaBefore: KpaSection = { category: 'Delivery', subheading: 'Deals', objectives: ['Close 5 deals'] };
    const kpaAfter: KpaSection = { category: 'Delivery', subheading: 'Deals', objectives: ['Close 8 deals'] };
    const before = version({ keyPerformanceAreas: [kpaBefore] });
    const after = version({ keyPerformanceAreas: [kpaAfter] });

    const result = diffKpaSections(before, after);
    expect(result).toHaveLength(1);
    expect(result[0].kind).toBe('changed');
  });

  it('flags a requirement whose rating flipped as "changed"', () => {
    const before = version({
      basicRequirements: [{ category: 'WORK_EXPERIENCE', text: '5 years', rating: 'DESIRABLE' }],
    });
    const after = version({
      basicRequirements: [{ category: 'WORK_EXPERIENCE', text: '5 years', rating: 'ESSENTIAL' }],
    });

    const result = diffRequirements(before, after);
    expect(result).toHaveLength(1);
    expect(result[0].kind).toBe('changed');
  });

  it('flags a new UCF competency as "added"', () => {
    const before = version({ ucfCompetencyProfile: [] });
    const after = version({
      ucfCompetencyProfile: [{ competencyName: 'Analysing', rating: 'ESSENTIAL' }],
    });

    const result = diffCompetencies(before, after);
    expect(result).toEqual([
      { key: 'Analysing', kind: 'added', after: { competencyName: 'Analysing', rating: 'ESSENTIAL' } },
    ]);
  });
});
