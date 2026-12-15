import { flattenJobProfileToHtml } from '../flattenJobProfile';
import { JobProfileVersion } from '@/types/jobProfile';

function version(overrides: Partial<JobProfileVersion> = {}): JobProfileVersion {
  return {
    versionNumber: 1,
    description: '',
    requirements: '',
    responsibilities: '',
    qualifications: '',
    ...overrides,
  } as JobProfileVersion;
}

describe('flattenJobProfileToHtml', () => {
  it('gives each present section its own heading', () => {
    const html = flattenJobProfileToHtml(version({
      description: 'Build things.',
      requirements: 'Five years experience.',
    }));

    expect(html).toContain('<h4>Description</h4>');
    expect(html).toContain('<h4>Requirements</h4>');
    expect(html).not.toContain('<h4>Responsibilities</h4>');
    expect(html).not.toContain('<h4>Qualifications</h4>');
  });

  it('omits sections that are absent or blank entirely, rather than an empty heading', () => {
    const html = flattenJobProfileToHtml(version({ description: 'Build things.', requirements: '   ' }));

    expect(html).not.toContain('Requirements');
  });

  it('wraps legacy plain-text content as HTML paragraphs under each heading', () => {
    const html = flattenJobProfileToHtml(version({ description: 'Line one\nLine two' }));

    expect(html).toBe('<h4>Description</h4><p>Line one<br/>Line two</p>');
  });

  it('returns an empty string when every section is blank', () => {
    expect(flattenJobProfileToHtml(version())).toBe('');
  });
});
