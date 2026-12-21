import { test, expect, Page, Route } from '@playwright/test';

/**
 * Approving a job posting on its own page, in a real browser.
 *
 * A posting is approved by somebody other than the person who raised it, and approving publishes it
 * to the channels chosen when it was raised. The server decides who is offered Approve; these tests
 * assert that the page follows that, says what approving will do, and reports a board that refused.
 *
 * The API is stubbed at the network boundary; routing, hydration and the component are real.
 */

const ID = 'post-0000-4000-8000-000000000001';

const PENDING = {
  id: ID,
  title: 'Senior Investment Analyst',
  department: 'Finance',
  status: 'PENDING_APPROVAL',
  statusDisplayName: 'Pending Approval',
  createdBy: 'recruiter-1',
  submittedBy: 'recruiter-1',
  requestedChannels: ['Internal Portal', 'PNet'],
  createdAt: '2026-12-21T08:00:00',
  submittedForApprovalAt: '2026-12-21T08:00:00',
  canBeApproved: true,
  canBeRejected: true,
};

async function open(page: Page, userId: string, posting: Record<string, unknown>, approved: Record<string, unknown> = {}) {
  await page.addInitScript(([id]) => {
    sessionStorage.setItem('jwt_token', 'e2e-token');
    sessionStorage.setItem('mock_user', JSON.stringify({
      id, name: 'E2E User', email: 'e2e@example.com', role: 'HR_MANAGER',
      permissions: ['view_dashboard', 'manage_jobs'], tenantId: 'default',
    }));
  }, [userId] as const);

  const approvals: string[] = [];
  let current: Record<string, unknown> = posting;
  const json = (route: Route, body: unknown) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });

  await page.route('**/api/**', async (route) => {
    const path = new URL(route.request().url()).pathname;
    if (path === `/api/job-postings/${ID}/approve`) {
      approvals.push(route.request().postData() ?? '');
      current = {
        ...posting, status: 'PUBLISHED', statusDisplayName: 'Published', canBeApproved: false, canBeRejected: false,
        canBeUnpublished: true, approvedAt: '2026-12-21T09:00:00', publishedAt: '2026-12-21T09:00:00',
      };
      return json(route, { ...current, ...approved });
    }
    if (path === `/api/job-postings/${ID}`) return json(route, current);
    if (path.startsWith('/api/audit') || path.includes('sourcing-requests')) return json(route, []);
    return json(route, {});
  });
  await page.goto(`/job-postings/${ID}`);
  return approvals;
}

test.beforeEach(async ({ page }) => {
  test.slow();
  page.setDefaultNavigationTimeout(90_000);
  await page.setViewportSize({ width: 1440, height: 1000 });
});

test('the approver is told which channels approving publishes to, and a board that refuses is named', async ({ page }) => {
  const approvals = await open(page, 'hr-2', PENDING, { failedChannels: ['PNet'] });

  await expect(page.getByText(/Approving publishes it to Internal Portal, PNet straight away/)).toBeVisible();
  await page.getByRole('button', { name: 'Approve', exact: true }).click();

  await expect(page.getByText('Live and accepting applications.')).toBeVisible();
  await expect(page.getByText(/Not posted to PNet/)).toBeVisible();
  expect(approvals).toEqual(['']);
});

test('the person who raised it sees that it is waiting, with nothing to approve', async ({ page }) => {
  await open(page, 'recruiter-1', { ...PENDING, canBeApproved: false, canBeRejected: false });

  await expect(page.getByText('Waiting for approval — not advertised yet.')).toBeVisible();
  await expect(page.getByText(/You raised this, so another HR Manager or Administrator decides/)).toBeVisible();
  await expect(page.getByRole('button', { name: 'Approve', exact: true })).toHaveCount(0);
  await expect(page.getByRole('button', { name: 'Reject', exact: true })).toHaveCount(0);
});
