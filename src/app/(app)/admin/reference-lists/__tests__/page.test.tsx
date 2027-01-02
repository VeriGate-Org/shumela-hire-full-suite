import React from 'react';
import { render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import AdminReferenceListsPage from '../page';

/**
 * The reference lists admin screen.
 *
 * <p>Register #140. Register #139 built the tables and a full CRUD API, and nothing called any of
 * it — including two of my own comments telling the reader that values are "retired by hand in the
 * admin screen", a screen that did not exist.
 *
 * <p>The behaviour most worth pinning is the one an administrator cannot otherwise discover:
 * <b>an empty list permits everything</b>. A blank table reads as a fault unless the page says
 * otherwise, and a page that stayed silent would make every unseeded list look broken.
 *
 * <p>The second is that <b>editing never sends `value`</b>. The API refuses to rename a stored
 * value because renaming orphans every record holding the old spelling; if this page sent it
 * anyway, the refusal would be invisible here and the intent would read as supported.
 */

let mockRole = 'ADMIN';
jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'u1', role: mockRole }, hasPermission: () => true }),
}));

const mockToast = jest.fn();
jest.mock('@/components/Toast', () => ({
  useToast: () => ({ toast: mockToast }),
}));

const mockApiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

function ok(body: unknown) {
  return Promise.resolve({ ok: true, json: () => Promise.resolve(body) });
}

const LISTS = [
  { listType: 'JOB_GRADE', displayName: 'Job grade', supportsHierarchy: false },
  { listType: 'DEPARTMENT', displayName: 'Department', supportsHierarchy: true },
  { listType: 'WORK_LOCATION', displayName: 'Work location', supportsHierarchy: false },
];

const GRADES = [
  {
    id: 'rv-p', listType: 'JOB_GRADE', value: 'P-Band', label: 'Professional',
    displayOrder: 1, isActive: true, source: 'existing tenant data (14 records)',
  },
  {
    id: 'rv-s', listType: 'JOB_GRADE', value: 'S Band', label: null,
    displayOrder: 2, isActive: false, source: 'TalentLink export 2026-12-18',
  },
];

/** Routes each request this page makes, so a test only states what it cares about. */
function serve(values: Record<string, unknown[]>) {
  mockApiFetch.mockImplementation((path: string) => {
    if (path === '/api/reference-lists') return ok(LISTS);
    const match = /^\/api\/reference-lists\/([A-Z_]+)(\?|$)/.exec(path);
    if (match) return ok(values[match[1]] ?? []);
    return ok({});
  });
}

beforeEach(() => {
  jest.clearAllMocks();
  mockRole = 'ADMIN';
});

describe('an empty list', () => {
  it('says the field is unconstrained rather than showing a blank table', async () => {
    serve({ JOB_GRADE: [] });
    render(<AdminReferenceListsPage />);

    // The sentence that stops a blank list reading as a fault.
    expect(await screen.findByText(/is not yet controlled/i)).toBeInTheDocument();
    expect(
      screen.getByText(/anything may be entered in the job grade field/i),
    ).toBeInTheDocument();
    expect(
      screen.getByText(/Adding the first value is what begins constraining it/i),
    ).toBeInTheDocument();
  });
});

describe('a populated list', () => {
  it('shows retired values and offers to reinstate them', async () => {
    serve({ JOB_GRADE: GRADES });
    render(<AdminReferenceListsPage />);

    const retiredRow = (await screen.findByText('S Band')).closest('tr')!;
    expect(within(retiredRow).getByText('Retired')).toBeInTheDocument();
    // Retiring is not deleting: a retired value that disappeared could never be reinstated.
    expect(within(retiredRow).getByRole('button', { name: 'Reinstate' })).toBeInTheDocument();

    const activeRow = screen.getByText('P-Band').closest('tr')!;
    expect(within(activeRow).getByText('In use')).toBeInTheDocument();
    expect(within(activeRow).getByRole('button', { name: 'Retire' })).toBeInTheDocument();
  });

  it('says what retiring does before doing it', async () => {
    serve({ JOB_GRADE: GRADES });
    render(<AdminReferenceListsPage />);

    const activeRow = (await screen.findByText('P-Band')).closest('tr')!;
    await userEvent.click(within(activeRow).getByRole('button', { name: 'Retire' }));

    expect(
      await screen.findByText(/Records already holding it keep it/i),
    ).toBeInTheDocument();

    // Nothing is written until the dialog is confirmed.
    expect(mockApiFetch).not.toHaveBeenCalledWith(
      expect.stringContaining('/active'),
      expect.anything(),
    );
  });

  it('reports the source each value came from', async () => {
    serve({ JOB_GRADE: GRADES });
    render(<AdminReferenceListsPage />);

    // Distinguishes a value harvested from the tenant's own records from one seeded retired out of
    // the TalentLink export — the difference between "in use" and "IDC says so".
    expect(await screen.findByText('existing tenant data (14 records)')).toBeInTheDocument();
    expect(screen.getByText('TalentLink export 2026-12-18')).toBeInTheDocument();
  });
});

describe('editing a value', () => {
  it('will not let the stored value be renamed, and says why', async () => {
    serve({ JOB_GRADE: GRADES });
    render(<AdminReferenceListsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Edit P-Band' }));

    expect(screen.getByLabelText(/^Value/)).toBeDisabled();
    expect(screen.getByText(/would orphan every record holding the old spelling/i)).toBeInTheDocument();
  });

  it('does not send value on update', async () => {
    serve({ JOB_GRADE: GRADES });
    render(<AdminReferenceListsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Edit P-Band' }));
    await userEvent.clear(screen.getByLabelText('Label'));
    await userEvent.type(screen.getByLabelText('Label'), 'Professional Band');
    await userEvent.click(screen.getByRole('button', { name: 'Update' }));

    await waitFor(() => {
      const put = mockApiFetch.mock.calls.find(([, init]) => init?.method === 'PUT');
      expect(put).toBeDefined();
      const body = JSON.parse(put![1].body);
      expect(body.label).toBe('Professional Band');
      // The API ignores it; sending it anyway would imply to the next reader that it is supported.
      expect(body).not.toHaveProperty('value');
    });
  });

  it('keeps the id a string', async () => {
    serve({ JOB_GRADE: GRADES });
    render(<AdminReferenceListsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Edit P-Band' }));
    await userEvent.click(screen.getByRole('button', { name: 'Update' }));

    await waitFor(() => {
      const put = mockApiFetch.mock.calls.find(([, init]) => init?.method === 'PUT');
      // Department ids next door are numbers; Number('rv-p') is NaN, and a URL ending in NaN is how
      // a control goes quietly inert instead of failing. Nothing here coerces an id.
      expect(put![0]).toBe('/api/reference-lists/JOB_GRADE/rv-p');
      expect(put![0]).not.toContain('NaN');
    });
  });
});

describe('hierarchy', () => {
  it('offers a parent only for a list that nests', async () => {
    serve({ JOB_GRADE: GRADES, DEPARTMENT: [] });
    render(<AdminReferenceListsPage />);

    await userEvent.click(await screen.findByRole('button', { name: 'Edit P-Band' }));
    expect(screen.queryByLabelText(/Sits beneath/i)).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: 'Cancel' }));

    // Departments are the only list with supportsHierarchy today.
    await userEvent.click(screen.getByRole('tab', { name: 'Department' }));
    await userEvent.click(await screen.findByRole('button', { name: /Add the first value/i }));
    expect(screen.getByLabelText(/Sits beneath/i)).toBeInTheDocument();
  });
});

describe('a role that may not write', () => {
  it('is shown the lists and no way to change them', async () => {
    mockRole = 'RECRUITER';
    serve({ JOB_GRADE: GRADES });
    render(<AdminReferenceListsPage />);

    // The controller admits five roles to the reads and two to the writes, so a recruiter reaching
    // this page sees the values without actions rather than a refusal.
    expect(await screen.findByText('P-Band')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: 'Retire' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /Add value/i })).not.toBeInTheDocument();
  });
});
