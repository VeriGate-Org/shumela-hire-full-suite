import DOMPurify from 'dompurify';

/**
 * Tags/attrs a minimal bold/italic/list rich-text editor can ever emit, plus
 * h3/h4 for the Job-Profile -> Requisition flattening use case. Any HTML
 * rendered from stored content in this app must go through this allowlist —
 * there is no other sanitizer layer (no CSP is configured anywhere in the
 * stack as a backstop).
 */
const ALLOWED_TAGS = ['p', 'br', 'strong', 'b', 'em', 'i', 'ul', 'ol', 'li', 'h3', 'h4'];
const ALLOWED_ATTR: string[] = [];

/** Sanitize HTML before rendering via dangerouslySetInnerHTML. The only safe way to render stored HTML in this app. */
export function sanitizeHtmlForRender(html: string | null | undefined): string {
  if (!html) return '';
  return DOMPurify.sanitize(html, { ALLOWED_TAGS, ALLOWED_ATTR });
}

/** Strip all markup for plain-text contexts (list excerpts, character counts, audit log lines). */
export function stripHtmlToPlainText(html: string | null | undefined): string {
  if (!html) return '';
  return html.replace(/<[^>]*>/g, '').trim();
}

/**
 * Pre-existing records predate rich text and are bare plain text (newline-separated,
 * no markup at all). Converts them to the equivalent HTML so they render correctly
 * once a field's render path switches from `whitespace-pre-wrap` text to HTML.
 * Idempotent/no-op on content that already contains a block-level tag.
 */
export function wrapLegacyPlainText(content: string | null | undefined): string {
  if (!content) return '';
  if (/<(p|br|ul|ol|li|h3|h4)\b/i.test(content)) return content;
  return content
    .split(/\n{2,}/)
    .map((paragraph) => `<p>${paragraph.replace(/\n/g, '<br/>')}</p>`)
    .join('\n');
}
