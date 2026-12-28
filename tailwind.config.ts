import type { Config } from "tailwindcss";
import colors from "tailwindcss/colors";

// IDC Navy scale (replaces violet, indigo)
const idcNavy = {
  50:  '#F0F7FB',
  100: '#DCEEF7',
  200: '#B5DCEF',
  300: '#83C3E2',
  400: '#4CA6D0',
  500: '#1B82B5',
  600: '#05527E',
  700: '#04466B',
  800: '#043A59',
  900: '#032E49',
  950: '#021F32',
};

// IDC Teal scale (replaces purple)
const idcTeal = {
  50:  '#EFFEFB',
  100: '#C8FFF5',
  200: '#92F9EA',
  300: '#53EBDA',
  400: '#21D4C4',
  500: '#008C7F',
  600: '#047469',
  700: '#065D55',
  800: '#094A44',
  900: '#0B3D39',
  950: '#042524',
};

const config: Config = {
  darkMode: 'class',
  // The full src tree, not just pages/components/app/stories — utils/enumColors.ts (and
  // services/config/types) build Tailwind class strings dynamically, and a class string that
  // appears ONLY inside one of those never-scanned files simply never gets its CSS generated.
  // "SCHEDULED" (interviewStatus: gold) rendered light-on-light in dark mode because
  // dark:bg-gold-900/dark:border-gold-700 appeared nowhere else in the old, narrower glob list —
  // only dark:text-gold-300 happened to also be written verbatim inside a scanned component, so
  // it alone generated, leaving the background stuck on its light-mode class.
  content: ["./src/**/*.{js,ts,jsx,tsx,mdx}"],
  theme: {
    // Top-level colors: spread defaults then override purple-ish scales
    colors: {
      ...colors,
      // Override all purple-family scales with IDC palette
      violet: idcNavy,
      purple: idcTeal,
      indigo: idcNavy,
      fuchsia: idcTeal,
      // IDC accent scales
      gold: {
        50:  '#FFFCF0',
        100: '#FEF6D8',
        200: '#FDEBB1',
        300: '#FBDD80',
        400: '#F6CE5E',
        500: '#F1C54B',
        600: '#D4A832',
        700: '#A8821F',
        800: '#7D5F14',
        900: '#54400D',
        950: '#362808',
      },
      teal: idcTeal,
      'idc-pink': {
        50:  '#FFF1F2',
        100: '#FFE0E3',
        200: '#FFC6CC',
        300: '#FFA0AB',
        400: '#FF6B7D',
        500: '#EE546C',
        600: '#D63050',
        700: '#B42143',
        800: '#961E3E',
        900: '#7D1D3B',
        950: '#460A1C',
      },
      shumelahire: {
        50:  '#F0F7FB',
        100: '#DCEEF7',
        200: '#B5DCEF',
        300: '#83C3E2',
        400: '#4CA6D0',
        500: '#05527E',
        600: '#04466B',
        700: '#043A59',
        800: '#032E49',
        900: '#021F32',
      },
      navy: '#0F172A',
      charcoal: '#1E293B',
      // Identity band — fixed navy plate, same in light and dark (see globals.css)
      band: 'var(--band)',
      'band-foreground': 'var(--band-foreground)',
      'band-strong': 'var(--band-strong)',
      'band-muted': 'var(--band-muted)',
      'band-faint': 'var(--band-faint)',
      'band-dim': 'var(--band-dim)',
      'band-fill': 'var(--band-fill)',
      'band-line': 'var(--band-line)',
      'band-accent': 'var(--band-accent)',
      'band-accent-fill': 'var(--band-accent-fill)',
      'band-accent-line': 'var(--band-accent-line)',
      'band-critical': 'var(--band-critical)',
      'band-positive': 'var(--band-positive)',
      // Theme-aware semantic colors using CSS variables
      background: 'var(--background)',
      foreground: 'var(--foreground)',
      card: 'var(--card)',
      'card-foreground': 'var(--card-foreground)',
      popover: 'var(--popover)',
      'popover-foreground': 'var(--popover-foreground)',
      primary: 'var(--primary)',
      'primary-foreground': 'var(--primary-foreground)',
      secondary: 'var(--secondary)',
      'secondary-foreground': 'var(--secondary-foreground)',
      muted: 'var(--muted)',
      'muted-foreground': 'var(--muted-foreground)',
      accent: 'var(--accent)',
      'accent-foreground': 'var(--accent-foreground)',
      destructive: 'var(--destructive)',
      'destructive-foreground': 'var(--destructive-foreground)',
      border: 'var(--border)',
      input: 'var(--input)',
      ring: 'var(--ring)',
      cta: 'var(--cta)',
      'cta-foreground': 'var(--cta-foreground)',
      'cta-on-surface': 'var(--cta-on-surface)',
      'success-on-tint': 'var(--success-on-tint)',
      'warning-on-tint': 'var(--warning-on-tint)',
      'error-on-tint': 'var(--error-on-tint)',
      'accent-gold-on-tint': 'var(--accent-gold-on-tint)',
      'cta-hover': 'var(--cta-hover)',
      'cta-border': 'var(--cta-border)',
      link: 'var(--link)',
      'link-hover': 'var(--link-hover)',
      // Semantic surface tints
      'surface-navy': 'var(--surface-navy)',
      'surface-teal': 'var(--surface-teal)',
      'surface-gold': 'var(--surface-gold)',
      'surface-pink': 'var(--surface-pink)',
      'icon-bg-navy': 'var(--icon-bg-navy)',
      'icon-bg-teal': 'var(--icon-bg-teal)',
      'icon-bg-gold': 'var(--icon-bg-gold)',
      'icon-bg-pink': 'var(--icon-bg-pink)',
      'accent-navy': 'var(--accent-navy)',
      'accent-teal': 'var(--accent-teal)',
      'accent-gold': 'var(--accent-gold)',
      'accent-pink': 'var(--accent-pink)',
      // Status colors
      error: 'var(--error)',
      'error-bg': 'var(--error-bg)',
      success: 'var(--success)',
      'success-bg': 'var(--success-bg)',
      warning: 'var(--warning)',
      'warning-bg': 'var(--warning-bg)',
      // Gray/slate via CSS variables for dark mode auto-flip
      gray: {
        50:  'var(--tw-gray-50)',
        100: 'var(--tw-gray-100)',
        200: 'var(--tw-gray-200)',
        300: 'var(--tw-gray-300)',
        400: 'var(--tw-gray-400)',
        500: 'var(--tw-gray-500)',
        600: 'var(--tw-gray-600)',
        700: 'var(--tw-gray-700)',
        800: 'var(--tw-gray-800)',
        900: 'var(--tw-gray-900)',
        950: 'var(--tw-gray-950)',
      },
      slate: {
        50:  'var(--tw-slate-50)',
        100: 'var(--tw-slate-100)',
        200: 'var(--tw-slate-200)',
        300: 'var(--tw-slate-300)',
        400: 'var(--tw-slate-400)',
        500: 'var(--tw-slate-500)',
        600: 'var(--tw-slate-600)',
        700: 'var(--tw-slate-700)',
        800: 'var(--tw-slate-800)',
        900: 'var(--tw-slate-900)',
        950: 'var(--tw-slate-950)',
      },
    },
    extend: {
      fontFamily: {
        sans: ['var(--font-manrope)', 'Manrope', 'system-ui', 'sans-serif'],
        mono: ['var(--font-mono)', 'JetBrains Mono', 'monospace'],
      },
      borderRadius: {
        control: '8px',
        card: '12px',
        button: '9999px',
      },
      boxShadow: {
        sm: '0 2px 5px rgba(50, 50, 93, 0.12), 0 1px 3px rgba(0, 0, 0, 0.08)',
        md: '0 4px 10px rgba(50, 50, 93, 0.12), 0 2px 5px rgba(0, 0, 0, 0.08)',
        lg: '0 10px 20px rgba(50, 50, 93, 0.12), 0 5px 10px rgba(0, 0, 0, 0.08)',
        xl: '0 15px 35px rgba(50, 50, 93, 0.14), 0 5px 15px rgba(0, 0, 0, 0.08)',
      },
    },
  },
  plugins: [require('@tailwindcss/typography')],
} satisfies Config;

export default config;
