import { test, expect, Page, Route } from '@playwright/test';

/**
 * Assigned Recruiters on the requisition form: a searchable list where several can be ticked.
 * It used to be a native multiple select, which needed Cmd/Ctrl-click and could not be searched.
 *
 * The API is stubbed at the network boundary; routing, hydration and the component are real.
 */

const ID = 'req-0000-4000-8000-000000000001';

const DRAFT = {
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
  assignedRecruiterIds: ['rec-1', 'rec-gone'],
};

const PEOPLE = [
  { id: 'rec-1', name: 'Priya Naidoo', email: 'priya@example.com', role: 'Recruiter' },
  { id: 'rec-2', name: 'Thabo Mokoena', email: 'thabo@example.com', role: 'Recruiter' },
  { id: 'rec-3', name: 'Lerato Khumalo', email: 'lerato@example.com', role: 'Recruiter' },
  { id: 'hm-1', name: 'David Chen', email: 'david@example.com', role: 'Hiring Manager' },
];

async function open(page: Page) {
  await page.addInitScript(() => {
    sessionStorage.setItem('jwt_token', 'e2e-token');
    sessionStorage.setItem('mock_user', JSON.stringify({
      id: 'hr-1', name: 'Sipho Dlamini', email: 'hr@example.com', role: 'HR_MANAGER',
      permissions: ['view_dashboard', 'manage_requisitions'], tenantId: 'default',
    }));
  });
  const saved: Record<string, unknown>[] = [];
  const json = (route: Route, body: unknown) =>
    route.fulfill({ status: 200, contentType: 'application/json', body: JSON.stringify(body) });
  await page.route('**/api/**', (route) => {
    const path = new URL(route.request().url()).pathname;
    const method = route.request().method();
    if (path === `/api/requisitions/${ID}` && method === 'PUT') {
      saved.push(JSON.parse(route.request().postData() ?? '{}'));
      return json(route, DRAFT);
    }
    if (path === '/api/lookups') return route.fulfill({ status: 503, body: '' });
    if (path === `/api/requisitions/${ID}`) return json(route, DRAFT);
    if (path === '/api/auth/interviewers') return json(route, PEOPLE);
    if (path === '/api/departments/names') return json(route, ['Human Capital Business Partners']);
    if (path.startsWith('/api/departments') || path.startsWith('/api/background-checks')) return json(route, []);
    return json(route, {});
  });
  await page.goto(`/requisitions/new?edit=${ID}`);

  // The field is on the first step, Role.
  const field = page.getByRole('button', { name: 'Assigned Recruiters' });
  await expect(field).toBeVisible();
  return { field, saved };
}

test.beforeEach(async ({ page }) => {
  test.slow();
  page.setDefaultNavigationTimeout(90_000);
  await page.setViewportSize({ width: 1440, height: 1100 });
});

test('recruiters are searched and ticked, several at once, and the choice carries to the review', async ({ page }) => {
  const { field } = await open(page);

  // What was assigned before shows as removable chips, including someone no longer listed.
  await expect(page.getByRole('button', { name: 'Remove Priya Naidoo' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Remove No longer a recruiter' })).toBeVisible();

  await field.click();
  const search = page.getByRole('textbox', { name: 'Search recruiters by name or email' });
  await expect(search).toBeFocused();
  const list = page.getByRole('listbox');

  // Only recruiters are offered, not every user.
  await expect(list.getByRole('checkbox')).toHaveCount(4);
  await expect(list.getByText('David Chen')).toHaveCount(0);

  await search.fill('thabo');
  await expect(list.getByRole('checkbox')).toHaveCount(1);
  await list.getByRole('checkbox').check();

  await search.fill('lerato@');
  await list.getByRole('checkbox').check();

  await page.keyboard.press('Escape');
  await expect(search).toHaveCount(0);
  await expect(field).toBeFocused();

  await page.getByRole('button', { name: 'Remove No longer a recruiter' }).click();
  for (const name of ['Priya Naidoo', 'Thabo Mokoena', 'Lerato Khumalo']) {
    await expect(page.getByRole('button', { name: `Remove ${name}` })).toBeVisible();
  }

  const next = page.getByRole('button', { name: /^next/i });
  while (!(await page.getByTestId('requisition-review').isVisible())) {
    await next.click();
  }
  await expect(page.getByTestId('requisition-review'))
    .toContainText('Priya Naidoo, Thabo Mokoena, Lerato Khumalo');
});

test('the list opens from the keyboard', async ({ page }) => {
  const { field } = await open(page);

  await field.focus();
  await page.keyboard.press('Enter');
  await expect(field).toHaveAttribute('aria-expanded', 'true');
  await expect(page.getByRole('textbox', { name: 'Search recruiters by name or email' })).toBeFocused();
});
