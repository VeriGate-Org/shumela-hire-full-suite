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
  approver: false,
  unavailableSources: {},
  partial: false,
  total: 0,
  assignedToYou: 0,
  countsByKind: {},
  valueHeldUp: null,
};

const HISTORY = {
  items: [
    {
      id: 'r-approved', kind: 'REQUISITION', title: 'Risk Manager', subtitle: 'Enterprise Risk',
      relation: 'RAISED', outcome: 'APPROVED', decidedAt: '2026-12-18T22:30:00', decidedBy: 'Sipho Dlamini',
      stakeAmount: 1100000, stakeLabel: 'band ceiling',
    },
    {
      id: 'j-rejected', kind: 'JOB_ADVERT', title: 'Investment Analyst', subtitle: 'Investments',
      relation: 'RAISED', outcome: 'REJECTED', decidedAt: '2026-12-17T09:00:00', decidedBy: 'Sipho Dlamini',
      stakeAmount: null, stakeLabel: 'Publication — no financial commitment', reason: 'Closing date is too soon',
    },
  ],
  decidedTotal: 0,
  raisedTotal: 2,
  unavailableSources: {},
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
    const body = path === '/api/approvals/pending' ? RESULT
      : path === '/api/approvals/history' ? HISTORY : {};
    return route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  });
  await page.goto('/approvals');
});

test('a Recruiter gets no approval queue, only what they raised', async ({ page }) => {
  await expect(page.getByRole('heading', { level: 1, name: 'Raised by you' })).toBeVisible();
  await expect(page.getByText('Waiting on you')).toHaveCount(0);
  await expect(page.getByText('Nothing is waiting for your approval.')).toHaveCount(0);
  await expect(page.getByText('Longest waiting first')).toHaveCount(0);
  await expect(page.getByText(/approval sources? (is|are) not included/)).toHaveCount(0);
});

test('history shows what became of what they raised', async ({ page }) => {
  const history = page.getByRole('region', { name: 'History' });
  await expect(history.getByRole('listitem')).toHaveCount(2);
  // 22:30 UTC on the 18th is the 19th in South Africa.
  await expect(history.getByRole('listitem').first()).toContainText('Approved by Sipho Dlamini');
  await expect(history.getByRole('listitem').first()).toContainText('19 Dec 2026');
  await expect(history.getByRole('listitem').nth(1)).toContainText('Reason: Closing date is too soon');
  await expect(history.getByRole('group', { name: 'Filter history' })).toHaveCount(0);
});

test('an approver keeps the queue and can filter history by their part in it', async ({ page }) => {
  await page.route('**/api/approvals/pending', (route) => route.fulfill({
    status: 200, contentType: 'application/json', body: JSON.stringify({ ...RESULT, approver: true, raisedByYou: [] }),
  }));
  await page.route('**/api/approvals/history', (route) => route.fulfill({
    status: 200, contentType: 'application/json',
    body: JSON.stringify({
      ...HISTORY,
      items: [...HISTORY.items, {
        id: 'r-mine', kind: 'REQUISITION', title: 'Auditor', relation: 'DECIDED', outcome: 'APPROVED',
        decidedAt: '2026-12-16T09:00:00', raisedBy: 'Priya Naidoo', stage: 'HR_MANAGER',
      }],
      decidedTotal: 1,
    }),
  }));
  await page.reload();
  await expect(page.getByRole('heading', { level: 1, name: 'Waiting on you' })).toBeVisible();
  await expect(page.getByText('Longest waiting first')).toBeVisible();
  const history = page.getByRole('region', { name: 'History' });
  await expect(history.getByRole('listitem')).toHaveCount(3);
  await history.getByRole('button', { name: /Decided by you/ }).click();
  await expect(history.getByRole('listitem')).toHaveCount(1);
  await expect(history).toContainText('Approved by you, HR stage · raised by Priya Naidoo');
});

test('a failed history says so and leaves the rest of the page alone', async ({ page }) => {
  await page.route('**/api/approvals/history', (route) => route.fulfill({ status: 500, body: '{}' }));
  await page.reload();
  await expect(page.getByText('The history could not be read.')).toBeVisible();
  await expect(page.getByRole('region', { name: 'Raised by you, waiting on others' }).getByRole('listitem')).toHaveCount(2);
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
