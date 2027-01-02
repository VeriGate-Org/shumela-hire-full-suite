import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import ReferenceSelect from '../ReferenceSelect';

/**
 * The control that turns a free-text field into a controlled one, when there is something to
 * control it with.
 *
 * <p>Register #144. The behaviour under test is the fallback: <b>an empty list renders a text
 * input, a populated list renders a select</b>. A `<select>` over an unseeded list is a dead
 * control — no options, nothing selectable, every requisition blocked on a field the tenant has
 * never configured. Getting this wrong is how a data-quality improvement becomes an outage.
 *
 * <p>The second behaviour is the one that protects existing records: <b>a value already on the
 * record is offered even when it is outside the list.</b> IDC holds `Sandton`, `Sandton, Gauteng`
 * and `IDC Snadtom`; two of those fall outside a clean list, and dropping them would blank the
 * location of every requisition holding one the moment somebody opened it.
 */

const mockApiFetch = jest.fn();
jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

function serve(values: unknown[]) {
  mockApiFetch.mockImplementation(() =>
    Promise.resolve({ ok: true, json: () => Promise.resolve(values) }),
  );
}

function value(id: string, v: string, label?: string) {
  return { id, listType: 'WORK_LOCATION', value: v, label: label ?? null, isActive: true };
}

function renderField(props: Partial<React.ComponentProps<typeof ReferenceSelect>> = {}) {
  const onChange = jest.fn();
  render(
    <>
      <label htmlFor="location">Location</label>
      <ReferenceSelect
        listType="WORK_LOCATION"
        id="location"
        name="location"
        value=""
        onChange={onChange}
        emptyOptionLabel="Select Location"
        {...props}
      />
    </>,
  );
  return { onChange };
}

/**
 * A harness that actually holds the value.
 *
 * <p>`renderField` passes a `jest.fn()`, which never updates state — so React, doing its job on a
 * controlled component, reverts the node to the prop it was given. Reading `target.value` after
 * the fact then sees "" and says nothing about what was selected. Where what lands on the record
 * is the point, the value has to be held for real.
 */
function StatefulField({ initial = '' }: { initial?: string }) {
  const [held, setHeld] = React.useState(initial);
  return (
    <>
      <label htmlFor="location">Location</label>
      <ReferenceSelect
        listType="WORK_LOCATION"
        id="location"
        name="location"
        value={held}
        onChange={(e) => setHeld(e.target.value)}
        emptyOptionLabel="Select Location"
      />
      <output data-testid="held">{held}</output>
    </>
  );
}

beforeEach(() => jest.clearAllMocks());

describe('an empty list', () => {
  it('renders a text input, so the field is not blocked', async () => {
    serve([]);
    renderField({ placeholder: 'e.g., New York, NY or Remote' });

    await waitFor(() => expect(screen.getByLabelText('Location')).not.toBeDisabled());

    // A select here would offer nothing and refuse every entry. Free text is the same answer
    // permits() gives: an empty list permits everything.
    const field = screen.getByLabelText('Location');
    expect(field.tagName).toBe('INPUT');
    expect(field).toHaveAttribute('placeholder', 'e.g., New York, NY or Remote');
  });

  it('accepts typing, exactly as the field did before', async () => {
    serve([]);
    const { onChange } = renderField();

    await waitFor(() => expect(screen.getByLabelText('Location')).not.toBeDisabled());
    await userEvent.type(screen.getByLabelText('Location'), 'Durban');

    expect(onChange).toHaveBeenCalled();
    const event = onChange.mock.calls[0][0];
    // The form's existing handleInputChange reads both of these off the event.
    expect(event.target.name).toBe('location');
    expect(event.target.value).toBeDefined();
  });
});

describe('a list that cannot be read', () => {
  it('falls back to free text rather than blocking entry', async () => {
    mockApiFetch.mockResolvedValue({ ok: false, json: () => Promise.resolve({}) });
    renderField();

    await waitFor(() => expect(screen.getByLabelText('Location')).not.toBeDisabled());
    expect(screen.getByLabelText('Location').tagName).toBe('INPUT');
  });
});

describe('a response that is not a list at all', () => {
  it('falls back to free text instead of taking the page down', async () => {
    // Exactly what broke the requisition form in E2E: the catch-all route fulfils unmatched
    // requests with {}, which is truthy, so it was handed back in place of an array. `.length`
    // read as undefined, the empty check was skipped, and `.map` threw — costing the whole form
    // its Cancel button. A field must never be able to do that to its page.
    mockApiFetch.mockResolvedValue({ ok: true, json: () => Promise.resolve({}) });
    renderField();

    await waitFor(() => expect(screen.getByLabelText('Location')).not.toBeDisabled());
    expect(screen.getByLabelText('Location').tagName).toBe('INPUT');
  });

  it('still reads a paged body', async () => {
    mockApiFetch.mockResolvedValue({
      ok: true,
      json: () => Promise.resolve({ content: [value('rv-1', 'Sandton')] }),
    });
    renderField();

    await waitFor(() => expect(screen.getByLabelText('Location').tagName).toBe('SELECT'));
    expect(screen.getByRole('option', { name: 'Sandton' })).toBeInTheDocument();
  });
});

describe('a populated list', () => {
  it('renders a select of the permitted values', async () => {
    serve([value('rv-1', 'Sandton'), value('rv-2', 'Durban')]);
    renderField();

    await waitFor(() => expect(screen.getByLabelText('Location').tagName).toBe('SELECT'));
    expect(screen.getByRole('option', { name: 'Select Location' })).toBeInTheDocument();
    expect(screen.getByRole('option', { name: 'Sandton' })).toBeInTheDocument();
    expect(screen.getByRole('option', { name: 'Durban' })).toBeInTheDocument();
  });

  it('shows the label where one is set, and stores the value', async () => {
    serve([value('rv-1', 'P-Band', 'Professional')]);
    render(<StatefulField />);

    await waitFor(() => expect(screen.getByLabelText('Location').tagName).toBe('SELECT'));
    await userEvent.selectOptions(screen.getByLabelText('Location'), 'P-Band');

    // The label is what a reader sees; the value is what lands on the record. A screen showing
    // "Professional" that stored "Professional" would break every record keyed on "P-Band".
    expect(screen.getByRole('option', { name: 'Professional' })).toBeInTheDocument();
    expect(screen.getByTestId('held')).toHaveTextContent('P-Band');
  });

  it('only asks for values still in use', async () => {
    serve([value('rv-1', 'Sandton')]);
    renderField();

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalled());
    // A retired value must not be offered for a new entry, which is the whole point of retiring.
    expect(mockApiFetch).toHaveBeenCalledWith('/api/reference-lists/WORK_LOCATION?activeOnly=true');
  });
});

describe('a record holding a value outside the list', () => {
  it('keeps the value selectable and says it is not in the list', async () => {
    serve([value('rv-1', 'Sandton')]);
    renderField({ value: 'IDC Snadtom' });

    // Re-queried rather than held: the node is replaced when the input becomes a select, so a
    // reference taken before the swap would be asserting about a detached element.
    await waitFor(() => expect(screen.getByLabelText('Location').tagName).toBe('SELECT'));

    // Without this, opening an old requisition and saving it is the act that loses its location.
    expect(screen.getByRole('option', { name: /IDC Snadtom/ })).toBeInTheDocument();
    expect(screen.getByRole('option', { name: /not in the list/ })).toBeInTheDocument();
    expect((screen.getByLabelText('Location') as HTMLSelectElement).value).toBe('IDC Snadtom');
  });

  it('does not invent an entry when the value is already permitted', async () => {
    serve([value('rv-1', 'Sandton')]);
    renderField({ value: 'Sandton' });

    await waitFor(() => expect(screen.getByLabelText('Location').tagName).toBe('SELECT'));
    expect(screen.queryByRole('option', { name: /not in the list/ })).not.toBeInTheDocument();
  });
});

describe('while the list is still loading', () => {
  it('does not accept a keystroke it would then discard', async () => {
    // Never resolves: the control must be safe in the window before the list is known.
    mockApiFetch.mockImplementation(() => new Promise(() => {}));
    renderField();

    // Changing shape under a typing user would swallow the keystroke; disabled is honest.
    expect(await screen.findByLabelText('Location')).toBeDisabled();
  });
});
