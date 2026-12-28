import { readdirSync, readFileSync, statSync } from 'fs';
import { join, relative } from 'path';

/**
 * The ink on an outline CTA has to match what is actually behind it.
 *
 * <p>`--cta-foreground` (#032E49 navy, in both themes) is the ink for sitting **on** the gold fill.
 * `--cta-on-surface` is the ink for sitting on the page: navy in light mode, **gold in dark**. An
 * outline button at rest has no fill behind it, so it needs the second one.
 *
 * <p>Seven controls used the first. In dark mode that is navy text on a navy card, and the button
 * renders as an empty gold outline with nothing in it — which is how Arthur found it, on the
 * psychometric card's "Request Assessment". All four states of that flow had it, plus the shared
 * action classes in `VerificationStatusSummary`.
 *
 * <p>`globals.css` has carried the explanation since `.btn-primary` was written:
 * <em>"Not --cta-foreground: that is the ink for sitting ON the gold, and it only becomes correct
 * on :hover below, once the fill is actually there."</em> The comment was right and the hand-rolled
 * copies did not follow it, which is the argument for checking it mechanically instead.
 *
 * <p>Reads the source rather than rendering, in the style of `modalOverlayRatchet.test.ts` and the
 * AI registry test: the fault being guarded against is a class string existing at all.
 */

const SRC = join(process.cwd(), 'src');

function sourceFiles(dir: string): string[] {
  return readdirSync(dir).flatMap((entry) => {
    const full = join(dir, entry);
    if (statSync(full).isDirectory()) {
      return entry === '__tests__' ? [] : sourceFiles(full);
    }
    return /\.(tsx?|css)$/.test(entry) ? [full] : [];
  });
}

/** Class attributes and class-name constants, one per match, with comments stripped. */
function classStrings(source: string): string[] {
  const withoutComments = source
    .replace(/\/\*[\s\S]*?\*\//g, '')
    .replace(/(^|[^:])\/\/.*$/gm, '$1');
  return [...withoutComments.matchAll(/'([^']*)'|"([^"]*)"|`([^`]*)`/g)]
    .map((m) => m[1] ?? m[2] ?? m[3] ?? '')
    .filter((s) => s.includes('text-cta-foreground'));
}

/**
 * An ink declaration is wrong when it applies `text-cta-foreground` in a state that has no gold
 * behind it.
 *
 * <p>Two shapes, both seen in the wild:
 * <ul>
 *   <li>resting `text-cta-foreground` on a `bg-transparent` control — nothing behind it until hover;</li>
 *   <li>`hover:text-cta-foreground` on a control whose hover paints no fill, only a border.</li>
 * </ul>
 */
function offences(classString: string): string[] {
  const found: string[] = [];
  const transparent = /\bbg-transparent\b/.test(classString);
  const restingOnGoldInk = /(^|\s)text-cta-foreground(\s|$)/.test(classString);
  const hoverFills = /\bhover:bg-(cta|band-accent)\b/.test(classString);
  const hoverOnGoldInk = /\bhover:text-cta-foreground\b/.test(classString);

  if (transparent && restingOnGoldInk) {
    found.push('resting text-cta-foreground on a transparent control');
  }
  if (hoverOnGoldInk && !hoverFills) {
    found.push('hover:text-cta-foreground with no hover fill behind it');
  }
  return found;
}

describe('outline CTA ink matches the surface behind it', () => {
  it('no control uses the on-gold ink where there is no gold', () => {
    const problems: string[] = [];

    for (const file of sourceFiles(SRC)) {
      for (const classString of classStrings(readFileSync(file, 'utf8'))) {
        for (const offence of offences(classString)) {
          problems.push(`${relative(process.cwd(), file)}: ${offence}`);
        }
      }
    }

    // If this fails: use text-cta-on-surface for the resting state, and keep
    // hover:text-cta-foreground only where hover actually paints hover:bg-cta.
    expect(problems).toEqual([]);
  });

  it('recognises the two shapes it is meant to catch, so the check is not vacuous', () => {
    expect(
      offences('w-full border-2 border-cta bg-transparent text-cta-foreground hover:bg-cta hover:text-cta-foreground'),
    ).toContain('resting text-cta-foreground on a transparent control');

    expect(
      offences('border-dashed border-muted-foreground bg-transparent text-muted-foreground hover:border-cta hover:text-cta-foreground'),
    ).toContain('hover:text-cta-foreground with no hover fill behind it');
  });

  it('allows the on-gold ink exactly where the gold is', () => {
    // Filled at rest: the ink genuinely sits on gold.
    expect(offences('bg-cta text-cta-foreground hover:bg-cta-hover')).toEqual([]);
    // Transparent at rest, filled on hover: on-surface ink now, on-gold ink once filled.
    expect(
      offences('border-2 border-cta bg-transparent text-cta-on-surface hover:bg-cta hover:text-cta-foreground'),
    ).toEqual([]);
    // The identity band paints its own accent on hover, which is also a real fill.
    expect(
      offences('border-2 border-band-accent bg-transparent text-band-accent hover:bg-band-accent hover:text-cta-foreground'),
    ).toEqual([]);
  });
});
