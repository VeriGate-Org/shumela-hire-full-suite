import { test, expect, Page, Route } from '@playwright/test';

/**
 * The page a posting lands on after Publish (/job-postings/{id}), in a real browser.
 *
 * Fixtures are shaped like what the dev API returned for a posting published from a requisition:
 * the check list is a JSON array string, audit details lead with "Title (ID: uuid)", and every
 * timestamp is a zone-less UTC LocalDateTime.
 */

const ID = '9f9fd555-e762-49a2-a435-b50cbefce110';
const REQ = 'db2fad0e-be14-4def-974c-dc1c26cff884';
const TITLE = 'Senior Human Capital Business Partner';

const POSTING = {
  id: ID,
  title: TITLE,
  department: 'Human Capital',
  location: 'Johannesburg',
  status: 'PUBLISHED',
  statusDisplayName: 'Published',
  requisitionId: REQ,
  requiredCheckTypes: '["ID_VERIFICATION","CRIMINAL_CHECK","QUALIFICATION_VERIFICATION","CREDIT_CHECK","REFERENCE_CHECK"]',
  enforceCheckCompletion: false,
  createdAt: '2026-12-20T20:34:04.875243144',
  approvedAt: '2026-12-20T20:34:04.879319775',
  publishedAt: '2026-12-20T20:34:04.903479885',
  approvalNotes: `Approved through requisition '${TITLE}' (${REQ}), approved 2026-12-20`,
  viewsCount: 0,
  applicationsCount: 0,
};

const TRAIL = [
  {
    id: 'a1', action: 'JOB_POSTING_CREATED', userName: 'Priya Naidoo', timestamp: '2026-12-20T20:34:04.886047766',
    details: `${TITLE} (ID: ${ID}) from requisition ${REQ}`,
  },
  {
    id: 'a2', action: 'JOB_POSTING_APPROVED', userName: 'Priya Naidoo', timestamp: '2026-12-20T20:34:04.891047974',
    details: `${TITLE} (ID: ${ID}): Approved through requisition '${TITLE}' (${REQ}), approved 2026-12-20`,
  },
  {
    id: 'a3', action: 'JOB_POSTING_PUBLISHED', userName: 'Priya Naidoo', timestamp: '2026-12-20T20:34:04.959058744',
    details: `${TITLE} (ID: ${ID})`,
  },
];

async function signIn(page: Page) {
  await page.addInitScript(() => {
    sessionStorage.setItem('jwt_token', 'e2e-token');
    sessionStorage.setItem('mock_user', JSON.stringify({
      id: 'e2e-user', name: 'Priya Naidoo', email: 'e2e@example.com', role: 'RECRUITER',
      permissions: ['view_dashboard', 'manage_jobs', 'manage_requisitions'], tenantId: 'default',
    }));
  });
}

async function stubApi(page: Page) {
  const json = (route: Route, body: unknown) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  await page.route('**/api/**', async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === `/api/job-postings/${ID}`) return json(route, POSTING);
    if (path === `/api/audit/entity/JOB_POSTING/${ID}`) return json(route, TRAIL);
    if (path.startsWith('/api/job-boards') || path.startsWith('/api/agencies')) return json(route, []);
    return json(route, {});
  });
}

test.use({ timezoneId: 'Africa/Johannesburg' });

test.beforeEach(async ({ page }) => {
  test.slow();
  page.setDefaultNavigationTimeout(90_000);
  await page.setViewportSize({ width: 1440, height: 1100 });
  await signIn(page);
  await stubApi(page);
  await page.goto(`/job-postings/${ID}`);
});

test('verification checks read as a list of names, not the stored JSON', async ({ page }) => {
  const section = page.getByRole('region', { name: /verification required/i });
  // Each item leads with a decorative tick, so match the name rather than the whole text.
  await expect(section.getByRole('listitem')).toHaveText([
    /Id verification$/, /Criminal check$/, /Qualification verification$/, /Credit check$/, /Reference check$/,
  ]);
  await expect(section).not.toContainText('[');
  await expect(section).not.toContainText('"');
});

test('the audit trail shows local time and no raw ids', async ({ page }) => {
  const audit = page.getByRole('region', { name: /audit trail/i });
  await expect(audit.getByRole('listitem')).toHaveCount(3);
  // Stored 20:34 UTC; it happened at 22:34 in Johannesburg.
  await expect(audit).toContainText('Priya Naidoo · 20 Dec 2026, 22:34');
  await expect(audit).not.toContainText('20:34');
  await expect(audit).toContainText(`Approved through requisition '${TITLE}', approved 2026-12-20`);
  await expect(audit).not.toContainText(ID);
  await expect(audit).not.toContainText(REQ);
});

test('no raw ids in the heading or the approval notes', async ({ page }) => {
  await expect(page.getByText('From an approved requisition').first()).toBeVisible();
  await expect(page.getByText(`Approved through requisition '${TITLE}', approved 2026-12-20`).first()).toBeVisible();
  await expect(page.locator('main')).not.toContainText(REQ);
});
