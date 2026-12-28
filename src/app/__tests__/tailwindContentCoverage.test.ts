import fs from 'fs';
import path from 'path';

/**
 * The "SCHEDULED" interview-status badge rendered light-on-light in dark mode.
 * `enumColors.ts` (under `src/utils/`) builds its pill classes as plain string literals, and
 * Tailwind's `content` config used to list only `src/pages`, `src/components`, `src/app` and
 * `src/stories` — so a class written ONLY inside `enumColors.ts` never got its CSS generated,
 * unless the exact same class string happened to also appear, by coincidence, somewhere inside
 * one of the scanned directories. `dark:text-gold-300` survived that way; `dark:bg-gold-900` and
 * `dark:border-gold-700` did not, so the badge kept its light-mode background while its text
 * (generated after all) flipped to a dark-mode colour — light background, light text.
 *
 * `src/services`, `src/config` and `src/types` build Tailwind class strings the same way and were
 * equally exposed. The fix is scanning the whole `src` tree rather than four named subfolders;
 * this pins that so a future narrowing of the glob (e.g. "only scan what we actually render")
 * can't quietly reintroduce the same class of bug.
 */
describe('tailwind content coverage', () => {
  const configSrc = fs.readFileSync(
    path.join(process.cwd(), 'tailwind.config.ts'),
    'utf8',
  );

  // Directories confirmed (at the time this test was written) to build Tailwind class name
  // strings outside any component render — i.e. the ones a narrow content glob would starve.
  const DYNAMIC_CLASS_DIRS = ['utils', 'services', 'config', 'types'];

  it('scans the whole src tree, not a hand-picked subset', () => {
    expect(configSrc).toMatch(/content:\s*\[\s*["']\.\/src\/\*\*\/\*/);
  });

  it.each(DYNAMIC_CLASS_DIRS)('covers src/%s, which builds Tailwind classes dynamically', (dir) => {
    const full = path.join(process.cwd(), 'src', dir);
    expect(fs.existsSync(full)).toBe(true);
    // A glob of exactly "./src/**/*.{...}" covers every one of these by construction; if the glob
    // is ever narrowed again, this makes the reviewer confirm the narrower list still includes it.
    expect(configSrc).toMatch(/content:\s*\[\s*["']\.\/src\/\*\*\/\*/);
  });
});
