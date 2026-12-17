import { diffWords, Change } from 'diff';
import { stripHtmlToPlainText } from '@/lib/richText';
import { JobProfileVersion, KpaSection, RequirementRow, CompetencyRating } from '@/types/jobProfile';

/**
 * Comparison logic for register #47 — a side-by-side compare view between two
 * {@link JobProfileVersion} rows, so HCBP can spot exactly which lines changed before
 * re-approving. Split by field shape because a single generic diff across the whole record
 * would be unreadable: scalar fields get before/after, free-text HTML gets a word diff, and the
 * three structured list fields get key-based matching so a reorder reads as unchanged, not as a
 * wholesale replace.
 */

export interface ScalarFieldDiff {
  field: string;
  label: string;
  before: string;
  after: string;
}

const SCALAR_FIELD_LABELS: Record<string, string> = {
  title: 'Title',
  department: 'Department',
  reportingTo: 'Reports To',
  division: 'Division',
  managesOthers: 'Manages Others',
  occupationalLevel: 'Occupational Level',
  jobFamily: 'Job Family',
  jobGrade: 'Job Grade',
  levelOfWork: 'Level of Work',
  criticalCoreScarceRole: 'Critical / Core / Scarce Role',
  jobAnalyst: 'Job Analyst',
  subjectMatterExperts: 'Subject Matter Experts',
  assessmentBatteryAndNorm: 'Assessment Battery and Norm',
};

function scalarValue(version: JobProfileVersion, field: string): string {
  const value = (version as unknown as Record<string, unknown>)[field];
  if (value === null || value === undefined) return '';
  return String(value);
}

/** Only fields whose value actually differs — unchanged fields are omitted, not flagged. */
export function diffScalarFields(before: JobProfileVersion, after: JobProfileVersion): ScalarFieldDiff[] {
  const entries: ScalarFieldDiff[] = [];
  for (const field of Object.keys(SCALAR_FIELD_LABELS)) {
    const beforeValue = scalarValue(before, field);
    const afterValue = scalarValue(after, field);
    if (beforeValue !== afterValue) {
      entries.push({ field, label: SCALAR_FIELD_LABELS[field], before: beforeValue, after: afterValue });
    }
  }
  return entries;
}

export type RichTextField = 'description' | 'requirements' | 'responsibilities' | 'qualifications';

export interface RichTextFieldDiff {
  field: RichTextField;
  label: string;
  changed: boolean;
  parts: Change[];
}

const RICH_TEXT_FIELDS: { field: RichTextField; label: string }[] = [
  { field: 'description', label: 'Description' },
  { field: 'requirements', label: 'Requirements' },
  { field: 'responsibilities', label: 'Responsibilities' },
  { field: 'qualifications', label: 'Qualifications' },
];

/** HTML is stripped to plain text before diffing — markup noise would otherwise dominate the diff. */
export function diffRichTextFields(before: JobProfileVersion, after: JobProfileVersion): RichTextFieldDiff[] {
  return RICH_TEXT_FIELDS.map(({ field, label }) => {
    const beforeText = stripHtmlToPlainText(before[field]);
    const afterText = stripHtmlToPlainText(after[field]);
    const parts = diffWords(beforeText, afterText);
    const changed = parts.some((part) => part.added || part.removed);
    return { field, label, changed, parts };
  });
}

export type ListChangeKind = 'added' | 'removed' | 'changed' | 'unchanged';

export interface ListDiffEntry<T> {
  key: string;
  kind: ListChangeKind;
  before?: T;
  after?: T;
}

/**
 * Key-based list diff. A naive index/array diff would read a reorder as "removed everything,
 * added everything back" — matching by a stable natural key instead means only genuinely new,
 * removed, or content-changed entries are ever flagged.
 */
export function diffByKey<T>(
  before: T[] = [],
  after: T[] = [],
  keyFn: (item: T) => string,
  equalFn: (a: T, b: T) => boolean,
): ListDiffEntry<T>[] {
  const beforeMap = new Map(before.map((item) => [keyFn(item), item]));
  const afterMap = new Map(after.map((item) => [keyFn(item), item]));
  const allKeys = new Set<string>([...beforeMap.keys(), ...afterMap.keys()]);

  const entries: ListDiffEntry<T>[] = [];
  for (const key of allKeys) {
    const beforeItem = beforeMap.get(key);
    const afterItem = afterMap.get(key);
    if (beforeItem && !afterItem) {
      entries.push({ key, kind: 'removed', before: beforeItem });
    } else if (!beforeItem && afterItem) {
      entries.push({ key, kind: 'added', after: afterItem });
    } else if (beforeItem && afterItem) {
      entries.push({
        key,
        kind: equalFn(beforeItem, afterItem) ? 'unchanged' : 'changed',
        before: beforeItem,
        after: afterItem,
      });
    }
  }
  return entries;
}

export const kpaKey = (kpa: KpaSection): string => `${kpa.category}::${kpa.subheading ?? ''}`;
export const kpaEqual = (a: KpaSection, b: KpaSection): boolean =>
  JSON.stringify(a.objectives) === JSON.stringify(b.objectives);

export const requirementKey = (r: RequirementRow): string => `${r.category}::${r.text}`;
export const requirementEqual = (a: RequirementRow, b: RequirementRow): boolean => a.rating === b.rating;

export const competencyKey = (c: CompetencyRating): string => c.competencyName;
export const competencyEqual = (a: CompetencyRating, b: CompetencyRating): boolean => a.rating === b.rating;

export function diffKpaSections(before: JobProfileVersion, after: JobProfileVersion): ListDiffEntry<KpaSection>[] {
  return diffByKey(before.keyPerformanceAreas, after.keyPerformanceAreas, kpaKey, kpaEqual);
}

export function diffRequirements(before: JobProfileVersion, after: JobProfileVersion): ListDiffEntry<RequirementRow>[] {
  return diffByKey(before.basicRequirements, after.basicRequirements, requirementKey, requirementEqual);
}

export function diffCompetencies(before: JobProfileVersion, after: JobProfileVersion): ListDiffEntry<CompetencyRating>[] {
  return diffByKey(before.ucfCompetencyProfile, after.ucfCompetencyProfile, competencyKey, competencyEqual);
}
