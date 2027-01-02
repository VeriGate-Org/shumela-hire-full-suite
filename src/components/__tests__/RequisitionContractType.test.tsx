import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import RequisitionForm from '../RequisitionForm';

/**
 * Tenure and hours are two questions.
 *
 * <p>Register #144. They were one field, and production shows the strain: IDC's `employmentType`
 * holds `FULL_TIME` ×35 and `CONTRACT` ×4 — tenure leaking into the hours field because there was
 * nowhere else to put it — while `JobAdTemplate` carries a third spelling (`Fixed-term Contract`)
 * as free text. IDC's own vocabulary is nine values, seven of them durations of fixed term, which
 * the `EmploymentType` enum cannot express for any tenant.
 *
 * <p>A post can be full-time <em>and</em> fixed-term for 24 months. The test that matters is that
 * choosing one says nothing about the other.
 */

jest.mock('next/navigation', () => ({ useRouter: () => ({ push: jest.fn() }) }));

const mockApiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
  refusalMessage: () => 'refused',
}));

jest.mock('@/contexts/AuthContext', () => ({
  useAuth: () => ({ user: { id: 'u1', role: 'HR_MANAGER' }, hasPermission: () => true }),
}));

jest.mock('@/components/Toast', () => ({ useToast: () => ({ toast: jest.fn() }) }));

jest.mock('@/hooks/useLookups', () => ({
  useEmploymentTypes: () => ({
    employmentTypes: [
      { value: 'FULL_TIME', label: 'Full Time' },
      { value: 'PART_TIME', label: 'Part Time' },
    ],
    loading: false,
  }),
  useExperienceLevels: () => ({ experienceLevels: [], loading: false }),
  usePositionLevels: () => ({ positionLevels: [], loading: false }),
  useSalaryCurrencies: () => ({ salaryCurrencies: [], loading: false }),
}));

jest.mock('@/hooks/useDepartments', () => ({
  useDepartments: () => ({ departments: ['Legal'], loading: false }),
}));

/** Contract types the tenant has configured, or none at all. */
function serveContractTypes(values: string[]) {
  mockApiFetch.mockImplementation((path: string) => {
    if (path.startsWith('/api/reference-lists/CONTRACT_TYPE')) {
      return Promise.resolve({
        ok: true,
        json: () => Promise.resolve(
          values.map((v, i) => ({ id: `rv-${i}`, listType: 'CONTRACT_TYPE', value: v, isActive: true })),
        ),
      });
    }
    // Every other call — including WORK_LOCATION — resolves to an empty list.
    return Promise.resolve({ ok: true, json: () => Promise.resolve([]) });
  });
}

beforeEach(() => jest.clearAllMocks());

describe('contract type', () => {
  it('is asked separately from employment type', async () => {
    serveContractTypes([]);
    render(<RequisitionForm />);

    const hours = await screen.findByLabelText(/Employment Type/i);
    const tenure = await screen.findByLabelText(/^Contract Type/i);

    // Two controls, not one. The helper text is what tells them apart on screen.
    expect(hours).not.toBe(tenure);
    expect(screen.getByText('How much time the job takes.')).toBeInTheDocument();
    expect(screen.getByText('How long the engagement lasts.')).toBeInTheDocument();
  });

  it('becomes a picker once the tenant configures the list', async () => {
    serveContractTypes(['Permanent', 'Fixed Term Contract', 'Graduate']);
    render(<RequisitionForm />);

    await waitFor(() =>
      expect(screen.getByLabelText(/^Contract Type/i).tagName).toBe('SELECT'));
    expect(screen.getByRole('option', { name: 'Fixed Term Contract' })).toBeInTheDocument();
  });

  it('stays free text while the list is empty, so nothing is blocked', async () => {
    serveContractTypes([]);
    render(<RequisitionForm />);

    await waitFor(() =>
      expect(screen.getByLabelText(/^Contract Type/i)).not.toBeDisabled());
    // An unseeded list must not turn this into a control with nothing in it.
    expect(screen.getByLabelText(/^Contract Type/i).tagName).toBe('INPUT');
  });

  it('does not make the requisition unsubmittable — tenure is optional', async () => {
    serveContractTypes([]);
    render(<RequisitionForm />);

    const tenure = await screen.findByLabelText(/^Contract Type/i);
    // Employment type is required and marked with *; contract type is not, because every existing
    // requisition was raised without one and must stay editable.
    expect(tenure).not.toBeRequired();
    expect(screen.getByText(/Employment Type \*/)).toBeInTheDocument();
  });
});

describe('contract duration', () => {
  it('has an input at last', async () => {
    serveContractTypes([]);
    render(<RequisitionForm />);

    // `contractDuration` was on the entity, mapped in the repository and rendered in the review
    // step, with no input anywhere — settable only through the API. This is the field finally
    // being reachable, not a new one.
    const duration = await screen.findByLabelText(/Contract Duration/i);
    expect(duration).toBeInTheDocument();

    await userEvent.type(duration, '24 months');
    expect(duration).toHaveValue('24 months');
  });

  it('is kept out of the contract type, so a term can be queried', async () => {
    serveContractTypes(['Fixed Term Contract']);
    render(<RequisitionForm />);

    await waitFor(() =>
      expect(screen.getByLabelText(/^Contract Type/i).tagName).toBe('SELECT'));

    // The alternative — "Fixed Term Contract (24 months)" as a single value — makes "every
    // fixed-term contract ending this quarter" unanswerable, and is how IDC's nine values became
    // seven durations of one kind.
    expect(screen.queryByRole('option', { name: /\(24 months\)/ })).not.toBeInTheDocument();
    expect(screen.getByLabelText(/Contract Duration/i)).toBeInTheDocument();
  });
});
