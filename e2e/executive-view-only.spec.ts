import { test, expect, Page } from '@playwright/test';

/** Executives look but do not change anything: no screen offers them a control the server refuses. */

const REQUISITION = {
  id: 'r1', jobTitle: 'Head of Risk', department: 'Risk', location: 'Johannesburg',
  salaryMin: 900000, salaryMax: 1500000,
  createdAt: '2026-12-10T08:00:00', updatedAt: '2026-12-14T08:00:00', approvals: [],
};

async function open(page: Page, role: string, path: string, status = 'PENDING_HR_APPROVAL') {
  test.slow();
  page.setDefaultNavigationTimeout(90_000);
  await page.setViewportSize({ width: 1440, height: 1200 });
  await page.addInitScript((r) => {
    sessionStorage.setItem('jwt_token', 'e2e-token');
    sessionStorage.setItem('mock_user', JSON.stringify({
      id: 'u-1', name: 'Lebo Ntuli', email: 'e2e@example.com', role: r,
      permissions: ['view_dashboard', 'view_approvals', 'view_requisitions', 'view_reports'], tenantId: 'default',
    }));
  }, role);
  await page.route('**/api/**', (route) => {
    const p = new URL(route.request().url()).pathname;
    if (p === '/api/requisitions/kpi-summary') return route.fulfill({ status: 503, body: '' });
    const requisition = { ...REQUISITION, status };
    const body = p === '/api/requisitions/summary'
      ? { countsByStatus: { [status]: 1 }, total: 1, awaitingDecision: 1, oldestWaitingDays: 8, oldestWaitingId: 'r1' }
      : p === '/api/requisitions/r1' ? requisition
        : p === '/api/requisitions' ? { content: [requisition], totalElements: 1, totalPages: 1 }
          : p.startsWith('/api/reports') ? [] : {};
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  });
  await page.goto(path);
}

const button = (page: Page, name: RegExp) => page.getByRole('button', { name });

test('a pending requisition offers an Executive nothing to do, and an HR Manager everything', async ({ page, browser }) => {
  await open(page, 'EXECUTIVE', '/requisitions/r1');
  await expect(page.getByText('This requisition is waiting on', { exact: false })).toBeVisible();
  await expect(button(page, /^(approve|reject|resend|forward|edit)/i)).toHaveCount(0);

  const hr = await (await browser.newContext()).newPage();
  await open(hr, 'HR_MANAGER', new URL('/requisitions/r1', page.url()).href);
  await expect(button(hr, /^forward/i)).toBeVisible();
  await expect(button(hr, /^approve/i)).toBeVisible();
});

for (const status of ['DRAFT', 'APPROVED']) {
  test(`a requisition in ${status} offers an Executive nothing to do`, async ({ page }) => {
    await open(page, 'EXECUTIVE', '/requisitions/r1', status);
    await expect(page.getByRole('heading', { name: 'Head of Risk' })).toBeVisible();
    await expect(button(page, /submit|mark filled|create job posting|^edit/i)).toHaveCount(0);
  });
}

test('the list, the form and the dashboard do not offer to raise anything', async ({ page }) => {
  await open(page, 'EXECUTIVE', '/requisitions');
  await expect(page.getByText('Head of Risk').first()).toBeVisible();
  await expect(button(page, /new requisition/i)).toHaveCount(0);

  await page.goto('/requisitions/new');
  await expect(page.getByText('Your role can view requisitions but not raise or edit them.')).toBeVisible();

  await page.goto('/dashboard');
  await expect(page.getByRole('heading', { name: 'Executive' })).toBeVisible();
  await expect(page.getByRole('link', { name: /new requisition/i })).toHaveCount(0);
  await expect(button(page, /create position/i)).toHaveCount(0);
});

test('an Executive can view schedules but not create one', async ({ page }) => {
  await open(page, 'EXECUTIVE', '/reports?tab=scheduler');
  await expect(page.getByRole('heading', { name: 'Report Scheduler' })).toBeVisible();
  await expect(button(page, /schedule (new|a) report/i)).toHaveCount(0);
});
