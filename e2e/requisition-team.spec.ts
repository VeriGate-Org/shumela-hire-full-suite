import { test, expect, Page, Route } from '@playwright/test';

/**
 * The Team field: on the requisition form, and on the requisition itself, where it can still be
 * changed after submission. The API is stubbed at the network boundary.
 */

const ID = 'req-0000-4000-8000-000000000001';

const REQUISITION = {
  id: ID,
  status: 'DRAFT',
  jobTitle: 'Talent Acquisition Manager',
  department: 'Human Capital Business Partners',
  location: 'Cape Town',
  employmentType: 'FULL_TIME',
  salaryMin: 460000,
  salaryMax: 560000,
  description: '<p>Leads recruitment for the Western Cape office.</p>',
  justification: 'Replacing a resignation.',
  createdAt: '2026-11-02T08:00:00',
  updatedAt: '2026-11-02T08:00:00',
  approvalHistory: [],
  teamMemberIds: ['adm-1', 'gone-1'],
};

const NALEDI = { id: 'adm-1', name: 'Naledi Botha', email: 'naledi@example.com', role: 'HR Administrator' };
const ZANELE = { id: 'adm-2', name: 'Zanele Dube', email: 'zanele@example.com', role: 'HR Administrator' };
const PETER = { id: 'line-1', name: 'Peter Adams', email: 'peter@example.com', role: 'Line Manager' };
const GONE = { id: 'gone-1', name: 'Karabo Molefe', email: 'karabo@example.com', role: 'Recruiter' };
const CANDIDATES = [NALEDI, PETER, ZANELE];

async function setUp(page: Page, role: string, status: string) {
  await page.addInitScript((r) => {
    sessionStorage.setItem('jwt_token', 'e2e-token');
    sessionStorage.setItem('mock_user', JSON.stringify({
      id: 'me-1', name: 'Sipho Dlamini', email: 'me@example.com', role: r,
      permissions: ['view_dashboard', 'view_requisitions', 'manage_requisitions'], tenantId: 'default',
    }));
  }, role);
  const saved: string[][] = [];
  const record = { ...REQUISITION, status };
  const json = (route: Route, body: unknown) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  await page.route('**/api/**', (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === `/api/requisitions/${ID}/team`) {
      if (route.request().method() !== 'PUT') return json(route, [NALEDI, GONE]);
      const ids: string[] = JSON.parse(route.request().postData() ?? '{}').teamMemberIds;
      saved.push(ids);
      return json(route, ids.map((id) => [...CANDIDATES, GONE].find((p) => p.id === id)));
    }
    if (path === '/api/requisitions/team-candidates') return json(route, CANDIDATES);
    if (path === `/api/requisitions/${ID}`) return json(route, record);
    if (path === '/api/lookups' || path === '/api/requisitions/kpi-summary') return route.fulfill({ status: 503, body: '' });
    if (path === '/api/departments/names') return json(route, ['Human Capital Business Partners']);
    if (/interviewers|departments|background-checks|assigned-recruiters|audit/.test(path)) return json(route, []);
    return json(route, {});
  });
  return saved;
}

test.beforeEach(async ({ page }) => {
  test.slow();
  page.setDefaultNavigationTimeout(90_000);
  await page.setViewportSize({ width: 1440, height: 1100 });
});

test('the form picks a team by name or role, and shows it on the review', async ({ page }) => {
  await setUp(page, 'RECRUITER', 'DRAFT');
  await page.goto(`/requisitions/new?edit=${ID}`);

  const field = page.getByRole('button', { name: 'Team', exact: true });
  await expect(page.getByRole('button', { name: 'Remove Naledi Botha' })).toBeVisible();
  await page.getByRole('button', { name: 'Remove No longer available' }).click();

  await field.click();
  const search = page.getByRole('textbox', { name: 'Search by name, role or email' });
  await search.fill('hr administrator');
  const list = page.getByRole('listbox');
  await expect(list.getByRole('checkbox')).toHaveCount(2);
  await list.getByRole('checkbox', { name: /Zanele Dube/ }).check();
  await search.fill('peter');
  await list.getByRole('checkbox').check();
  await page.screenshot({ path: test.info().outputPath('form.png') });
  await page.keyboard.press('Escape');

  const next = page.getByRole('button', { name: /^next/i });
  for (let step = 0; step < 4; step += 1) await next.click();
  await expect(page.getByTestId('requisition-review')).toContainText('Naledi Botha, Zanele Dube, Peter Adams');
});

test('the team can still be changed once the requisition is approved', async ({ page }) => {
  const saved = await setUp(page, 'RECRUITER', 'APPROVED');
  await page.goto(`/requisitions/${ID}`);

  const panel = page.getByTestId('requisition-team');
  await expect(panel).toContainText('Naledi Botha');
  await panel.getByRole('button', { name: 'Edit team' }).click();

  // Someone who can no longer be picked is still named, and stays unless removed.
  await expect(panel.getByRole('button', { name: 'Remove Karabo Molefe' })).toBeVisible();
  await panel.getByRole('button', { name: 'Team', exact: true }).click();
  await panel.getByRole('checkbox', { name: /Zanele Dube/ }).check();
  await page.screenshot({ path: test.info().outputPath('edit.png'), fullPage: true });
  await page.keyboard.press('Escape');
  await panel.getByRole('button', { name: 'Save team' }).click();

  await expect(panel.getByRole('button', { name: 'Edit team' })).toBeVisible();
  await expect(panel).toContainText('Zanele Dube');
  expect(saved).toEqual([['adm-1', 'gone-1', 'adm-2']]);
  await page.screenshot({ path: test.info().outputPath('saved.png'), fullPage: true });
});

for (const role of ['HR_ADMINISTRATOR', 'EXECUTIVE']) {
  test(`${role} sees the team but cannot change it`, async ({ page }) => {
    await setUp(page, role, 'APPROVED');
    await page.goto(`/requisitions/${ID}`);
    const panel = page.getByTestId('requisition-team');
    await expect(panel).toContainText('Naledi Botha');
    await expect(panel.getByRole('button', { name: 'Edit team' })).toHaveCount(0);
  });
}
