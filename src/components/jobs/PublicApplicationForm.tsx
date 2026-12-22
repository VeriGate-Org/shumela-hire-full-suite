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
  /**
   * Set when a signed-in applicant is applying. The form is pre-filled from their profile, the
   * email is the account's, it posts to the signed-in endpoint, and their answers update their
   * profile. Absent for a guest.
   */
  signedIn?: { name: string; email: string; initial?: Partial<FormState> };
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
  rightToWorkStatus: string;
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
  rightToWorkStatus: '',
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
/** Certificates are often scanned, so images are accepted as well as documents. */
export const QUALIFICATION_EXTENSIONS = ['pdf', 'doc', 'docx', 'jpg', 'jpeg', 'png'];
export const MAX_QUALIFICATION_FILES = 5;
/** Everything travels in one request, and the server accepts at most 15 MB per request. */
export const MAX_TOTAL_UPLOAD_BYTES = 14 * 1024 * 1024;
export const I_AGREE = 'I agree';
const EMAIL = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;
const PHONE = /^[0-9 ()-]{6,20}$/;

/**
 * Register #55. The old saCitizenOrPermanentResident/workPermit yes/no pair above stops exactly
 * where IDC's incident started: it cannot tell a naturalised citizen apart from a birthright one,
 * and asks no document of anyone. This is a second, separate, mandatory question — not a
 * replacement for the pair above, which keeps feeding the voluntary EE citizenshipStatus field
 * unchanged.
 */
export const RIGHT_TO_WORK_OPTIONS: ReadonlyArray<{ value: string; label: string }> = [
  { value: 'SOUTH_AFRICAN_CITIZEN', label: 'South African citizen (by birth)' },
  { value: 'NATURALIZED_SA_CITIZEN', label: 'South African citizen (naturalised)' },
  { value: 'PERMANENT_RESIDENT', label: 'Permanent resident' },
  { value: 'WORK_PERMIT_VISA_HOLDER', label: 'Work permit / visa holder' },
  { value: 'ASYLUM_SEEKER', label: 'Asylum seeker' },
  { value: 'FOREIGN_NATIONAL_OTHER', label: 'Foreign national (other)' },
];
const RIGHT_TO_WORK_VALUES = RIGHT_TO_WORK_OPTIONS.map(o => o.value);

type ErrorKey = keyof FormState | 'cv' | 'qualifications' | 'rightToWorkProof';
type Errors = Partial<Record<ErrorKey, string>>;

const extensionOf = (file: File) => (file.name.includes('.') ? file.name.split('.').pop()!.toLowerCase() : '');

/** Client-side mirror of the server's rules, so problems show beside the field that has them. */
export function validate(
  form: FormState,
  cv: File | null,
  qualifications: File[] = [],
  rightToWorkProof: File | null = null,
): Errors {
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
  need('rightToWorkStatus', 'Tell us your citizenship / right-to-work status');
  if (form.rightToWorkStatus && form.rightToWorkStatus !== 'SOUTH_AFRICAN_CITIZEN') {
    if (!rightToWorkProof) {
      e.rightToWorkProof = 'A supporting document is required for your declared citizenship / right-to-work status';
    } else if (!QUALIFICATION_EXTENSIONS.includes(extensionOf(rightToWorkProof))) {
      e.rightToWorkProof = 'Upload a PDF, Word document or image (jpg, png)';
    } else if (rightToWorkProof.size > MAX_CV_BYTES) {
      e.rightToWorkProof = 'This file is larger than the 10 MB limit';
    }
  }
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
    if (!CV_EXTENSIONS.includes(extensionOf(cv))) e.cv = 'Upload a PDF, Word document (doc, docx), RTF or text file';
    else if (cv.size > MAX_CV_BYTES) e.cv = 'Your CV is larger than the 10 MB limit';
  }

  // Qualifications are optional; when attached they must be documents or scans, and the whole
  // upload must fit in one request.
  if (qualifications.length > MAX_QUALIFICATION_FILES) {
    e.qualifications = `Attach at most ${MAX_QUALIFICATION_FILES} qualification documents`;
  } else {
    const wrongType = qualifications.find(f => !QUALIFICATION_EXTENSIONS.includes(extensionOf(f)));
    const tooBig = qualifications.find(f => f.size > MAX_CV_BYTES);
    if (wrongType) e.qualifications = `${wrongType.name}: upload a PDF, Word document or image (jpg, png)`;
    else if (tooBig) e.qualifications = `${tooBig.name} is larger than the 10 MB limit`;
  }
  const total = (cv?.size ?? 0) + qualifications.reduce((sum, f) => sum + f.size, 0) + (rightToWorkProof?.size ?? 0);
  if (!e.cv && !e.qualifications && !e.rightToWorkProof && total > MAX_TOTAL_UPLOAD_BYTES) {
    e.qualifications = 'Your CV and qualification documents together are larger than 14 MB';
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
export function toPayload(form: FormState, jobId: string, skills: string[] = []) {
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
    rightToWorkStatus: form.rightToWorkStatus,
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
    skills: skills.length > 0 ? skills : undefined,
    referralSource: form.referralSource,
    privacyConsent: form.privacyConsent === I_AGREE,
  };
}

/** Splits a stored "+27 82 000 0000" back into the dial code and the rest. */
function splitPhone(value?: string | null): { code: string; number: string } {
  const v = (value ?? '').trim();
  if (!v) return { code: '+27', number: '' };
  if (!v.startsWith('+')) return { code: '+27', number: v };
  const compact = v.replace(/\s+/g, '');
  const match = [...DIAL_CODES]
    .map(d => d.code)
    .sort((a, b) => b.length - a.length)
    .find(code => compact.startsWith(code));
  if (!match) return { code: '+27', number: v };
  let rest = v.slice(1);
  for (const digit of match.slice(1)) {
    rest = rest.replace(/^\s*/, '');
    if (rest.startsWith(digit)) rest = rest.slice(1);
  }
  return { code: match, number: rest.trim() };
}

const pick = (value: unknown, options: ReadonlyArray<string>) =>
  typeof value === 'string' && options.includes(value) ? value : '';
const text = (value: unknown) => (typeof value === 'string' ? value : '');

/**
 * The form's starting answers for a signed-in applicant, from GET /api/applicants/me. A stored
 * answer outside the form's list (an older profile's wording) is left blank rather than guessed.
 */
export function profileToForm(profile: Record<string, unknown> | null | undefined): Partial<FormState> {
  if (!profile) return {};
  const mobile = splitPhone(text(profile.phone));
  const home = splitPhone(text(profile.homePhone));
  const citizenship = text(profile.citizenshipStatus).toLowerCase();
  const isSaOrPr = citizenship.startsWith('south african') || citizenship.startsWith('permanent');
  const isForeign = citizenship === 'work permit' || citizenship.startsWith('foreign') || citizenship.startsWith('no work');
  const workPermit = pick(profile.workPermitStatus, YES_NO) || (citizenship === 'work permit' ? 'Yes' : '');
  return {
    firstName: text(profile.name),
    lastName: text(profile.surname),
    email: text(profile.email),
    alternativeEmail: text(profile.alternativeEmail),
    mobileCode: mobile.code,
    mobileNumber: mobile.number,
    homeCode: home.code,
    homeNumber: home.number,
    saCitizenOrPermanentResident: isSaOrPr ? 'Yes' : isForeign ? 'No' : '',
    workPermit: isForeign ? workPermit : '',
    rightToWorkStatus: pick(profile.rightToWorkStatus, RIGHT_TO_WORK_VALUES),
    idPassportNumber: text(profile.idPassportNumber),
    ethnicity: pick(profile.race, ETHNICITY_OPTIONS),
    gender: pick(profile.gender, GENDER_OPTIONS),
    disability: pick(profile.disabilityStatus, YES_NO),
    disabilityDetails: text(profile.disabilityDetails),
    nationality: pick(profile.nationality, NATIONALITY_OPTIONS),
    highestQualification: pick(profile.highestQualification, QUALIFICATION_OPTIONS),
    qualificationName: text(profile.qualificationName),
    currentJobTitle: text(profile.currentJobTitle),
    yearsInCurrentRole: pick(profile.yearsInCurrentRole, YEARS_IN_ROLE_OPTIONS),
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
  id, label, value, onChange, onBlur, error, required, hint, type = 'text', autoComplete, maxLength, readOnly,
}: {
  id: keyof FormState; label: string; value: string; onChange: (v: string) => void; onBlur?: () => void;
  error?: string; required?: boolean; hint?: string; type?: string; autoComplete?: string; maxLength?: number;
  readOnly?: boolean;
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
        readOnly={readOnly}
        onChange={e => onChange(e.target.value)}
        onBlur={onBlur}
        aria-invalid={Boolean(error)}
        aria-describedby={error ? `${id}-error` : hint ? `${id}-hint` : undefined}
        className={`${controlClass(error)} ${readOnly ? 'cursor-not-allowed text-[#475569]' : ''}`}
      />
      {hint && !error && <p id={`${id}-hint`} className="mt-1 text-xs text-[#64748B]">{hint}</p>}
      <FieldError id={`${id}-error`} message={error} />
    </div>
  );
}

function SelectInput({
  id, label, value, onChange, onBlur, options, error, required, placeholder = '--Please Select--',
}: {
  id: keyof FormState; label: React.ReactNode; value: string; onChange: (v: string) => void; onBlur?: () => void;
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
        onBlur={onBlur}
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
  label, codeId, numberId, code, number, onCode, onNumber, onBlur, error, required,
}: {
  label: string; codeId: keyof FormState; numberId: keyof FormState; code: string; number: string;
  onCode: (v: string) => void; onNumber: (v: string) => void; onBlur?: () => void; error?: string; required?: boolean;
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
          onBlur={onBlur}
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
  { id: 'qualification-documents', title: 'Qualifications' },
  { id: 'data-privacy-statement', title: 'Data Privacy Statement' },
] as const;

// ── The form ──────────────────────────────────────────────────────────────

export default function PublicApplicationForm({ jobId, jobTitle, returnTo, signedIn }: PublicApplicationFormProps) {
  const [form, setForm] = useState<FormState>(() =>
    signedIn ? { ...EMPTY, ...signedIn.initial, email: signedIn.email, privacyConsent: '' } : EMPTY,
  );
  const [cv, setCv] = useState<File | null>(null);
  const [qualifications, setQualifications] = useState<File[]>([]);
  const [rightToWorkProof, setRightToWorkProof] = useState<File | null>(null);
  const [skills, setSkills] = useState<string[]>([]);
  const [skillDraft, setSkillDraft] = useState('');
  const [dragging, setDragging] = useState<'cv' | 'qualifications' | 'rightToWorkProof' | null>(null);
  // A field's error shows once the applicant has been to it, not while the form is still blank.
  const [touched, setTouched] = useState<Set<ErrorKey>>(new Set());
  const [serverError, setServerError] = useState<string | null>(null);
  const [submitting, setSubmitting] = useState(false);
  const [submitted, setSubmitted] = useState<{ hasAccount: boolean; referenceNumber?: string } | null>(null);
  const [title, setTitle] = useState(jobTitle ?? '');
  const fileInput = useRef<HTMLInputElement>(null);
  const qualificationInput = useRef<HTMLInputElement>(null);
  const rightToWorkProofInput = useRef<HTMLInputElement>(null);
  const errorSummary = useRef<HTMLDivElement>(null);

  const errors = useMemo(
    () => validate(form, cv, qualifications, rightToWorkProof),
    [form, cv, qualifications, rightToWorkProof],
  );
  const shown: Errors = useMemo(() => {
    const visible: Errors = {};
    for (const key of Object.keys(errors) as ErrorKey[]) {
      if (touched.has(key)) visible[key] = errors[key];
    }
    return visible;
  }, [errors, touched]);
  const remaining = Object.keys(errors).length;
  const touch = (key: ErrorKey) => () =>
    setTouched(prev => (prev.has(key) ? prev : new Set(prev).add(key)));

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
  };

  // A dropdown is answered the moment it changes, so it counts as visited straight away.
  const choose = (key: keyof FormState) => (value: string) => {
    set(key)(value);
    touch(key)();
  };

  const pickFile = (file: File | null | undefined) => {
    if (!file) return;
    setCv(file);
    touch('cv')();
  };

  const pickRightToWorkProof = (file: File | null | undefined) => {
    if (!file) return;
    setRightToWorkProof(file);
    touch('rightToWorkProof')();
  };

  const addQualifications = (files: FileList | null | undefined) => {
    if (!files || files.length === 0) return;
    const incoming = Array.from(files);
    setQualifications(prev => {
      const names = new Set(prev.map(f => `${f.name}:${f.size}`));
      return [...prev, ...incoming.filter(f => !names.has(`${f.name}:${f.size}`))];
    });
    touch('qualifications')();
    if (qualificationInput.current) qualificationInput.current.value = '';
  };

  const removeQualification = (index: number) =>
    setQualifications(prev => prev.filter((_, i) => i !== index));

  const addSkill = () => {
    const skill = skillDraft.trim();
    if (!skill || skills.includes(skill)) {
      setSkillDraft('');
      return;
    }
    setSkills(prev => [...prev, skill]);
    setSkillDraft('');
  };

  const removeSkill = (index: number) =>
    setSkills(prev => prev.filter((_, i) => i !== index));

  const registerHref = `/register?returnTo=${encodeURIComponent(returnTo)}`;
  const loginHref = `/login?returnTo=${encodeURIComponent(returnTo)}`;

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    // The button is disabled until the form is complete; this guards Enter-to-submit as well.
    if (remaining > 0 || submitting) return;
    setServerError(null);

    const body = new FormData();
    body.append('application', new Blob([JSON.stringify(toPayload(form, jobId, skills))], { type: 'application/json' }));
    body.append('cv', cv as File);
    for (const file of qualifications) body.append('qualifications', file);
    if (rightToWorkProof) body.append('rightToWorkProof', rightToWorkProof);

    setSubmitting(true);
    try {
      const res = await apiFetch(signedIn ? '/api/applications/form' : '/api/public/applications', {
        method: 'POST',
        body,
      });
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
      setSubmitted({ hasAccount: Boolean(data?.hasAccount), referenceNumber: data?.referenceNumber });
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
      <div className="idc-apply-form mx-auto max-w-3xl px-4 py-10 sm:px-6">
        {heading}
        <div className="rounded-[2px] border-t-2 border-[#047469] bg-white p-8 shadow-lg" role="status">
          <CheckCircleIcon className="mb-4 h-10 w-10 text-[#047469]" aria-hidden="true" />
          <h2 className="text-xl font-semibold text-[#0F172A]">Thank you, your application has been submitted</h2>
          <p className="mt-2 text-sm text-[#475569]">
            We have received your application{title ? ` for ${title}` : ''}. Our recruitment team will be in touch
            at {form.email.trim()} if your application is taken further.
          </p>
          {submitted.referenceNumber && (
            <p className="mt-4 text-sm text-[#475569]">
              Your reference number is{' '}
              <span className="font-mono text-base font-semibold tracking-wide text-[#0F172A]">
                {submitted.referenceNumber}
              </span>
              . Please quote it if you contact us about this application.
            </p>
          )}
          {signedIn ? (
            <Link
              href="/candidate/applications"
              className="mt-6 inline-flex items-center gap-2 rounded-[2px] bg-[#F1C54B] px-5 py-2.5 text-sm font-semibold text-[#0F172A] hover:bg-[#F1C54B]/90"
            >
              View my applications
            </Link>
          ) : submitted.hasAccount ? (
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
          <Link
            href={signedIn ? '/candidate/jobs' : '/jobs'}
            className="mt-8 block text-sm font-medium text-[#05527E] hover:underline"
          >
            Browse more positions
          </Link>
        </div>
      </div>
    );
  }

  return (
    <div className="idc-apply-form mx-auto max-w-6xl px-4 py-10 sm:px-6 lg:grid lg:grid-cols-[13rem_minmax(0,1fr)] lg:gap-10">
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

        {signedIn ? (
          <div className="mb-2 rounded-[2px] border-t-2 border-[#0F172A] bg-white px-6 py-5 shadow-sm sm:px-10">
            <p className="text-xs uppercase tracking-[0.08em] text-[#475569]">Applying as</p>
            <p className="mt-1 text-sm font-semibold text-[#0F172A]">
              {signedIn.name} <span className="font-normal text-[#475569]">· {signedIn.email}</span>
            </p>
            <p className="mt-2 text-sm text-[#334155]">
              We have filled in what your profile already holds. Check it, complete anything missing, and your
              answers will also update your profile.
            </p>
          </div>
        ) : (
          <>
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
          </>
        )}

        <form onSubmit={handleSubmit} noValidate className="shadow-lg">
          {serverError && (
            <div
              ref={errorSummary}
              tabIndex={-1}
              role="alert"
              className="border-l-[3px] border-l-[#D63050] bg-[#FFF1F2] px-6 py-4 text-sm text-[#9F1239] focus:outline-none"
            >
              <p className="flex items-center gap-2 font-semibold">
                <ExclamationTriangleIcon className="h-5 w-5" aria-hidden="true" />
                {serverError}
              </p>
            </div>
          )}

          <Section id="personal-information" title="Personal Information">
            <p className="text-xs font-bold uppercase tracking-[0.06em] text-[#334155]">
              I declare that the below information is true and accurate. I acknowledge that misrepresentations
              and/or omissions made by me may prejudice my application.
            </p>
            <TextInput id="firstName" label="First name" required value={form.firstName} onChange={set('firstName')} onBlur={touch('firstName')}
              error={shown.firstName} autoComplete="given-name" maxLength={100} />
            <TextInput id="lastName" label="Last name" required value={form.lastName} onChange={set('lastName')} onBlur={touch('lastName')}
              error={shown.lastName} autoComplete="family-name" maxLength={100} />
            <TextInput id="email" label="Email address" type="email" required value={form.email} onChange={set('email')} onBlur={touch('email')}
              readOnly={Boolean(signedIn)}
              error={shown.email} autoComplete="email" maxLength={254}
              hint={signedIn ? 'Your account email. Applications and updates are sent here.' : 'Please use email format: name@example.com'} />
            <TextInput id="alternativeEmail" label="Alternative email" type="email" value={form.alternativeEmail}
              onChange={set('alternativeEmail')} onBlur={touch('alternativeEmail')} error={shown.alternativeEmail}
              hint="Please use email format: name@example.com" maxLength={254} />
            <PhoneInput label="Phone (Mobile)" codeId="mobileCode" numberId="mobileNumber" required
              code={form.mobileCode} number={form.mobileNumber} onCode={set('mobileCode')} onNumber={set('mobileNumber')} onBlur={touch('mobileNumber')}
              error={shown.mobileNumber} />
            <PhoneInput label="Phone (Home)" codeId="homeCode" numberId="homeNumber"
              code={form.homeCode} number={form.homeNumber} onCode={set('homeCode')} onNumber={set('homeNumber')} onBlur={touch('homeNumber')}
              error={shown.homeNumber} />
            <SelectInput id="saCitizenOrPermanentResident" required options={YES_NO}
              label="Are you a South African citizen or do you have Permanent Residency?"
              value={form.saCitizenOrPermanentResident} onChange={choose('saCitizenOrPermanentResident')} onBlur={touch('saCitizenOrPermanentResident')}
              error={shown.saCitizenOrPermanentResident} />
            {form.saCitizenOrPermanentResident === 'No' && (
              <SelectInput id="workPermit" required options={YES_NO}
                label="Do you have a work permit or are you eligible to work in South Africa?"
                value={form.workPermit} onChange={choose('workPermit')} onBlur={touch('workPermit')} error={shown.workPermit} />
            )}
            <div>
              <Label htmlFor="rightToWorkStatus" required>
                Which of the following best describes your citizenship / right to work in South Africa?
              </Label>
              <select
                id="rightToWorkStatus"
                name="rightToWorkStatus"
                value={form.rightToWorkStatus}
                onChange={e => choose('rightToWorkStatus')(e.target.value)}
                onBlur={touch('rightToWorkStatus')}
                aria-invalid={Boolean(shown.rightToWorkStatus)}
                aria-describedby={shown.rightToWorkStatus ? 'rightToWorkStatus-error' : undefined}
                className={controlClass(shown.rightToWorkStatus)}
              >
                <option value="">--Please Select--</option>
                {RIGHT_TO_WORK_OPTIONS.map(option => (
                  <option key={option.value} value={option.value}>{option.label}</option>
                ))}
              </select>
              <FieldError id="rightToWorkStatus-error" message={shown.rightToWorkStatus} />
            </div>
            {form.rightToWorkStatus && form.rightToWorkStatus !== 'SOUTH_AFRICAN_CITIZEN' && (
              <div>
                <Label htmlFor="right-to-work-proof-upload" required>
                  Proof of permanent residency, work permit/visa, naturalisation, or asylum status
                </Label>
                <div
                  onDragOver={e => { e.preventDefault(); setDragging('rightToWorkProof'); }}
                  onDragLeave={() => setDragging(null)}
                  onDrop={e => { e.preventDefault(); setDragging(null); pickRightToWorkProof(e.dataTransfer.files?.[0]); }}
                  className={`flex flex-col items-center justify-center gap-2 rounded-[2px] border border-dashed px-4 py-6 text-sm ${
                    shown.rightToWorkProof ? 'border-[#D63050]' : dragging === 'rightToWorkProof' ? 'border-[#05527E] bg-[#05527E]/5' : 'border-[#94A3B8]'
                  }`}
                >
                  {rightToWorkProof ? (
                    <div className="flex items-center gap-3 text-[#0F172A]">
                      <DocumentTextIcon className="h-5 w-5 text-[#05527E]" aria-hidden="true" />
                      <span className="font-medium">{rightToWorkProof.name}</span>
                      <span className="text-xs text-[#64748B]">({Math.max(1, Math.round(rightToWorkProof.size / 1024))} KB)</span>
                      <button
                        type="button"
                        onClick={() => { setRightToWorkProof(null); touch('rightToWorkProof')(); if (rightToWorkProofInput.current) rightToWorkProofInput.current.value = ''; }}
                        className="rounded p-1 text-[#64748B] hover:text-[#B91C1C]"
                        aria-label="Remove right-to-work document"
                      >
                        <XMarkIcon className="h-4 w-4" aria-hidden="true" />
                      </button>
                    </div>
                  ) : (
                    <button
                      type="button"
                      onClick={() => rightToWorkProofInput.current?.click()}
                      className="inline-flex items-center gap-2 font-medium text-[#05527E] hover:underline"
                    >
                      <ArrowUpTrayIcon className="h-4 w-4" aria-hidden="true" />
                      Upload file <span className="font-normal text-[#64748B]">or drop a file here</span>
                    </button>
                  )}
                  <input
                    ref={rightToWorkProofInput}
                    id="right-to-work-proof-upload"
                    type="file"
                    className="sr-only"
                    accept=".pdf,.doc,.docx,.jpg,.jpeg,.png"
                    aria-describedby="right-to-work-proof-help"
                    onChange={e => pickRightToWorkProof(e.target.files?.[0])}
                  />
                </div>
                <p id="right-to-work-proof-help" className="mt-2 text-xs text-[#64748B]">
                  Accepted file formats: pdf, doc, docx, jpg, png. Maximum file size: 10 MB.
                </p>
                <FieldError id="rightToWorkProof-error" message={shown.rightToWorkProof} />
              </div>
            )}
            <TextInput id="idPassportNumber" label="ID / Passport number" required value={form.idPassportNumber}
              onChange={set('idPassportNumber')} onBlur={touch('idPassportNumber')} error={shown.idPassportNumber} maxLength={30} />

            <p className="text-sm text-[#475569]">
              The following statutory information is required by the South African Department of Employment and Labour.
            </p>
            <SelectInput id="ethnicity" label="Ethnicity" required options={ETHNICITY_OPTIONS}
              value={form.ethnicity} onChange={choose('ethnicity')} onBlur={touch('ethnicity')} error={shown.ethnicity} />
            <SelectInput id="gender" label="Gender" required options={GENDER_OPTIONS}
              value={form.gender} onChange={choose('gender')} onBlur={touch('gender')} error={shown.gender} />
            <SelectInput id="disability" label="Do you have a disability?" required options={YES_NO}
              value={form.disability} onChange={choose('disability')} onBlur={touch('disability')} error={shown.disability} />
            {form.disability === 'Yes' && (
              <TextInput id="disabilityDetails" label="If disabled, please specify the nature of your disability" required
                value={form.disabilityDetails} onChange={set('disabilityDetails')} onBlur={touch('disabilityDetails')} error={shown.disabilityDetails}
                maxLength={500} />
            )}
            <SelectInput id="nationality" label="Nationality" required options={NATIONALITY_OPTIONS}
              value={form.nationality} onChange={choose('nationality')} onBlur={touch('nationality')} error={shown.nationality} />
          </Section>

          <Section id="questionnaire" title="Questionnaire">
            <p className="text-xs font-bold uppercase tracking-[0.06em] text-[#334155]">
              Please capture your highest qualification first.
            </p>
            <SelectInput id="highestQualification" label="Qualification completed" required options={QUALIFICATION_OPTIONS}
              value={form.highestQualification} onChange={choose('highestQualification')} onBlur={touch('highestQualification')} error={shown.highestQualification} />
            <TextInput id="qualificationName" label="Name of highest qualification completed" value={form.qualificationName}
              onChange={set('qualificationName')} onBlur={touch('qualificationName')} error={shown.qualificationName} maxLength={200} />

            <p className="pt-2 text-xs font-bold uppercase tracking-[0.06em] text-[#334155]">Employment information</p>
            <TextInput id="currentJobTitle" label="Current job title" value={form.currentJobTitle}
              onChange={set('currentJobTitle')} onBlur={touch('currentJobTitle')} error={shown.currentJobTitle} autoComplete="organization-title" maxLength={150} />
            <div>
              <Label htmlFor="skill-draft">Skills (optional)</Label>
              <div className="flex gap-2">
                <input
                  id="skill-draft"
                  name="skill-draft"
                  type="text"
                  value={skillDraft}
                  maxLength={100}
                  placeholder="e.g. Project Management"
                  onChange={e => setSkillDraft(e.target.value)}
                  onKeyDown={e => {
                    if (e.key === 'Enter') {
                      e.preventDefault();
                      addSkill();
                    }
                  }}
                  className={controlClass()}
                />
                <button
                  type="button"
                  onClick={addSkill}
                  className="shrink-0 rounded-[2px] border border-[#05527E] px-4 text-sm font-medium text-[#05527E] transition-colors hover:bg-[#05527E]/5"
                >
                  Add
                </button>
              </div>
              {skills.length > 0 && (
                <div className="mt-2 flex flex-wrap gap-2">
                  {skills.map((skill, index) => (
                    <span
                      key={`${skill}-${index}`}
                      className="flex items-center gap-1.5 rounded-full bg-[#F1F5F9] px-3 py-1 text-sm text-[#0F172A]"
                    >
                      {skill}
                      <button
                        type="button"
                        onClick={() => removeSkill(index)}
                        aria-label={`Remove ${skill}`}
                        className="text-[#64748B] hover:text-[#B91C1C]"
                      >
                        ×
                      </button>
                    </span>
                  ))}
                </div>
              )}
            </div>
            <SelectInput id="yearsInCurrentRole" label="Total years in current job title" required options={YEARS_IN_ROLE_OPTIONS}
              value={form.yearsInCurrentRole} onChange={choose('yearsInCurrentRole')} onBlur={touch('yearsInCurrentRole')} error={shown.yearsInCurrentRole} />
            <SelectInput id="referralSource" label="How did you hear about us?" required options={REFERRAL_SOURCE_OPTIONS}
              value={form.referralSource} onChange={choose('referralSource')} onBlur={touch('referralSource')} error={shown.referralSource} />
          </Section>

          <Section id="cv" title="CV">
            <div>
              <Label htmlFor="cv-upload" required>Attached CV</Label>
              <div
                onDragOver={e => { e.preventDefault(); setDragging('cv'); }}
                onDragLeave={() => setDragging(null)}
                onDrop={e => { e.preventDefault(); setDragging(null); pickFile(e.dataTransfer.files?.[0]); }}
                className={`flex flex-col items-center justify-center gap-2 rounded-[2px] border border-dashed px-4 py-6 text-sm ${
                  shown.cv ? 'border-[#D63050]' : dragging === 'cv' ? 'border-[#05527E] bg-[#05527E]/5' : 'border-[#94A3B8]'
                }`}
              >
                {cv ? (
                  <div className="flex items-center gap-3 text-[#0F172A]">
                    <DocumentTextIcon className="h-5 w-5 text-[#05527E]" aria-hidden="true" />
                    <span className="font-medium">{cv.name}</span>
                    <span className="text-xs text-[#64748B]">({Math.max(1, Math.round(cv.size / 1024))} KB)</span>
                    <button
                      type="button"
                      onClick={() => { setCv(null); touch('cv')(); if (fileInput.current) fileInput.current.value = ''; }}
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
              <FieldError id="cv-error" message={shown.cv} />
            </div>
          </Section>

          <Section id="qualification-documents" title="Qualifications">
            <div>
              <Label htmlFor="qualifications-upload">Qualification documents</Label>
              <p className="mb-2 text-sm text-[#475569]">
                Attach copies of your certificates or academic transcripts. Optional, up to {MAX_QUALIFICATION_FILES} files.
              </p>
              <div
                onDragOver={e => { e.preventDefault(); setDragging('qualifications'); }}
                onDragLeave={() => setDragging(null)}
                onDrop={e => { e.preventDefault(); setDragging(null); addQualifications(e.dataTransfer.files); }}
                className={`flex flex-col items-center justify-center gap-2 rounded-[2px] border border-dashed px-4 py-6 text-sm ${
                  shown.qualifications ? 'border-[#D63050]' : dragging === 'qualifications' ? 'border-[#05527E] bg-[#05527E]/5' : 'border-[#94A3B8]'
                }`}
              >
                {qualifications.length > 0 && (
                  <ul className="mb-2 w-full space-y-1" aria-label="Attached qualification documents">
                    {qualifications.map((file, index) => (
                      <li key={`${file.name}:${file.size}`} className="flex items-center justify-center gap-3 text-[#0F172A]">
                        <DocumentTextIcon className="h-5 w-5 text-[#05527E]" aria-hidden="true" />
                        <span className="font-medium">{file.name}</span>
                        <span className="text-xs text-[#64748B]">({Math.max(1, Math.round(file.size / 1024))} KB)</span>
                        <button
                          type="button"
                          onClick={() => removeQualification(index)}
                          className="rounded p-1 text-[#64748B] hover:text-[#B91C1C]"
                          aria-label={`Remove ${file.name}`}
                        >
                          <XMarkIcon className="h-4 w-4" aria-hidden="true" />
                        </button>
                      </li>
                    ))}
                  </ul>
                )}
                {qualifications.length < MAX_QUALIFICATION_FILES && (
                  <button
                    type="button"
                    onClick={() => qualificationInput.current?.click()}
                    className="inline-flex items-center gap-2 font-medium text-[#05527E] hover:underline"
                  >
                    <ArrowUpTrayIcon className="h-4 w-4" aria-hidden="true" />
                    {qualifications.length > 0 ? 'Add another file' : 'Upload files'}{' '}
                    <span className="font-normal text-[#64748B]">or drop files here</span>
                  </button>
                )}
                <input
                  ref={qualificationInput}
                  id="qualifications-upload"
                  type="file"
                  multiple
                  className="sr-only"
                  accept=".pdf,.doc,.docx,.jpg,.jpeg,.png"
                  aria-describedby="qualifications-help"
                  onChange={e => addQualifications(e.target.files)}
                />
              </div>
              <p id="qualifications-help" className="mt-2 text-xs text-[#64748B]">
                Accepted file formats: pdf, doc, docx, jpg, png. Maximum 10 MB per file; your CV and qualifications
                together may not exceed 14 MB.
              </p>
              <FieldError id="qualifications-error" message={shown.qualifications} />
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
              onChange={choose('privacyConsent')} onBlur={touch('privacyConsent')}
              error={shown.privacyConsent}
            />
          </Section>

          <div className="border-t border-[#E2E8F0] bg-white px-6 py-6 sm:px-10">
            {remaining > 0 && (
              <p id="submit-hint" className="mb-3 text-center text-sm text-[#475569]" aria-live="polite">
                {remaining === 1
                  ? 'Complete 1 more required field to submit your application.'
                  : `Complete ${remaining} more required fields to submit your application.`}
              </p>
            )}
            <button
              type="submit"
              disabled={submitting || remaining > 0}
              aria-describedby={remaining > 0 ? 'submit-hint' : undefined}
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
