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

  it('keeps Submit disabled until every required field is complete', async () => {
    const user = userEvent.setup({ delay: null });
    renderForm();

    const submit = screen.getByRole('button', { name: 'Submit' });
    expect(submit).toBeDisabled();
    expect(screen.getByText(/Complete 15 more required fields/)).toBeInTheDocument();

    await fillValidForm(user);
    expect(submit).toBeEnabled();
    expect(screen.queryByText(/more required field/)).not.toBeInTheDocument();

    // Taking an answer away disables it again.
    await user.clear(screen.getByLabelText('First name'));
    expect(submit).toBeDisabled();
    expect(screen.getByText('Complete 1 more required field to submit your application.')).toBeInTheDocument();
  }, 30_000);

  it('shows a field\'s error once the applicant has been to it, not before', async () => {
    const user = userEvent.setup({ delay: null });
    renderForm();

    expect(screen.queryByText('First name is required')).not.toBeInTheDocument();
    await user.click(screen.getByLabelText('First name'));
    await user.tab();
    expect(screen.getByText('First name is required')).toBeInTheDocument();

    await user.type(screen.getByLabelText('Email address'), 'not-an-email');
    await user.tab();
    expect(screen.getByText('Please use email format: name@example.com', { selector: '[id$="-error"]' }))
      .toBeInTheDocument();
    expect(mockApiFetch).not.toHaveBeenCalled();
  });

  it('lets the applicant attach and remove qualification documents', async () => {
    const user = userEvent.setup({ delay: null });
    renderForm();

    await user.upload(screen.getByLabelText('Qualification documents'), [
      new File(['%PDF'], 'bcom.pdf', { type: 'application/pdf' }),
      new File(['img'], 'matric.jpg', { type: 'image/jpeg' }),
    ]);
    const list = screen.getByRole('list', { name: 'Attached qualification documents' });
    expect(list).toHaveTextContent('bcom.pdf');
    expect(list).toHaveTextContent('matric.jpg');

    await user.click(screen.getByRole('button', { name: 'Remove bcom.pdf' }));
    expect(list).not.toHaveTextContent('bcom.pdf');
    expect(list).toHaveTextContent('matric.jpg');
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
    await user.upload(screen.getByLabelText('Qualification documents'), [
      new File(['%PDF'], 'bcom.pdf', { type: 'application/pdf' }),
      new File(['img'], 'matric.jpg', { type: 'image/jpeg' }),
    ]);
    await user.click(screen.getByRole('button', { name: 'Submit' }));

    await waitFor(() => expect(mockApiFetch).toHaveBeenCalledTimes(1));
    const [path, init] = mockApiFetch.mock.calls[0];
    expect(path).toBe('/api/public/applications');
    expect(init.method).toBe('POST');
    const body = init.body as FormData;
    expect((body.get('cv') as File).name).toBe('thandi-cv.pdf');
    expect((body.getAll('qualifications') as File[]).map(f => f.name)).toEqual(['bcom.pdf', 'matric.jpg']);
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

  it('accepts optional qualification documents within the limits', () => {
    const cv = new File(['x'], 'cv.pdf');
    expect(validate(base, cv, [])).toEqual({});
    expect(validate(base, cv, [new File(['x'], 'degree.pdf'), new File(['x'], 'scan.PNG')])).toEqual({});
    expect(validate(base, cv, [new File(['x'], 'degree.exe')]).qualifications).toMatch(/degree.exe/);
    const six = Array.from({ length: 6 }, (_, i) => new File(['x'], `q${i}.pdf`));
    expect(validate(base, cv, six).qualifications).toBe('Attach at most 5 qualification documents');
    const big = new File(['x'], 'big.pdf');
    Object.defineProperty(big, 'size', { value: 9 * 1024 * 1024 });
    const big2 = new File(['x'], 'big2.pdf');
    Object.defineProperty(big2, 'size', { value: 6 * 1024 * 1024 });
    expect(validate(base, cv, [big, big2]).qualifications).toBe(
      'Your CV and qualification documents together are larger than 14 MB',
    );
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
