import { test, expect, Page } from '@playwright/test';

/**
 * The Approvals page for someone who raises requests but decides none of them: a Recruiter.
 *
 * Their queue is empty, because nothing waits on their decision, and their own requisitions are
 * listed separately with who each one is waiting on. The fixture mirrors the three Human Capital
 * Business Partner requisitions pending HR approval on dev.
 */

const RESULT = {
  items: [],
  raisedByYou: [
    {
      id: '41acfdaa-f43c-40d7-9b18-748a508e604f', kind: 'REQUISITION', title: 'Human Capital Business Partner',
      subtitle: 'Human Capital Business Partners', waitingSince: '2026-12-16T07:42:28',
      stage: 'PENDING_HR_APPROVAL', stakeAmount: 60000, stakeLabel: 'band ceiling', assignment: 'UNCONFIRMED',
      waitingOn: 'HR approval · Sipho Dlamini',
    },
    {
      id: '4e5e7694-8d56-4897-8998-9a8c6656ac64', kind: 'REQUISITION', title: 'Human Capital Business Partner',
      subtitle: 'Human Capital Business Partners', waitingSince: '2026-12-16T14:20:34',
      stage: 'PENDING_HR_APPROVAL', stakeAmount: 15000, stakeLabel: 'band ceiling', assignment: 'UNCONFIRMED',
      waitingOn: 'HR approval',
    },
  ],
  unavailableSources: {
    offers: 'No approval level is recorded against your user, so offers cannot be matched to you. An administrator sets this.',
  },
  partial: true,
  total: 0,
  assignedToYou: 0,
  countsByKind: {},
  valueHeldUp: null,
};

async function signInAsRecruiter(page: Page) {
  await page.addInitScript(() => {
    sessionStorage.setItem('jwt_token', 'e2e-token');
    sessionStorage.setItem('mock_user', JSON.stringify({
      id: 'rec-1', name: 'Priya Naidoo', email: 'e2e@example.com', role: 'RECRUITER',
      permissions: ['view_dashboard', 'manage_jobs', 'manage_requisitions'], tenantId: 'default',
    }));
  });
}

test.beforeEach(async ({ page }) => {
  test.slow();
  page.setDefaultNavigationTimeout(90_000);
  await page.setViewportSize({ width: 1440, height: 1100 });
  await signInAsRecruiter(page);
  await page.route('**/api/**', (route) => {
    const path = new URL(route.request().url()).pathname;
    const body = path === '/api/approvals/pending' ? RESULT : {};
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  });
  await page.goto('/approvals');
});

test('a Recruiter has nothing to decide', async ({ page }) => {
  await expect(page.getByText('Nothing is waiting for your approval.')).toBeVisible();
});

test('a Recruiter sees their own requisitions and whom each is waiting on', async ({ page }) => {
  const mine = page.getByRole('region', { name: 'Raised by you, waiting on others' });
  await expect(mine.getByRole('listitem')).toHaveCount(2);
  await expect(mine).toContainText('2 waiting');
  await expect(mine.getByRole('listitem').first()).toContainText('waiting on HR approval · Sipho Dlamini');
  await expect(mine.getByRole('listitem').nth(1)).toContainText('waiting on HR approval');
  await expect(mine).toContainText('With approver');
  await expect(mine).not.toContainText('raised by');
});
