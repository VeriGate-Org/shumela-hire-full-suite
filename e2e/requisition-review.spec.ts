import { test, expect, Page, Route } from '@playwright/test';

/**
 * The requisition wizard's Review step shows every answer, in full.
 *
 * It used to show a handful of fields, a character count instead of the justification, salaries in
 * dollars, and a description clamped to six lines, so a long description stopped mid-way. Here a
 * draft with every field set is opened and stepped through to Review.
 */

const ID = 'req-review-0001';

const LONG_DESCRIPTION =
  '<h3>Description</h3><ul>' +
  Array.from({ length: 8 }, (_, i) => `<li>Responsibility number ${i + 1} for the role.</li>`).join('') +
  '</ul><h3>Requirements</h3><ul><li>A degree in Human Resources.</li><li>Eight years of talent acquisition.</li></ul>';

const DRAFT = {
  id: ID,
  status: 'DRAFT',
  jobTitle: 'Talent Acquisition Manager',
  department: 'Human Capital Business Partners',
  location: 'Cape Town',
  employmentType: 'CONTRACT',
  salaryMin: 460000,
  salaryMax: 560000,
  description: LONG_DESCRIPTION,
  justification: 'Replacing a resignation in the Western Cape office.',
  hiringManagerId: 'hm-1',
  hrApproverId: 'hr-1',
  assignedRecruiterIds: ['rec-1'],
  contractDuration: '12 months',
  requiredCheckTypes: '["ID_VERIFICATION","CRIMINAL_CHECK"]',
  enforceCheckCompletion: true,
  parallelApproval: false,
  timeToHireTargetWorkingDays: 30,
};

const PEOPLE = [
  { id: 'hm-1', name: 'David Chen', email: 'hm@example.com', role: 'Hiring Manager' },
  { id: 'hr-1', name: 'Sipho Dlamini', email: 'hr@example.com', role: 'HR Manager' },
  { id: 'rec-1', name: 'Priya Naidoo', email: 'rec@example.com', role: 'Recruiter' },
];

const CHECKS = [
  { code: 'ID_VERIFICATION', name: 'ID Verification' },
  { code: 'CRIMINAL_CHECK', name: 'Criminal Check' },
  { code: 'CREDIT_CHECK', name: 'Credit Check' },
];

async function setUp(page: Page) {
  await page.addInitScript(() => {
    sessionStorage.setItem('jwt_token', 'e2e-token');
    sessionStorage.setItem('mock_user', JSON.stringify({
      id: 'rec-1', name: 'Priya Naidoo', email: 'rec@example.com', role: 'RECRUITER',
      permissions: ['view_dashboard', 'manage_jobs', 'manage_requisitions'], tenantId: 'default',
    }));
  });
  const json = (route: Route, body: unknown) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  await page.route('**/api/**', (route) => {
    const path = new URL(route.request().url()).pathname;
    // Unanswered, the app keeps its built-in lookups (employment types and so on).
    if (path === '/api/lookups') return route.fulfill({ status: 503, body: '' });
    if (path === `/api/requisitions/${ID}`) return json(route, DRAFT);
    if (path === '/api/auth/interviewers') return json(route, PEOPLE);
    if (path === '/api/background-checks/check-types') return json(route, CHECKS);
    if (path === '/api/departments/names') return json(route, ['Human Capital Business Partners']);
    if (path.startsWith('/api/departments')) return json(route, []);
    return json(route, {});
  });
}

test.beforeEach(async ({ page }) => {
  test.slow();
  page.setDefaultNavigationTimeout(90_000);
  await page.setViewportSize({ width: 1440, height: 1100 });
  await setUp(page);
  await page.goto(`/requisitions/new?edit=${ID}`);
  const next = page.getByRole('button', { name: /^next/i });
  for (let step = 0; step < 4; step += 1) {
    await expect(next).toBeEnabled();
    await next.click();
  }
  await expect(page.getByTestId('requisition-review')).toBeVisible();
});

test('every answer is on the review, in full', async ({ page }) => {
  const review = page.getByTestId('requisition-review');

  await expect(review).toContainText('Talent Acquisition Manager');
  await expect(review).toContainText('12 months');
  await expect(review).toContainText('David Chen');
  await expect(review).toContainText('Sipho Dlamini');
  await expect(review).toContainText('Priya Naidoo');
  await expect(review).toContainText('HR first, then Executive if required');
  await expect(review).toContainText('30 working days');
  await expect(review).toContainText('Replacing a resignation in the Western Cape office.');

  // Rand, not dollars.
  await expect(review.getByRole('region', { name: 'Compensation' })).toContainText(/R\s?460\s?000/);
  await expect(review).not.toContainText('$');

  // The whole description, through to its last line.
  await expect(review.getByText('Eight years of talent acquisition.')).toBeVisible();

  const checks = review.getByRole('region', { name: 'Verification required before hire' });
  await expect(checks.getByRole('listitem')).toHaveText([/ID Verification$/, /Criminal Check$/]);
  await expect(checks).toContainText('Progression is blocked');
});

test('each section leads back to its step', async ({ page }) => {
  await page.getByRole('button', { name: 'Edit Compensation' }).click();
  await expect(page.getByLabel('Minimum Salary (R)')).toBeVisible();
});
