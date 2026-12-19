'use client';

import React, { useEffect, useMemo, useRef, useState } from 'react';
import Link from 'next/link';
import {
  ArrowUpTrayIcon,
  CheckCircleIcon,
  DocumentTextIcon,
  ExclamationTriangleIcon,
  UserPlusIcon,
  XMarkIcon,
} from '@heroicons/react/24/outline';
import { apiFetch } from '@/lib/api-fetch';
import {
  DIAL_CODES,
  ETHNICITY_OPTIONS,
  GENDER_OPTIONS,
  NATIONALITY_OPTIONS,
  QUALIFICATION_OPTIONS,
  REFERRAL_SOURCE_OPTIONS,
  YEARS_IN_ROLE_OPTIONS,
  YES_NO,
} from './publicApplicationOptions';

/**
 * Apply for an advertised role without an account.
 *
 * Modelled on the TalentLink form IDC candidates used before ShumelaHire: one page in four
 * sections (personal information, questionnaire, CV, data privacy statement), with the same
 * questions and answers. Creating an account is offered but never required. It goes to
 * /register with a returnTo back here, and once signed in the candidate is sent on to the
 * signed-in application flow.
 */

export interface PublicApplicationFormProps {
  /** The posting/advert id the application is filed against (the apply link's jobId). */
  jobId: string;
  /** Title from the apply link; looked up from the advert when absent. */
  jobTitle?: string;
  /** Where "Create an account" and "Sign in" return to afterwards. */
  returnTo: string;
}

export interface FormState {
  firstName: string;
  lastName: string;
  email: string;
  alternativeEmail: string;
  mobileCode: string;
  mobileNumber: string;
  homeCode: string;
  homeNumber: string;
  saCitizenOrPermanentResident: string;
  workPermit: string;
  idPassportNumber: string;
  ethnicity: string;
  gender: string;
  disability: string;
  disabilityDetails: string;
  nationality: string;
  highestQualification: string;
  qualificationName: string;
  currentJobTitle: string;
  yearsInCurrentRole: string;
  referralSource: string;
  privacyConsent: string;
}

const EMPTY: FormState = {
  firstName: '',
  lastName: '',
  email: '',
  alternativeEmail: '',
  mobileCode: '+27',
  mobileNumber: '',
  homeCode: '+27',
  homeNumber: '',
  saCitizenOrPermanentResident: '',
  workPermit: '',
  idPassportNumber: '',
  ethnicity: '',
  gender: '',
  disability: '',
  disabilityDetails: '',
  nationality: '',
  highestQualification: '',
  qualificationName: '',
  currentJobTitle: '',
  yearsInCurrentRole: '',
  referralSource: '',
  privacyConsent: '',
};

export const MAX_CV_BYTES = 10 * 1024 * 1024;
export const CV_EXTENSIONS = ['pdf', 'doc', 'docx', 'rtf', 'txt'];
export const I_AGREE = 'I agree';
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const PHONE = /^[0-9 ()-]{6,20}$/;

type Errors = Partial<Record<keyof FormState | 'cv', string>>;

/** Client-side mirror of the server's rules, so problems show beside the field that has them. */
export function validate(form: FormState, cv: File | null): Errors {
  const e: Errors = {};
  const need = (key: keyof FormState, message: string) => {
    if (!form[key].trim()) e[key] = message;
  };
  need('firstName', 'First name is required');
  need('lastName', 'Last name is required');
  if (!form.email.trim()) e.email = 'Email address is required';
  else if (!EMAIL.test(form.email.trim())) e.email = 'Please use email format: name@example.com';
  if (form.alternativeEmail.trim() && !EMAIL.test(form.alternativeEmail.trim())) {
    e.alternativeEmail = 'Please use email format: name@example.com';
  }
  if (!form.mobileNumber.trim()) e.mobileNumber = 'Mobile phone number is required';
  else if (!PHONE.test(form.mobileNumber.trim())) e.mobileNumber = 'Enter a valid phone number';
  if (form.homeNumber.trim() && !PHONE.test(form.homeNumber.trim())) e.homeNumber = 'Enter a valid phone number';
  need('saCitizenOrPermanentResident', 'Tell us whether you are a South African citizen or permanent resident');
  if (form.saCitizenOrPermanentResident === 'No') need('workPermit', 'Tell us whether you have a work permit or are eligible to work in South Africa');
  need('idPassportNumber', 'ID / Passport number is required');
  need('ethnicity', 'Ethnicity is required');
  need('gender', 'Gender is required');
  need('disability', 'Tell us whether you have a disability');
  if (form.disability === 'Yes') need('disabilityDetails', 'Please specify the nature of your disability');
  need('nationality', 'Nationality is required');
  need('highestQualification', 'Qualification completed is required');
  need('yearsInCurrentRole', 'Total years in current job title is required');
  need('referralSource', 'Please tell us how you heard about us');
  if (form.privacyConsent !== I_AGREE) e.privacyConsent = 'You must agree to the Data Privacy Statement to apply';

  if (!cv) e.cv = 'Please attach your CV';
  else {
    const ext = cv.name.includes('.') ? cv.name.split('.').pop()!.toLowerCase() : '';
    if (!CV_EXTENSIONS.includes(ext)) e.cv = 'Upload a PDF, Word document (doc, docx), RTF or text file';
    else if (cv.size > MAX_CV_BYTES) e.cv = 'Your CV is larger than the 10 MB limit';
  }
  return e;
}

function phone(code: string, number: string): string | undefined {
  const n = number.trim();
  if (!n) return undefined;
  // A number typed with its own international prefix is kept as is.
  if (n.startsWith('+')) return n;
  return `${code} ${n.replace(/^0+/, '')}`;
}

/** The JSON part of the multipart request, in the shape PublicApplicationRequest expects. */
export function toPayload(form: FormState, jobId: string) {
  const blank = (v: string) => (v.trim() ? v.trim() : undefined);
  return {
    jobId,
    firstName: form.firstName.trim(),
    lastName: form.lastName.trim(),
    email: form.email.trim(),
    alternativeEmail: blank(form.alternativeEmail),
    mobilePhone: phone(form.mobileCode, form.mobileNumber),
    homePhone: phone(form.homeCode, form.homeNumber),
    saCitizenOrPermanentResident: form.saCitizenOrPermanentResident,
    workPermit: form.saCitizenOrPermanentResident === 'No' ? form.workPermit : undefined,
    idPassportNumber: form.idPassportNumber.trim(),
    ethnicity: form.ethnicity,
    gender: form.gender,
    disability: form.disability,
    disabilityDetails: form.disability === 'Yes' ? blank(form.disabilityDetails) : undefined,
    nationality: form.nationality,
    highestQualification: form.highestQualification,
    qualificationName: blank(form.qualificationName),
    currentJobTitle: blank(form.currentJobTitle),
    yearsInCurrentRole: form.yearsInCurrentRole,
    referralSource: form.referralSource,
    privacyConsent: form.privacyConsent === I_AGREE,
  };
}

// ── Presentational pieces ─────────────────────────────────────────────────

const CONTROL =
  'w-full rounded-[2px] border bg-[#F1F5F9] px-3 py-2.5 text-sm text-[#0F172A] transition-colors ' +
  'focus:bg-white focus:border-[#05527E] focus:outline-none focus:ring-2 focus:ring-[#05527E]/20';

function controlClass(error?: string) {
  return `${CONTROL} ${error ? 'border-[#D63050]' : 'border-[#CBD5E1]'}`;
}

function Label({ htmlFor, children, required }: { htmlFor: string; children: React.ReactNode; required?: boolean }) {
  return (
    <div className="mb-1.5 flex items-baseline justify-between gap-4">
      <label htmlFor={htmlFor} className="text-sm text-[#334155]">
        {children}
      </label>
      {required && <span className="shrink-0 text-xs text-[#B91C1C]">(required)</span>}
    </div>
  );
}

function FieldError({ id, message }: { id: string; message?: string }) {
  if (!message) return null;
  return (
    <p id={id} className="mt-1 text-xs text-[#B91C1C]">
      {message}
    </p>
  );
}

function TextInput({
  id, label, value, onChange, error, required, hint, type = 'text', autoComplete, maxLength,
}: {
  id: keyof FormState; label: string; value: string; onChange: (v: string) => void; error?: string;
  required?: boolean; hint?: string; type?: string; autoComplete?: string; maxLength?: number;
}) {
  return (
    <div>
      <Label htmlFor={id} required={required}>{label}</Label>
      <input
        id={id}
        name={id}
        type={type}
        value={value}
        autoComplete={autoComplete}
        maxLength={maxLength}
        onChange={e => onChange(e.target.value)}
        aria-invalid={Boolean(error)}
        aria-describedby={error ? `${id}-error` : hint ? `${id}-hint` : undefined}
        className={controlClass(error)}
      />
      {hint && !error && <p id={`${id}-hint`} className="mt-1 text-xs text-[#64748B]">{hint}</p>}
      <FieldError id={`${id}-error`} message={error} />
    </div>
  );
}

function SelectInput({
  id, label, value, onChange, options, error, required, placeholder = '--Please Select--',
}: {
  id: keyof FormState; label: React.ReactNode; value: string; onChange: (v: string) => void;
  options: ReadonlyArray<string>; error?: string; required?: boolean; placeholder?: string;
}) {
  return (
    <div>
      <Label htmlFor={id} required={required}>{label}</Label>
      <select
        id={id}
        name={id}
        value={value}
        onChange={e => onChange(e.target.value)}
        aria-invalid={Boolean(error)}
        aria-describedby={error ? `${id}-error` : undefined}
        className={controlClass(error)}
      >
        <option value="">{placeholder}</option>
        {options.map(option => (
          <option key={option} value={option}>{option}</option>
        ))}
      </select>
      <FieldError id={`${id}-error`} message={error} />
    </div>
  );
}

function PhoneInput({
  label, codeId, numberId, code, number, onCode, onNumber, error, required,
}: {
  label: string; codeId: keyof FormState; numberId: keyof FormState; code: string; number: string;
  onCode: (v: string) => void; onNumber: (v: string) => void; error?: string; required?: boolean;
}) {
  return (
    <div>
      <Label htmlFor={numberId} required={required}>{label}</Label>
      <div className="grid grid-cols-[minmax(0,1fr)_minmax(0,1fr)] gap-1">
        <select
          id={codeId}
          aria-label={`${label} country code`}
          value={code}
          onChange={e => onCode(e.target.value)}
          className={`${controlClass()} font-semibold`}
        >
          {DIAL_CODES.map(({ country, code: dial }) => (
            <option key={`${country}${dial}`} value={dial}>{`${country} (${dial})`}</option>
          ))}
        </select>
        <input
          id={numberId}
          name={numberId}
          type="tel"
          inputMode="tel"
          autoComplete="tel-national"
          value={number}
          onChange={e => onNumber(e.target.value)}
          aria-invalid={Boolean(error)}
          aria-describedby={error ? `${numberId}-error` : undefined}
          className={controlClass(error)}
        />
      </div>
      <FieldError id={`${numberId}-error`} message={error} />
    </div>
  );
}

function Section({ id, title, children }: { id: string; title: string; children: React.ReactNode }) {
  return (
    <section id={id} aria-labelledby={`${id}-title`} className="scroll-mt-24 border-t border-[#E2E8F0] bg-white px-6 py-8 sm:px-10">
      <h2 id={`${id}-title`} className="mb-6 text-lg uppercase tracking-[0.06em] text-[#334155]">
        {title}
      </h2>
      <div className="space-y-5">{children}</div>
    </section>
  );
}

const SECTIONS = [
  { id: 'personal-information', title: 'Personal Information' },
  { id: 'questionnaire', title: 'Questionnaire' },
  { id: 'cv', title: 'CV' },
  { id: 'data-privacy-statement', title: 'Data Privacy Statement' },
] as const;

const FIELD_ORDER: Array<keyof FormState | 'cv'> = [
  'firstName', 'lastName', 'email', 'alternativeEmail', 'mobileNumber', 'homeNumber',
  'saCitizenOrPermanentResident', 'workPermit', 'idPassportNumber', 'ethnicity', 'gender', 'disability',
  'disabilityDetails', 'nationality', 'highestQualification', 'qualificationName', 'currentJobTitle',
  'yearsInCurrentRole', 'referralSource', 'cv', 'privacyConsent',
];

// ── The form ──────────────────────────────────────────────────────────────

export default function PublicApplicationForm({ jobId, jobTitle, returnTo }: PublicApplicationFormProps) {
  const [form, setForm] = useState<FormState>(EMPTY);
  const [cv, setCv] = useState<File | null>(null);
  const [dragging, setDragging] = useState(false);
  const [errors, setErrors] = useState<Errors>({});
  const [serverError, setServerError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [submitted, setSubmitted] = useState<{ hasAccount: boolean } | null>(null);
  const [title, setTitle] = useState(jobTitle ?? '');
  const fileInput = useRef<HTMLInputElement>(null);
  const errorSummary = useRef<HTMLDivElement>(null);

  // The apply link normally carries the title; look it up only when it does not.
  useEffect(() => {
    if (jobTitle || !jobId) return;
    let cancelled = false;
    (async () => {
      try {
        const res = await apiFetch(`/api/ads/${encodeURIComponent(jobId)}`);
        if (!res.ok) return;
        const body = await res.json();
        const found = body?.data?.title ?? body?.title;
        if (!cancelled && found) setTitle(found);
      } catch {
        // The heading falls back to a generic one.
      }
    })();
    return () => {
      cancelled = true;
    };
  }, [jobId, jobTitle]);

  const set = (key: keyof FormState) => (value: string) => {
    setForm(prev => ({ ...prev, [key]: value }));
    if (errors[key]) setErrors(prev => ({ ...prev, [key]: undefined }));
  };

  const pickFile = (file: File | null | undefined) => {
    if (!file) return;
    setCv(file);
    setErrors(prev => ({ ...prev, cv: undefined }));
  };

  const registerHref = `/register?returnTo=${encodeURIComponent(returnTo)}`;
  const loginHref = `/login?returnTo=${encodeURIComponent(returnTo)}`;

  const errorList = useMemo(
    () => FIELD_ORDER.filter(key => errors[key]).map(key => ({ key, message: errors[key]! })),
    [errors],
  );

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    setServerError(null);
    const found = validate(form, cv);
    setErrors(found);
    if (Object.keys(found).length > 0) {
      requestAnimationFrame(() => errorSummary.current?.focus());
      return;
    }

    const body = new FormData();
    body.append('application', new Blob([JSON.stringify(toPayload(form, jobId))], { type: 'application/json' }));
    body.append('cv', cv as File);

    setSubmitting(true);
    try {
      const res = await apiFetch('/api/public/applications', { method: 'POST', body });
      const data = await res.json().catch(() => null);
      if (!res.ok) {
        setServerError(
          data?.message ||
            (res.status === 429
              ? 'Too many attempts. Please wait a minute and try again.'
              : 'We could not submit your application. Please try again.'),
        );
        requestAnimationFrame(() => errorSummary.current?.focus());
        return;
      }
      setSubmitted({ hasAccount: Boolean(data?.hasAccount) });
      window.scrollTo({ top: 0 });
    } catch {
      setServerError('We could not reach the server. Check your connection and try again.');
    } finally {
      setSubmitting(false);
    }
  };

  const heading = (
    <h1 className="mb-6 text-[#05527E]">
      <span className="block text-2xl font-light uppercase tracking-[0.04em] sm:text-3xl">Application for</span>
      <span className="block text-2xl font-bold uppercase tracking-[0.02em] sm:text-3xl">{title || 'this position'}</span>
    </h1>
  );

  if (submitted) {
    return (
      <div className="mx-auto max-w-3xl px-4 py-10 sm:px-6">
        {heading}
        <div className="rounded-[2px] border-t-2 border-[#047469] bg-white p-8 shadow-lg" role="status">
          <CheckCircleIcon className="mb-4 h-10 w-10 text-[#047469]" aria-hidden="true" />
          <h2 className="text-xl font-semibold text-[#0F172A]">Thank you, your application has been submitted</h2>
          <p className="mt-2 text-sm text-[#475569]">
            We have received your application{title ? ` for ${title}` : ''}. Our recruitment team will be in touch
            at {form.email.trim()} if your application is taken further.
          </p>
          {submitted.hasAccount ? (
            <p className="mt-6 text-sm text-[#475569]">
              This email already has an account.{' '}
              <Link href="/login" className="font-semibold text-[#05527E] underline-offset-4 hover:underline">
                Sign in
              </Link>{' '}
              to follow your application.
            </p>
          ) : (
            <div className="mt-6 rounded-[2px] bg-[#F8FAFC] p-5">
              <p className="text-sm font-semibold text-[#0F172A]">Want to track your application?</p>
              <p className="mt-1 text-sm text-[#475569]">
                Create an account with {form.email.trim()} and this application will be waiting in your portal.
              </p>
              <Link
                href="/register"
                className="mt-4 inline-flex items-center gap-2 rounded-[2px] bg-[#F1C54B] px-5 py-2.5 text-sm font-semibold text-[#0F172A] hover:bg-[#F1C54B]/90"
              >
                <UserPlusIcon className="h-4 w-4" aria-hidden="true" />
                Create an account
              </Link>
            </div>
          )}
          <Link href="/jobs" className="mt-8 inline-block text-sm font-medium text-[#05527E] hover:underline">
            Browse more positions
          </Link>
        </div>
      </div>
    );
  }

  return (
    <div className="mx-auto max-w-6xl px-4 py-10 sm:px-6 lg:grid lg:grid-cols-[13rem_minmax(0,1fr)] lg:gap-10">
      {/* Section menu, as on the TalentLink form */}
      <nav aria-label="Application sections" className="hidden lg:block">
        <ul className="sticky top-6 divide-y divide-[#E2E8F0] bg-white px-4 py-2 shadow-sm">
          {SECTIONS.map(section => (
            <li key={section.id}>
              <a href={`#${section.id}`} className="block py-3 text-sm font-semibold text-[#0F172A] hover:text-[#05527E]">
                {section.title}
              </a>
            </li>
          ))}
        </ul>
      </nav>

      <div className="mx-auto w-full max-w-3xl">
        {heading}

        {/* Account is optional */}
        <div className="mb-2 rounded-[2px] border-t-2 border-[#0F172A] bg-white px-6 py-5 shadow-sm sm:px-10">
          <p className="text-xs uppercase tracking-[0.08em] text-[#475569]">No account needed</p>
          <p className="mt-2 text-sm text-[#334155]">
            You can apply below without registering. Create an account if you would like to track this and
            future applications.
          </p>
          <div className="mt-4 flex flex-wrap gap-3">
            <Link
              href={registerHref}
              className="inline-flex items-center gap-2 rounded-[2px] border-2 border-[#F1C54B] px-4 py-2 text-sm font-semibold text-[#B7791F] hover:bg-[#F1C54B]/10"
            >
              <UserPlusIcon className="h-4 w-4" aria-hidden="true" />
              Create an account
            </Link>
            <Link
              href={loginHref}
              className="inline-flex items-center rounded-[2px] px-2 py-2 text-sm font-medium text-[#05527E] hover:underline"
            >
              Already registered? Sign in
            </Link>
          </div>
        </div>

        <form onSubmit={handleSubmit} noValidate className="shadow-lg">
          {(errorList.length > 0 || serverError) && (
            <div
              ref={errorSummary}
              tabIndex={-1}
              role="alert"
              className="border-l-[3px] border-l-[#D63050] bg-[#FFF1F2] px-6 py-4 text-sm text-[#9F1239] focus:outline-none"
            >
              <p className="flex items-center gap-2 font-semibold">
                <ExclamationTriangleIcon className="h-5 w-5" aria-hidden="true" />
                {serverError ?? 'Please correct the following before submitting:'}
              </p>
              {!serverError && (
                <ul className="mt-2 list-disc space-y-0.5 pl-6">
                  {errorList.map(({ key, message }) => (
                    <li key={key}>
                      <a href={`#${key === 'cv' ? 'cv-upload' : key}`} className="underline-offset-2 hover:underline">
                        {message}
                      </a>
                    </li>
                  ))}
                </ul>
              )}
            </div>
          )}

          <Section id="personal-information" title="Personal Information">
            <p className="text-xs font-bold uppercase tracking-[0.06em] text-[#334155]">
              I declare that the below information is true and accurate. I acknowledge that misrepresentations
              and/or omissions made by me may prejudice my application.
            </p>
            <TextInput id="firstName" label="First name" required value={form.firstName} onChange={set('firstName')}
              error={errors.firstName} autoComplete="given-name" maxLength={100} />
            <TextInput id="lastName" label="Last name" required value={form.lastName} onChange={set('lastName')}
              error={errors.lastName} autoComplete="family-name" maxLength={100} />
            <TextInput id="email" label="Email address" type="email" required value={form.email} onChange={set('email')}
              error={errors.email} autoComplete="email" hint="Please use email format: name@example.com" maxLength={254} />
            <TextInput id="alternativeEmail" label="Alternative email" type="email" value={form.alternativeEmail}
              onChange={set('alternativeEmail')} error={errors.alternativeEmail}
              hint="Please use email format: name@example.com" maxLength={254} />
            <PhoneInput label="Phone (Mobile)" codeId="mobileCode" numberId="mobileNumber" required
              code={form.mobileCode} number={form.mobileNumber} onCode={set('mobileCode')} onNumber={set('mobileNumber')}
              error={errors.mobileNumber} />
            <PhoneInput label="Phone (Home)" codeId="homeCode" numberId="homeNumber"
              code={form.homeCode} number={form.homeNumber} onCode={set('homeCode')} onNumber={set('homeNumber')}
              error={errors.homeNumber} />
            <SelectInput id="saCitizenOrPermanentResident" required options={YES_NO}
              label="Are you a South African citizen or do you have Permanent Residency?"
              value={form.saCitizenOrPermanentResident} onChange={set('saCitizenOrPermanentResident')}
              error={errors.saCitizenOrPermanentResident} />
            {form.saCitizenOrPermanentResident === 'No' && (
              <SelectInput id="workPermit" required options={YES_NO}
                label="Do you have a work permit or are you eligible to work in South Africa?"
                value={form.workPermit} onChange={set('workPermit')} error={errors.workPermit} />
            )}
            <TextInput id="idPassportNumber" label="ID / Passport number" required value={form.idPassportNumber}
              onChange={set('idPassportNumber')} error={errors.idPassportNumber} maxLength={30} />

            <p className="text-sm text-[#475569]">
              The following statutory information is required by the South African Department of Employment and Labour.
            </p>
            <SelectInput id="ethnicity" label="Ethnicity" required options={ETHNICITY_OPTIONS}
              value={form.ethnicity} onChange={set('ethnicity')} error={errors.ethnicity} />
            <SelectInput id="gender" label="Gender" required options={GENDER_OPTIONS}
              value={form.gender} onChange={set('gender')} error={errors.gender} />
            <SelectInput id="disability" label="Do you have a disability?" required options={YES_NO}
              value={form.disability} onChange={set('disability')} error={errors.disability} />
            {form.disability === 'Yes' && (
              <TextInput id="disabilityDetails" label="If disabled, please specify the nature of your disability" required
                value={form.disabilityDetails} onChange={set('disabilityDetails')} error={errors.disabilityDetails}
                maxLength={500} />
            )}
            <SelectInput id="nationality" label="Nationality" required options={NATIONALITY_OPTIONS}
              value={form.nationality} onChange={set('nationality')} error={errors.nationality} />
          </Section>

          <Section id="questionnaire" title="Questionnaire">
            <p className="text-xs font-bold uppercase tracking-[0.06em] text-[#334155]">
              Please capture your highest qualification first.
            </p>
            <SelectInput id="highestQualification" label="Qualification completed" required options={QUALIFICATION_OPTIONS}
              value={form.highestQualification} onChange={set('highestQualification')} error={errors.highestQualification} />
            <TextInput id="qualificationName" label="Name of highest qualification completed" value={form.qualificationName}
              onChange={set('qualificationName')} error={errors.qualificationName} maxLength={200} />

            <p className="pt-2 text-xs font-bold uppercase tracking-[0.06em] text-[#334155]">Employment information</p>
            <TextInput id="currentJobTitle" label="Current job title" value={form.currentJobTitle}
              onChange={set('currentJobTitle')} error={errors.currentJobTitle} autoComplete="organization-title" maxLength={150} />
            <SelectInput id="yearsInCurrentRole" label="Total years in current job title" required options={YEARS_IN_ROLE_OPTIONS}
              value={form.yearsInCurrentRole} onChange={set('yearsInCurrentRole')} error={errors.yearsInCurrentRole} />
            <SelectInput id="referralSource" label="How did you hear about us?" required options={REFERRAL_SOURCE_OPTIONS}
              value={form.referralSource} onChange={set('referralSource')} error={errors.referralSource} />
          </Section>

          <Section id="cv" title="CV">
            <div>
              <Label htmlFor="cv-upload" required>Attached CV</Label>
              <div
                onDragOver={e => { e.preventDefault(); setDragging(true); }}
                onDragLeave={() => setDragging(false)}
                onDrop={e => { e.preventDefault(); setDragging(false); pickFile(e.dataTransfer.files?.[0]); }}
                className={`flex flex-col items-center justify-center gap-2 rounded-[2px] border border-dashed px-4 py-6 text-sm ${
                  errors.cv ? 'border-[#D63050]' : dragging ? 'border-[#05527E] bg-[#05527E]/5' : 'border-[#94A3B8]'
                }`}
              >
                {cv ? (
                  <div className="flex items-center gap-3 text-[#0F172A]">
                    <DocumentTextIcon className="h-5 w-5 text-[#05527E]" aria-hidden="true" />
                    <span className="font-medium">{cv.name}</span>
                    <span className="text-xs text-[#64748B]">({Math.max(1, Math.round(cv.size / 1024))} KB)</span>
                    <button
                      type="button"
                      onClick={() => { setCv(null); if (fileInput.current) fileInput.current.value = ''; }}
                      className="rounded p-1 text-[#64748B] hover:text-[#B91C1C]"
                      aria-label="Remove CV"
                    >
                      <XMarkIcon className="h-4 w-4" aria-hidden="true" />
                    </button>
                  </div>
                ) : (
                  <button
                    type="button"
                    onClick={() => fileInput.current?.click()}
                    className="inline-flex items-center gap-2 font-medium text-[#05527E] hover:underline"
                  >
                    <ArrowUpTrayIcon className="h-4 w-4" aria-hidden="true" />
                    Upload file <span className="font-normal text-[#64748B]">or drop a file here</span>
                  </button>
                )}
                <input
                  ref={fileInput}
                  id="cv-upload"
                  type="file"
                  className="sr-only"
                  accept=".pdf,.doc,.docx,.rtf,.txt"
                  aria-describedby="cv-help"
                  onChange={e => pickFile(e.target.files?.[0])}
                />
              </div>
              <p id="cv-help" className="mt-2 text-xs text-[#64748B]">
                Accepted file formats: pdf, doc, docx, rtf, txt. Maximum file size: 10 MB.
              </p>
              <FieldError id="cv-error" message={errors.cv} />
            </div>
          </Section>

          <Section id="data-privacy-statement" title="Data Privacy Statement">
            <SelectInput
              id="privacyConsent"
              required
              placeholder="Please agree"
              options={[I_AGREE]}
              label={
                <>
                  By selecting &ldquo;I agree&rdquo; you confirm that you have read, understand and consent to the{' '}
                  <a href="/privacy" target="_blank" rel="noopener noreferrer" className="text-[#05527E] underline">
                    Data Privacy Statement
                  </a>
                  .
                </>
              }
              value={form.privacyConsent}
              onChange={set('privacyConsent')}
              error={errors.privacyConsent}
            />
          </Section>

          <div className="border-t border-[#E2E8F0] bg-white px-6 py-6 sm:px-10">
            <button
              type="submit"
              disabled={submitting}
              className="w-full rounded-[2px] bg-[#F1C54B] px-6 py-3 text-sm font-semibold text-[#0F172A] shadow-sm transition-colors hover:bg-[#F1C54B]/90 disabled:cursor-not-allowed disabled:opacity-60"
            >
              {submitting ? 'Submitting…' : 'Submit'}
            </button>
          </div>
        </form>
      </div>
    </div>
  );
}
