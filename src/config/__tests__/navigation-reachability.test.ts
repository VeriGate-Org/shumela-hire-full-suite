import fs from 'fs';
import path from 'path';
import { navigationRegistry, SINGLE_LINK_SECTIONS } from '../navigationRegistry';
import { rolePermissions } from '../permissions';

/**
 * Every page a person is meant to work in has a way in.
 *
 * <p>The Approval Centre shipped in v2.2.0 with <b>no navigation entry</b>. It was reachable only
 * by typing the URL or through a link on the Workflow screen — so a recruiter with nine approvals
 * waiting had no way to discover the queue built for exactly that. The page was tested, the
 * endpoint was tested, and nothing asked whether anyone could find it.
 *
 * <p>These tests are cheap and would have caught it. When first written they also found two menu
 * entries pointing at pages that never existed — Employee Reports and Announcements — which were
 * carried as exemptions for one release and have since been removed. No exemptions remain, and a
 * new one should be a deliberate decision rather than a way to make this file pass.
 */

/** Routes that deliberately have no menu entry, with the reason. */
const INTENTIONALLY_UNLISTED: Record<string, string> = {
  'analytics/reports': 'Redirects to /reports?tab=create — the builder lives there now.',
  'reports/scheduled': 'Redirects to /reports?tab=scheduler — the scheduler lives there now.',
  'job-postings/[id]': 'Reached from the job postings list, not the menu.',
  'internal/jobs/[id]': 'Reached from the internal jobs list.',
  'internal/apply/[requisitionId]': 'Reached from an internal job.',
  'requisitions/[id]': 'Reached from the requisitions list.',
  'requisitions/new': 'A create form, reached from the list.',
  'job-postings/new': 'A create form, reached from the list.',
};

describe('the approvals queue is reachable', () => {
  it('has a navigation entry', () => {
    const entry = navigationRegistry.find((item) => item.href === '/approvals');

    expect(entry).toBeDefined();
    expect(entry?.label).toBe('Approvals');
  });

  it('is offered to exactly the roles the endpoint admits', () => {
    // PendingApprovalsController: hasAnyRole('ADMIN','HR_MANAGER','RECRUITER','HIRING_MANAGER',
    // 'EXECUTIVE'). A menu entry wider than the endpoint sends people to a refusal; narrower, and
    // somebody who may approve cannot find their queue.
    const admitted = ['ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'EXECUTIVE', 'HR_ADMINISTRATOR'];

    for (const role of admitted) {
      expect(rolePermissions[role as keyof typeof rolePermissions]).toContain('view_approvals');
    }

    const others = Object.keys(rolePermissions).filter((role) => !admitted.includes(role));
    for (const role of others) {
      expect(rolePermissions[role as keyof typeof rolePermissions]).not.toContain('view_approvals');
    }
  });
});

describe('every menu entry points at a page that exists', () => {
  it.each(navigationRegistry.filter((e) => e.href.startsWith('/') && !e.href.includes('[')))(
    '$label → $href',
    (entry) => {
      // A menu item pointing at a route that was renamed or removed is a dead end that looks like
      // a feature.
      const segments = entry.href.replace(/^\//, '').split('/');
      const base = path.join(process.cwd(), 'src', 'app', '(app)', ...segments);

      const exists =
        fs.existsSync(`${base}/page.tsx`) ||
        fs.existsSync(`${base}.tsx`) ||
        fs.existsSync(`${base}/ClientPage.tsx`);

      expect(exists).toBe(true);
    },
  );
});

describe('the analytics section is reachable', () => {
  it('lists any analytics or reports page with neither a menu entry nor a stated reason', () => {
    // Eleven of these sixteen screens were built, wired to endpoints that exist, and absent from
    // the menu — the Approval Centre problem at eleven times the size. This is the assertion that
    // stops it happening again.
    const appDir = path.join(process.cwd(), 'src', 'app', '(app)');
    const linked = new Set(navigationRegistry.map((entry) => entry.href.replace(/^\//, '')));

    const analytics = [
      'analytics', 'analytics/attendance', 'analytics/compliance', 'analytics/engagement',
      'analytics/hr-overview', 'analytics/reports', 'analytics/training',
      'analytics/workforce-planning', 'executive/reports', 'leave/analytics',
      'performance-analytics', 'reports', 'reports/export', 'reports/scheduled',
      'training/analytics',
    ];

    const orphaned = analytics.filter((route) => {
      const hasPage = fs.existsSync(path.join(appDir, ...route.split('/'), 'page.tsx'));
      return hasPage && !linked.has(route) && !(route in INTENTIONALLY_UNLISTED);
    });

    expect(orphaned).toEqual([]);
  });

  it('has only one performance analytics page', () => {
    // Two existed, both exporting PerformanceAnalyticsPage and both calling
    // getPerformanceAnalytics from the same service. The richer of the two was the unreachable one.
    expect(
      fs.existsSync(path.join(process.cwd(), 'src', 'app', '(app)', 'performance', 'analytics')),
    ).toBe(false);
  });
});

describe('pages that exist have a way in', () => {
  it('lists any recruitment page with neither a menu entry nor a stated reason', () => {
    const appDir = path.join(process.cwd(), 'src', 'app', '(app)');
    const linked = new Set(navigationRegistry.map((entry) => entry.href.replace(/^\//, '')));

    // Only the recruitment module, which is the part that has been through the redesign and whose
    // surface is known. Widening this to the whole product would report every screen at once and
    // stop being read.
    const recruitment = [
      'approvals', 'agencies', 'applicants', 'applications', 'interviews', 'job-postings',
      'job-templates', 'offers', 'pipeline', 'requisitions', 'salary-recommendations',
      'talent-pools', 'internal/jobs',
    ];

    const orphaned = recruitment.filter((route) => {
      const hasPage = fs.existsSync(path.join(appDir, ...route.split('/'), 'page.tsx'));
      return hasPage && !linked.has(route) && !(route in INTENTIONALLY_UNLISTED);
    });

    expect(orphaned).toEqual([]);
  });
});

describe('AI Tools was removed, not just hidden', () => {
  it('has no navigation entry or section left behind', () => {
    expect(navigationRegistry.find((entry) => entry.id === 'ai-tools')).toBeUndefined();
    expect(navigationRegistry.some((entry) => (entry.section as string) === 'workflow')).toBe(false);
  });
});

describe('a single-link section is a destination, not a container', () => {
  it('holds exactly one navigation entry each', () => {
    // SINGLE_LINK_SECTIONS makes ModernSidebar render the rail icon as a direct link to that one
    // entry instead of a panel toggle. A second entry in the same section would be silently
    // unreachable, the same way Recruitment's items behind a one-child icon once were.
    for (const section of SINGLE_LINK_SECTIONS) {
      const entries = navigationRegistry.filter((entry) => entry.section === section);
      expect(entries).toHaveLength(1);
    }
  });

  it('includes Administration and Help Center, which each cost an extra click before this fix', () => {
    expect(SINGLE_LINK_SECTIONS.has('administration')).toBe(true);
    expect(SINGLE_LINK_SECTIONS.has('system')).toBe(true);
  });

  it('renders the item\'s own icon, not the section\'s generic one', () => {
    // Help Center's section-level icon is the generic System gear (Cog6ToothIcon); its own entry
    // icon is a question mark. Rendering SECTION_ICONS[section] here showed the wrong one — the
    // bug only stayed invisible for AI Tools because that section's icon happened to match its
    // one item's icon by coincidence.
    const code = fs.readFileSync(
      path.join(process.cwd(), 'src', 'components', 'ModernSidebar.tsx'),
      'utf8',
    );
    const singleLinkBranch = code.slice(code.indexOf('if (single) {'), code.indexOf('const Icon = SECTION_ICONS[section];'));

    expect(singleLinkBranch).toContain('const ItemIcon = item.icon;');
    expect(singleLinkBranch).toContain('<ItemIcon');
    expect(singleLinkBranch).not.toContain('SECTION_ICONS[section]');
  });
});
