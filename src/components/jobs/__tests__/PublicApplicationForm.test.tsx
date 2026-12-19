/**
 * The public application form: apply without an account, TalentLink-style.
 *
 * What matters: an incomplete form is stopped in the browser with a reason beside each field;
 * the conditional questions (work permit, nature of disability) appear only when they apply; a
 * complete form posts one multipart request with the JSON part and the CV; and "Create an
 * account" leads to /register with a returnTo back to this application.
 */
import React from 'react';
import { render, screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import PublicApplicationForm, { toPayload, validate, I_AGREE } from '@/components/jobs/PublicApplicationForm';

const mockApiFetch = jest.fn();

jest.mock('@/lib/api-fetch', () => ({
  apiFetch: (...args: unknown[]) => mockApiFetch(...args),
}));

const JOB_ID = '3b30f962-c56f-4ca6-a5be-ae9bea8cfeb0';
const RETURN_TO = `/apply/${JOB_ID}?jobId=${JOB_ID}&title=Communications+Specialist`;

function renderForm() {
  return render(<PublicApplicationForm jobId={JOB_ID} jobTitle="Communications Specialist" returnTo={RETURN_TO} />);
}

async function fillValidForm(user: ReturnType<typeof userEvent.setup>) {
  await user.type(screen.getByLabelText('First name'), 'Thandi');
  await user.type(screen.getByLabelText('Last name'), 'Molefe');
  await user.type(screen.getByLabelText('Email address'), 'thandi@example.com');
  await user.type(screen.getByLabelText('Phone (Mobile)'), '082 000 0000');
  await user.selectOptions(screen.getByLabelText(/South African citizen/), 'Yes');
  await user.type(screen.getByLabelText('ID / Passport number'), '9001015009087');
  await user.selectOptions(screen.getByLabelText('Ethnicity'), 'African');
  await user.selectOptions(screen.getByLabelText('Gender'), 'Female');
  await user.selectOptions(screen.getByLabelText('Do you have a disability?'), 'No');
  await user.selectOptions(screen.getByLabelText('Nationality'), 'South Africa');
  await user.selectOptions(screen.getByLabelText('Qualification completed'), 'Bachelors Degree');
  await user.selectOptions(screen.getByLabelText('Total years in current job title'), '2 - 4 years');
  await user.selectOptions(screen.getByLabelText('How did you hear about us?'), 'LinkedIn');
  await user.upload(
    screen.getByLabelText('Attached CV'),
    new File(['%PDF'], 'thandi-cv.pdf', { type: 'application/pdf' }),
  );
  await user.selectOptions(screen.getByLabelText(/you confirm that you have read/), I_AGREE);
}

/** jsdom's Blob has no text(); FileReader it is. */
function readBlob(blob: Blob): Promise<string> {
  return new Promise((resolve, reject) => {
    const reader = new FileReader();
    reader.onload = () => resolve(String(reader.result));
    reader.onerror = () => reject(reader.error);
    reader.readAsText(blob);
  });
}

beforeEach(() => {
  mockApiFetch.mockReset();
  window.scrollTo = jest.fn();
});

describe('PublicApplicationForm', () => {
  it('shows the job, the four sections, and an optional route to register', () => {
    renderForm();

    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('Communications Specialist');
    for (const section of ['Personal Information', 'Questionnaire', 'CV', 'Data Privacy Statement']) {
      expect(screen.getByRole('heading', { level: 2, name: section })).toBeInTheDocument();
    }
    expect(screen.getByRole('link', { name: /create an account/i })).toHaveAttribute(
      'href',
      `/register?returnTo=${encodeURIComponent(RETURN_TO)}`,
    );
    expect(screen.getByRole('link', { name: /sign in/i })).toHaveAttribute(
      'href',
      `/login?returnTo=${encodeURIComponent(RETURN_TO)}`,
    );
  });

  it('asks about a work permit only when the candidate is not a citizen or permanent resident', async () => {
    const user = userEvent.setup({ delay: null });
    renderForm();

    expect(screen.queryByLabelText(/work permit/i)).not.toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText(/South African citizen/), 'No');
    expect(screen.getByLabelText(/work permit/i)).toBeInTheDocument();
  });

  it('asks for the nature of a disability only when one is disclosed', async () => {
    const user = userEvent.setup({ delay: null });
    renderForm();

    expect(screen.queryByLabelText(/nature of your disability/i)).not.toBeInTheDocument();
    await user.selectOptions(screen.getByLabelText('Do you have a disability?'), 'Yes');
    expect(screen.getByLabelText(/nature of your disability/i)).toBeInTheDocument();
  });

  it('does not submit an incomplete form and says what is missing', async () => {
    const user = userEvent.setup({ delay: null });
    renderForm();

    await user.click(screen.getByRole('button', { name: 'Submit' }));

    expect(mockApiFetch).not.toHaveBeenCalled();
    const summary = screen.getByRole('alert');
    expect(summary).toHaveTextContent('First name is required');
    expect(summary).toHaveTextContent('Please attach your CV');
    expect(summary).toHaveTextContent('You must agree to the Data Privacy Statement to apply');
  });

  it('submits the form and CV as one multipart request, then confirms and offers an account', async () => {
    const user = userEvent.setup({ delay: null });
    mockApiFetch.mockResolvedValue({
      ok: true,
      status: 201,
      json: async () => ({ applicationId: 'app-1', jobTitle: 'Communications Specialist', hasAccount: false }),
    });
    renderForm();

    await fillValidForm(user);
    await user.click(screen.getByRole('button', { name: 'Submit' }));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledTimes(1));
    const [path, init] = mockApiFetch.mock.calls[0];
    expect(path).toBe('/api/public/applications');
    expect(init.method).toBe('POST');
    const body = init.body as FormData;
    expect((body.get('cv') as File).name).toBe('thandi-cv.pdf');
    const application = JSON.parse(await readBlob(body.get('application') as Blob));
    expect(application).toMatchObject({
      jobId: JOB_ID,
      firstName: 'Thandi',
      email: 'thandi@example.com',
      mobilePhone: '+27 82 000 0000',
      saCitizenOrPermanentResident: 'Yes',
      referralSource: 'LinkedIn',
      privacyConsent: true,
    });

    expect(await screen.findByText(/your application has been submitted/i)).toBeInTheDocument();
    expect(screen.getByRole('link', { name: /create an account/i })).toHaveAttribute('href', '/register');
  }, 30_000);

  it('shows the server’s reason when the application is refused', async () => {
    const user = userEvent.setup({ delay: null });
    mockApiFetch.mockResolvedValue({
      ok: false,
      status: 409,
      json: async () => ({ message: 'You have already applied for this position with this email address.' }),
    });
    renderForm();

    await fillValidForm(user);
    await user.click(screen.getByRole('button', { name: 'Submit' }));

    expect(await screen.findByRole('alert')).toHaveTextContent('You have already applied for this position');
  }, 30_000);
});

describe('validate / toPayload', () => {
  const base = {
    firstName: 'A', lastName: 'B', email: 'a@b.co', alternativeEmail: '', mobileCode: '+27', mobileNumber: '0820000000',
    homeCode: '+27', homeNumber: '', saCitizenOrPermanentResident: 'No', workPermit: 'Yes', idPassportNumber: 'P123',
    ethnicity: 'Foreign National', gender: 'Male', disability: 'No', disabilityDetails: 'ignored', nationality: 'Kenya',
    highestQualification: 'Doctorate', qualificationName: '', currentJobTitle: '', yearsInCurrentRole: '10+ years',
    referralSource: 'Other', privacyConsent: I_AGREE,
  };

  it('rejects a CV that is not a document or is too large', () => {
    expect(validate(base, new File(['x'], 'cv.exe')).cv).toBeDefined();
    const big = new File(['x'], 'cv.pdf');
    Object.defineProperty(big, 'size', { value: 11 * 1024 * 1024 });
    expect(validate(base, big).cv).toBe('Your CV is larger than the 10 MB limit');
    expect(validate(base, new File(['x'], 'cv.docx'))).toEqual({});
  });

  it('drops answers to questions that were not asked', () => {
    const payload = toPayload(base, 'job-1');
    expect(payload.disabilityDetails).toBeUndefined();
    expect(payload.workPermit).toBe('Yes');
    expect(payload.mobilePhone).toBe('+27 820000000');
    expect(payload.homePhone).toBeUndefined();
    expect(toPayload({ ...base, saCitizenOrPermanentResident: 'Yes' }, 'job-1').workPermit).toBeUndefined();
  });
});
