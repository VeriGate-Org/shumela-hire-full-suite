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
});
