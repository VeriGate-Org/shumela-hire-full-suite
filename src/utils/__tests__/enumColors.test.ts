import { PILL_VARIANTS, getEnumColor } from '@/utils/enumColors';

/**
 * A pill's "COMPLETED" label was reported unreadable in dark mode. Root cause: the `gray`
 * variant carried an explicit `dark:bg-gray-800 dark:border-gray-600` on top of the plain
 * `bg-gray-100 text-gray-700 border-gray-300` base. `gray` and `slate` are the two Tailwind
 * scales `globals.css` redeclares with their shades INVERTED under dark mode, so the base
 * classes already render correctly in both themes with no `dark:` prefix — `gray-800` inverts
 * to a near-white `#F1F5F9`, so the explicit override put the pill's background and (also
 * auto-inverted) text both light: light-on-light. `themeContrastRatchet.test.ts` guards this
 * scale codebase-wide; this pins the specific fix on the pill variants themselves.
 */
describe('PILL_VARIANTS gray/slate dark mode contrast', () => {
  it('gray and slate carry no dark: override at all — the inverted scale handles both themes', () => {
    expect(PILL_VARIANTS.gray).toBe('bg-gray-100 text-gray-700 border-gray-300');
    expect(PILL_VARIANTS.slate).toBe('bg-slate-100 text-slate-700 border-slate-300');
  });

  it('every non-inverted variant still carries its own dark: overrides', () => {
    const nonInverted = Object.entries(PILL_VARIANTS).filter(([key]) => key !== 'gray' && key !== 'slate');
    for (const [, classes] of nonInverted) {
      expect(classes).toMatch(/dark:(?:bg|text)-/);
    }
  });

  it('a domain/value with no color mapping still falls back to the dark-mode-safe gray', () => {
    expect(getEnumColor('interviewRound', 'SECOND')).toBe('bg-gray-100 text-gray-700 border-gray-300');
  });
});
