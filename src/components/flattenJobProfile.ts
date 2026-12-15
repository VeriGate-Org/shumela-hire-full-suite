import { JobProfileVersion } from '@/types/jobProfile';
import { wrapLegacyPlainText } from '@/lib/richText';

/**
 * Flattens a Job Profile version's four content fields into the single HTML blob a Requisition's
 * description field holds. Job Profile content is still plain text (no rich-text editor on that
 * form yet), so each section is wrapped via wrapLegacyPlainText before being tagged with its own
 * heading — producing valid HTML instead of a '\n'-joined "Label:\ncontent" string glued onto what
 * would otherwise become an HTML fragment.
 */
export function flattenJobProfileToHtml(v: JobProfileVersion): string {
  const sections: Array<[string, string | undefined]> = [
    ['Description', v.description],
    ['Requirements', v.requirements],
    ['Responsibilities', v.responsibilities],
    ['Qualifications', v.qualifications],
  ];
  return sections
    .filter(([, content]) => !!content?.trim())
    .map(([label, content]) => `<h4>${label}</h4>${wrapLegacyPlainText(content)}`)
    .join('');
}
