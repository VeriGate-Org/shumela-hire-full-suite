import { sanitizeHtmlForRender, stripHtmlToPlainText, wrapLegacyPlainText } from '../richText';

describe('sanitizeHtmlForRender', () => {
  it('strips script tags entirely', () => {
    expect(sanitizeHtmlForRender('<p>Hello</p><script>alert(1)</script>')).toBe('<p>Hello</p>');
  });

  it('strips event-handler attributes', () => {
    const result = sanitizeHtmlForRender('<img src="x" onerror="alert(1)" />');
    expect(result).not.toContain('onerror');
    expect(result).not.toContain('alert');
  });

  it('strips disallowed tags like img and iframe but keeps their text content', () => {
    expect(sanitizeHtmlForRender('<iframe src="evil.com"></iframe><p>Safe</p>')).toBe('<p>Safe</p>');
  });

  it('passes allowed formatting tags through unchanged', () => {
    const html = '<p>Para</p><strong>bold</strong><em>italic</em><ul><li>one</li></ul>';
    expect(sanitizeHtmlForRender(html)).toBe(html);
  });

  it('passes h3/h4 through for the job-profile flattening case', () => {
    expect(sanitizeHtmlForRender('<h3>Section</h3><p>Body</p>')).toBe('<h3>Section</h3><p>Body</p>');
  });

  it('returns an empty string for null/undefined/empty input', () => {
    expect(sanitizeHtmlForRender(null)).toBe('');
    expect(sanitizeHtmlForRender(undefined)).toBe('');
    expect(sanitizeHtmlForRender('')).toBe('');
  });
});

describe('stripHtmlToPlainText', () => {
  it('removes all tags, leaving only text', () => {
    expect(stripHtmlToPlainText('<p>Hello <strong>world</strong></p>')).toBe('Hello world');
  });

  it('returns an empty string for null/undefined/empty input', () => {
    expect(stripHtmlToPlainText(null)).toBe('');
    expect(stripHtmlToPlainText(undefined)).toBe('');
  });
});

describe('wrapLegacyPlainText', () => {
  it('converts a bare single-line string into a paragraph', () => {
    expect(wrapLegacyPlainText('Just text')).toBe('<p>Just text</p>');
  });

  it('converts double newlines into separate paragraphs and single newlines into <br/>', () => {
    const result = wrapLegacyPlainText('Line one\nLine two\n\nSecond paragraph');
    expect(result).toBe('<p>Line one<br/>Line two</p>\n<p>Second paragraph</p>');
  });

  it('is a no-op on content that already contains a block-level tag', () => {
    const html = '<p>Already HTML</p>';
    expect(wrapLegacyPlainText(html)).toBe(html);
  });

  it('returns an empty string for null/undefined/empty input', () => {
    expect(wrapLegacyPlainText(null)).toBe('');
    expect(wrapLegacyPlainText(undefined)).toBe('');
    expect(wrapLegacyPlainText('')).toBe('');
  });
});
