import { render, screen } from '@testing-library/react';
import RichTextEditor from '../RichTextEditor';

/**
 * Kept shallow (prop/callback contract only) rather than simulating real typing/selection —
 * Tiptap/ProseMirror editing gestures are known to be flaky under jsdom's contentEditable support,
 * and this codebase doesn't do deep component-render testing elsewhere either.
 */
describe('RichTextEditor', () => {
  it('renders the toolbar and the initial content', () => {
    render(<RichTextEditor value="<p>Hello</p>" onChange={() => {}} />);
    expect(screen.getByRole('button', { name: 'Bold' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Italic' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Bullet list' })).toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Numbered list' })).toBeInTheDocument();
    expect(screen.getByText('Hello')).toBeInTheDocument();
  });

  it('disables every toolbar button when disabled', () => {
    render(<RichTextEditor value="<p>Hello</p>" onChange={() => {}} disabled />);
    expect(screen.getByRole('button', { name: 'Bold' })).toBeDisabled();
    expect(screen.getByRole('button', { name: 'Italic' })).toBeDisabled();
  });

  it('inverts its typography for dark mode, not just its background', () => {
    // Typed content ("Join our dynamic team at...", a job-ad template body; "xddsdsd", someone
    // just typing) rendered unreadable in dark mode. The card background correctly flips
    // (bg-white dark:bg-charcoal), but the text inside is governed by Tailwind Typography's
    // `prose` class, which is light-mode-calibrated on its own and needs `dark:prose-invert` to
    // flip its ink — a different mechanism from the --tw-gray-* inversion trick, and easy to miss
    // since the card itself looked fine.
    const { container } = render(<RichTextEditor value="<p>Hello</p>" onChange={() => {}} />);
    const editable = container.querySelector('.ProseMirror');
    expect(editable).not.toBeNull();
    expect(editable!.className).toContain('prose');
    expect(editable!.className).toContain('dark:prose-invert');
  });

  it('carries no stray dark: override on the inverted gray/slate scale', () => {
    // gray/slate are inverted for dark mode in globals.css, so a plain gray-200/gray-700 class
    // already adapts with no dark: prefix — the border, toolbar divider and hover state here had
    // one anyway, which (as with register #132/#133) puts the "dark" variant at a near-white
    // shade instead of a near-black one.
    const { container } = render(<RichTextEditor value="<p>Hello</p>" onChange={() => {}} />);
    expect(container.innerHTML).not.toMatch(/dark:(?:bg|border|hover:bg)-(?:gray|slate)-\d+/);
  });
});
