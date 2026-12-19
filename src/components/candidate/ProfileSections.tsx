'use client';

/**
 * The editable sections of a candidate's own profile: experience, education, skills and
 * documents.
 *
 * <p>Every add, edit, remove and upload control on these tabs used to be markup with no handler.
 * The lists are stored on the applicant record in the same shape the staff profile form writes
 * (components/ApplicantProfile.tsx), so either side can read what the other saved:
 * <ul>
 *   <li>experience — JSON array of {company, position, startDate, endDate, description}</li>
 *   <li>education — JSON array of {institution, degree, fieldOfStudy, graduationYear}</li>
 *   <li>skills — JSON array of names</li>
 * </ul>
 * Each section saves straight away and only says "saved" once the server has accepted it.
 */

import { useRef, useState } from 'react';
import {
  AcademicCapIcon,
  ArrowUpTrayIcon,
  BriefcaseIcon,
  DocumentTextIcon,
  EyeIcon,
  PencilIcon,
  PlusIcon,
  TrashIcon,
  XMarkIcon,
} from '@heroicons/react/24/outline';

export interface StoredExperience {
  company: string;
  position: string;
  startDate: string;
  endDate: string;
  description: string;
}

export interface StoredEducation {
  institution: string;
  degree: string;
  fieldOfStudy: string;
  graduationYear?: number | null;
}

export interface ProfileDocument {
  id: string;
  name: string;
  type: string;
  uploadedAt: string;
  size: number;
}

/** Reads a stored list of objects; tolerates an array, a JSON string, or nothing. */
export function readObjectList(value: unknown): Record<string, unknown>[] {
  if (Array.isArray(value)) return value as Record<string, unknown>[];
  if (typeof value !== 'string' || !value.trim()) return [];
  try {
    const parsed = JSON.parse(value);
    return Array.isArray(parsed) ? (parsed as Record<string, unknown>[]) : [];
  } catch {
    return [];
  }
}

const str = (v: unknown) => (v === null || v === undefined ? '' : String(v));

export function toExperience(entry: Record<string, unknown>): StoredExperience {
  return {
    company: str(entry.company),
    position: str(entry.position),
    startDate: str(entry.startDate),
    endDate: str(entry.endDate),
    description: str(entry.description),
  };
}

export function toEducation(entry: Record<string, unknown>): StoredEducation {
  const year = Number.parseInt(str(entry.graduationYear), 10);
  return {
    institution: str(entry.institution),
    degree: str(entry.degree),
    fieldOfStudy: str(entry.fieldOfStudy),
    graduationYear: Number.isFinite(year) ? year : null,
  };
}

/** "2023-04" or "2023-04-01" → "Apr 2023"; anything unreadable is shown as typed. */
function monthYear(value: string): string {
  if (!value) return '';
  const date = new Date(value.length === 7 ? `${value}-01` : value);
  if (Number.isNaN(date.getTime())) return value;
  return date.toLocaleDateString('en-ZA', { month: 'short', year: 'numeric' });
}

const INPUT =
  'w-full rounded-control border border-border bg-background px-3 py-2 text-sm text-foreground ' +
  'focus:outline-none focus:ring-2 focus:ring-gold-500/60';
const PRIMARY =
  'inline-flex items-center rounded-full bg-gold-500 px-4 py-2 text-sm font-medium text-violet-950 ' +
  'hover:bg-gold-600 disabled:cursor-not-allowed disabled:opacity-60';
const SECONDARY =
  'inline-flex items-center rounded-full border border-border px-4 py-2 text-sm font-medium text-foreground hover:bg-muted';
const ADD =
  'inline-flex items-center px-3 py-2 border border-transparent text-sm font-medium rounded-full text-gold-600 hover:bg-gold-50';
const ICON = 'p-2 text-muted-foreground rounded-full';

function Field({ label, htmlFor, children }: { label: string; htmlFor: string; children: React.ReactNode }) {
  return (
    <div>
      <label htmlFor={htmlFor} className="mb-1 block text-sm font-medium text-foreground">
        {label}
      </label>
      {children}
    </div>
  );
}

function Status({ message, error }: { message: string | null; error: boolean }) {
  if (!message) return null;
  return (
    <p role={error ? 'alert' : 'status'} className={`text-sm ${error ? 'text-red-600' : 'text-green-700'}`}>
      {message}
    </p>
  );
}

/** Runs a save and reports it; the caller's list only changes once the server has accepted it. */
function useSave() {
  const [saving, setSaving] = useState(false);
  const [message, setMessage] = useState<string | null>(null);
  const [error, setError] = useState(false);
  const run = async (work: () => Promise<void>, done = 'Saved.') => {
    setSaving(true);
    setMessage(null);
    try {
      await work();
      setError(false);
      setMessage(done);
      return true;
    } catch (e) {
      setError(true);
      setMessage(e instanceof Error && e.message ? e.message : 'That could not be saved. Try again.');
      return false;
    } finally {
      setSaving(false);
    }
  };
  return { saving, message, error, run };
}

// ── Experience ──────────────────────────────────────────────────────────────

const EMPTY_EXPERIENCE: StoredExperience = { company: '', position: '', startDate: '', endDate: '', description: '' };

export function ExperienceSection({
  items,
  editing,
  onSave,
}: {
  items: StoredExperience[];
  editing: boolean;
  onSave: (next: StoredExperience[]) => Promise<void>;
}) {
  // null: no form open; -1: adding; otherwise the index being edited.
  const [open, setOpen] = useState<number | null>(null);
  const [draft, setDraft] = useState<StoredExperience>(EMPTY_EXPERIENCE);
  const [current, setCurrent] = useState(false);
  const { saving, message, error, run } = useSave();

  const start = (index: number) => {
    const entry = index >= 0 ? items[index] : EMPTY_EXPERIENCE;
    setDraft({ ...entry });
    setCurrent(index >= 0 && !entry.endDate);
    setOpen(index);
  };

  const valid = draft.company.trim() && draft.position.trim() && draft.startDate;

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!valid || open === null) return;
    const entry = { ...draft, company: draft.company.trim(), position: draft.position.trim(), endDate: current ? '' : draft.endDate };
    const next = open === -1 ? [entry, ...items] : items.map((x, i) => (i === open ? entry : x));
    if (await run(() => onSave(next))) setOpen(null);
  };

  const remove = async (index: number) => {
    if (!window.confirm(`Remove ${items[index].position || 'this role'} at ${items[index].company || 'this company'}?`)) return;
    await run(() => onSave(items.filter((_, i) => i !== index)), 'Removed.');
  };

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <h3 className="text-lg font-semibold text-foreground">Work Experience</h3>
        {editing && open === null && (
          <button type="button" onClick={() => start(-1)} className={ADD}>
            <PlusIcon className="w-4 h-4 mr-2" />
            Add Experience
          </button>
        )}
      </div>
      <Status message={message} error={error} />

      {editing && open !== null && (
        <form onSubmit={submit} aria-label={open === -1 ? 'Add experience' : 'Edit experience'}
          className="space-y-4 rounded-control border border-border p-6">
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <Field label="Job title" htmlFor="exp-position">
              <input id="exp-position" className={INPUT} value={draft.position} required
                onChange={e => setDraft({ ...draft, position: e.target.value })} />
            </Field>
            <Field label="Company" htmlFor="exp-company">
              <input id="exp-company" className={INPUT} value={draft.company} required
                onChange={e => setDraft({ ...draft, company: e.target.value })} />
            </Field>
            <Field label="Start date" htmlFor="exp-start">
              <input id="exp-start" type="month" className={INPUT} value={draft.startDate.slice(0, 7)} required
                onChange={e => setDraft({ ...draft, startDate: e.target.value })} />
            </Field>
            <Field label="End date" htmlFor="exp-end">
              <input id="exp-end" type="month" className={INPUT} value={current ? '' : draft.endDate.slice(0, 7)}
                disabled={current} onChange={e => setDraft({ ...draft, endDate: e.target.value })} />
              <label className="mt-2 flex items-center gap-2 text-sm text-foreground">
                <input type="checkbox" checked={current} onChange={e => setCurrent(e.target.checked)} />
                I currently work here
              </label>
            </Field>
          </div>
          <Field label="Description" htmlFor="exp-description">
            <textarea id="exp-description" rows={3} className={INPUT} value={draft.description}
              onChange={e => setDraft({ ...draft, description: e.target.value })} />
          </Field>
          <div className="flex gap-3">
            <button type="submit" className={PRIMARY} disabled={!valid || saving}>
              {saving ? 'Saving…' : 'Save'}
            </button>
            <button type="button" className={SECONDARY} onClick={() => setOpen(null)}>Cancel</button>
          </div>
        </form>
      )}

      {items.length === 0 && open === null && (
        <p className="text-sm text-muted-foreground">
          No work experience added yet.{!editing && ' Choose Edit Profile to add some.'}
        </p>
      )}

      <div className="space-y-6">
        {items.map((exp, index) => (
          <div key={`${exp.company}-${exp.position}-${index}`} className="border border-border rounded-control p-6">
            <div className="flex items-start justify-between">
              <div className="flex items-start space-x-4">
                <div className="w-12 h-12 bg-muted rounded-control flex items-center justify-center">
                  <BriefcaseIcon className="w-6 h-6 text-muted-foreground" />
                </div>
                <div>
                  <h4 className="text-lg font-semibold text-foreground">{exp.position}</h4>
                  <p className="text-gold-600 font-medium">{exp.company}</p>
                  {exp.startDate && (
                    <p className="mt-1 text-sm text-muted-foreground">
                      {monthYear(exp.startDate)} – {exp.endDate ? monthYear(exp.endDate) : 'Present'}
                    </p>
                  )}
                  {exp.description && <p className="text-foreground mt-3 whitespace-pre-line">{exp.description}</p>}
                </div>
              </div>
              {editing && (
                <div className="flex space-x-2">
                  <button type="button" aria-label={`Edit ${exp.position}`} onClick={() => start(index)}
                    className={`${ICON} hover:text-gold-600`} disabled={saving}>
                    <PencilIcon className="w-4 h-4" />
                  </button>
                  <button type="button" aria-label={`Remove ${exp.position}`} onClick={() => remove(index)}
                    className={`${ICON} hover:text-red-600`} disabled={saving}>
                    <TrashIcon className="w-4 h-4" />
                  </button>
                </div>
              )}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}

// ── Education ───────────────────────────────────────────────────────────────

const EMPTY_EDUCATION: StoredEducation = { institution: '', degree: '', fieldOfStudy: '', graduationYear: null };

export function EducationSection({
  items,
  editing,
  onSave,
}: {
  items: StoredEducation[];
  editing: boolean;
  onSave: (next: StoredEducation[]) => Promise<void>;
}) {
  const [open, setOpen] = useState<number | null>(null);
  const [draft, setDraft] = useState<StoredEducation>(EMPTY_EDUCATION);
  const { saving, message, error, run } = useSave();

  const start = (index: number) => {
    setDraft({ ...(index >= 0 ? items[index] : EMPTY_EDUCATION) });
    setOpen(index);
  };

  const valid = draft.institution.trim() && draft.degree.trim();

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!valid || open === null) return;
    const entry = { ...draft, institution: draft.institution.trim(), degree: draft.degree.trim(), fieldOfStudy: draft.fieldOfStudy.trim() };
    const next = open === -1 ? [entry, ...items] : items.map((x, i) => (i === open ? entry : x));
    if (await run(() => onSave(next))) setOpen(null);
  };

  const remove = async (index: number) => {
    if (!window.confirm(`Remove ${items[index].degree || 'this qualification'}?`)) return;
    await run(() => onSave(items.filter((_, i) => i !== index)), 'Removed.');
  };

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <h3 className="text-lg font-semibold text-foreground">Education</h3>
        {editing && open === null && (
          <button type="button" onClick={() => start(-1)} className={ADD}>
            <PlusIcon className="w-4 h-4 mr-2" />
            Add Education
          </button>
        )}
      </div>
      <Status message={message} error={error} />

      {editing && open !== null && (
        <form onSubmit={submit} aria-label={open === -1 ? 'Add education' : 'Edit education'}
          className="space-y-4 rounded-control border border-border p-6">
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <Field label="Qualification" htmlFor="edu-degree">
              <input id="edu-degree" className={INPUT} value={draft.degree} required placeholder="e.g. BCom"
                onChange={e => setDraft({ ...draft, degree: e.target.value })} />
            </Field>
            <Field label="Field of study" htmlFor="edu-field">
              <input id="edu-field" className={INPUT} value={draft.fieldOfStudy} placeholder="e.g. Accounting"
                onChange={e => setDraft({ ...draft, fieldOfStudy: e.target.value })} />
            </Field>
            <Field label="Institution" htmlFor="edu-institution">
              <input id="edu-institution" className={INPUT} value={draft.institution} required
                onChange={e => setDraft({ ...draft, institution: e.target.value })} />
            </Field>
            <Field label="Year completed" htmlFor="edu-year">
              <input id="edu-year" type="number" min={1950} max={2100} className={INPUT}
                value={draft.graduationYear ?? ''}
                onChange={e => {
                  const year = Number.parseInt(e.target.value, 10);
                  setDraft({ ...draft, graduationYear: Number.isFinite(year) ? year : null });
                }} />
            </Field>
          </div>
          <div className="flex gap-3">
            <button type="submit" className={PRIMARY} disabled={!valid || saving}>
              {saving ? 'Saving…' : 'Save'}
            </button>
            <button type="button" className={SECONDARY} onClick={() => setOpen(null)}>Cancel</button>
          </div>
        </form>
      )}

      {items.length === 0 && open === null && (
        <p className="text-sm text-muted-foreground">
          No education added yet.{!editing && ' Choose Edit Profile to add some.'}
        </p>
      )}

      <div className="space-y-6">
        {items.map((edu, index) => (
          <div key={`${edu.institution}-${edu.degree}-${index}`} className="border border-border rounded-control p-6">
            <div className="flex items-start justify-between">
              <div className="flex items-start space-x-4">
                <div className="w-12 h-12 bg-muted rounded-control flex items-center justify-center">
                  <AcademicCapIcon className="w-6 h-6 text-muted-foreground" />
                </div>
                <div>
                  <h4 className="text-lg font-semibold text-foreground">
                    {edu.degree}{edu.fieldOfStudy ? ` in ${edu.fieldOfStudy}` : ''}
                  </h4>
                  <p className="text-gold-600 font-medium">{edu.institution}</p>
                  {edu.graduationYear ? (
                    <p className="mt-1 text-sm text-muted-foreground">Completed {edu.graduationYear}</p>
                  ) : null}
                </div>
              </div>
              {editing && (
                <div className="flex space-x-2">
                  <button type="button" aria-label={`Edit ${edu.degree}`} onClick={() => start(index)}
                    className={`${ICON} hover:text-gold-600`} disabled={saving}>
                    <PencilIcon className="w-4 h-4" />
                  </button>
                  <button type="button" aria-label={`Remove ${edu.degree}`} onClick={() => remove(index)}
                    className={`${ICON} hover:text-red-600`} disabled={saving}>
                    <TrashIcon className="w-4 h-4" />
                  </button>
                </div>
              )}
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}

// ── Skills ──────────────────────────────────────────────────────────────────

export function SkillsSection({
  items,
  editing,
  onSave,
}: {
  items: string[];
  editing: boolean;
  onSave: (next: string[]) => Promise<void>;
}) {
  const [adding, setAdding] = useState(false);
  const [name, setName] = useState('');
  const { saving, message, error, run } = useSave();

  const trimmed = name.trim();
  const duplicate = items.some(s => s.toLowerCase() === trimmed.toLowerCase());

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!trimmed || duplicate) return;
    if (await run(() => onSave([...items, trimmed]))) setName('');
  };

  const remove = (skill: string) => run(() => onSave(items.filter(s => s !== skill)), 'Removed.');

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <h3 className="text-lg font-semibold text-foreground">Skills & Expertise</h3>
        {editing && !adding && (
          <button type="button" onClick={() => setAdding(true)} className={ADD}>
            <PlusIcon className="w-4 h-4 mr-2" />
            Add Skill
          </button>
        )}
      </div>
      <Status message={message} error={error} />

      {editing && adding && (
        <form onSubmit={submit} aria-label="Add skill" className="flex flex-wrap items-end gap-3 rounded-control border border-border p-4">
          <div className="min-w-[16rem] flex-1">
            <Field label="Skill" htmlFor="skill-name">
              <input id="skill-name" className={INPUT} value={name} autoFocus placeholder="e.g. Financial modelling"
                onChange={e => setName(e.target.value)} />
            </Field>
          </div>
          <button type="submit" className={PRIMARY} disabled={!trimmed || duplicate || saving}>
            {saving ? 'Saving…' : 'Add'}
          </button>
          <button type="button" className={SECONDARY} onClick={() => { setAdding(false); setName(''); }}>Done</button>
          {duplicate && <p className="w-full text-sm text-muted-foreground">That skill is already on your profile.</p>}
        </form>
      )}

      {items.length === 0 ? (
        <p className="text-sm text-muted-foreground">
          No skills added yet.{!editing && ' Choose Edit Profile to add some.'}
        </p>
      ) : (
        <ul className="flex flex-wrap gap-3" aria-label="Skills">
          {items.map(skill => (
            <li key={skill} className="inline-flex items-center gap-2 rounded-full border border-border bg-muted px-3 py-1.5 text-sm text-foreground">
              {skill}
              {editing && (
                <button type="button" aria-label={`Remove ${skill}`} onClick={() => remove(skill)} disabled={saving}
                  className="rounded-full text-muted-foreground hover:text-red-600">
                  <XMarkIcon className="h-4 w-4" />
                </button>
              )}
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

// ── Documents ───────────────────────────────────────────────────────────────

/** The document types a candidate can file on their own profile, as the API names them. */
export const DOCUMENT_TYPES: ReadonlyArray<{ value: string; label: string }> = [
  { value: 'CV', label: 'CV' },
  { value: 'QUALIFICATION', label: 'Qualification' },
  { value: 'ID_DOCUMENT', label: 'ID document' },
  { value: 'SUPPORT', label: 'Supporting document' },
];

export const MAX_DOCUMENT_BYTES = 10 * 1024 * 1024;
const ACCEPT = '.pdf,.doc,.docx,application/pdf,application/msword,application/vnd.openxmlformats-officedocument.wordprocessingml.document';

export function documentTypeLabel(type: string): string {
  return DOCUMENT_TYPES.find(t => t.value === type.toUpperCase())?.label ?? 'Document';
}

function fileSize(bytes: number): string {
  if (!bytes) return '';
  if (bytes < 1024 * 1024) return `${Math.max(1, Math.round(bytes / 1024))} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export function DocumentsSection({
  items,
  editing,
  onUpload,
  onDelete,
  onOpen,
}: {
  items: ProfileDocument[];
  editing: boolean;
  onUpload: (type: string, file: File) => Promise<void>;
  onDelete: (doc: ProfileDocument) => Promise<void>;
  onOpen: (doc: ProfileDocument) => Promise<void>;
}) {
  const [adding, setAdding] = useState(false);
  const [type, setType] = useState('CV');
  const [file, setFile] = useState<File | null>(null);
  const [fileError, setFileError] = useState<string | null>(null);
  const fileInput = useRef<HTMLInputElement>(null);
  const { saving, message, error, run } = useSave();

  const choose = (chosen: File | null) => {
    setFileError(null);
    setFile(null);
    if (!chosen) return;
    if (!/\.(pdf|docx?)$/i.test(chosen.name)) {
      setFileError('Only PDF and Word documents (.pdf, .doc, .docx) can be uploaded.');
    } else if (chosen.size > MAX_DOCUMENT_BYTES) {
      setFileError('That file is larger than 10 MB.');
    } else {
      setFile(chosen);
    }
  };

  const close = () => {
    setAdding(false);
    setFile(null);
    setFileError(null);
    if (fileInput.current) fileInput.current.value = '';
  };

  const submit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!file) return;
    if (await run(() => onUpload(type, file), 'Uploaded.')) close();
  };

  const remove = async (doc: ProfileDocument) => {
    if (!window.confirm(`Delete ${doc.name}?`)) return;
    await run(() => onDelete(doc), 'Deleted.');
  };

  const open = (doc: ProfileDocument) => run(() => onOpen(doc), '');

  return (
    <div className="space-y-6">
      <div className="flex items-center justify-between">
        <h3 className="text-lg font-semibold text-foreground">Documents & Portfolio</h3>
        {editing && !adding && (
          <button type="button" onClick={() => setAdding(true)}
            className="inline-flex items-center px-4 py-2 bg-transparent border-2 border-gold-500 text-gold-500 hover:bg-gold-500 hover:text-violet-950 uppercase tracking-wider rounded-full text-sm font-medium">
            <ArrowUpTrayIcon className="w-4 h-4 mr-2" />
            Upload Document
          </button>
        )}
      </div>
      <Status message={message} error={error} />

      {editing && adding && (
        <form onSubmit={submit} aria-label="Upload document" className="space-y-4 rounded-control border border-border p-6">
          <div className="grid grid-cols-1 gap-4 md:grid-cols-2">
            <Field label="Document type" htmlFor="doc-type">
              <select id="doc-type" className={INPUT} value={type} onChange={e => setType(e.target.value)}>
                {DOCUMENT_TYPES.map(t => <option key={t.value} value={t.value}>{t.label}</option>)}
              </select>
            </Field>
            <Field label="File" htmlFor="doc-file">
              <input id="doc-file" ref={fileInput} type="file" accept={ACCEPT}
                className="block w-full text-sm text-foreground file:mr-3 file:rounded-full file:border-0 file:bg-muted file:px-3 file:py-1.5 file:text-sm file:text-foreground"
                onChange={e => choose(e.target.files?.[0] ?? null)} />
            </Field>
          </div>
          <p className="text-xs text-muted-foreground">PDF or Word, up to 10 MB.</p>
          {fileError && <p role="alert" className="text-sm text-red-600">{fileError}</p>}
          <div className="flex gap-3">
            <button type="submit" className={PRIMARY} disabled={!file || saving}>
              {saving ? 'Uploading…' : 'Upload'}
            </button>
            <button type="button" className={SECONDARY} onClick={close}>Cancel</button>
          </div>
        </form>
      )}

      {items.length === 0 && !adding && (
        <p className="text-sm text-muted-foreground">
          No documents uploaded yet.{!editing && ' Choose Edit Profile to upload one.'}
        </p>
      )}

      <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 gap-4">
        {items.map(doc => (
          <div key={doc.id} className="border border-border rounded-control p-4">
            <div className="flex items-start justify-between gap-3">
              <div className="flex min-w-0 items-start space-x-3">
                <div className="w-10 h-10 shrink-0 bg-gold-100 rounded-control flex items-center justify-center">
                  <DocumentTextIcon className="w-5 h-5 text-gold-600" />
                </div>
                <div className="min-w-0">
                  <p className="text-sm font-medium text-foreground truncate" title={doc.name}>{doc.name}</p>
                  <p className="text-xs text-muted-foreground">{documentTypeLabel(doc.type)}</p>
                  <p className="text-xs text-muted-foreground mt-1">
                    {[fileSize(doc.size), doc.uploadedAt ? new Date(doc.uploadedAt).toLocaleDateString() : '']
                      .filter(Boolean).join(' • ')}
                  </p>
                </div>
              </div>
              <div className="flex shrink-0 space-x-1">
                <button type="button" aria-label={`Open ${doc.name}`} onClick={() => open(doc)}
                  className="p-1 text-muted-foreground hover:text-gold-600 rounded-full">
                  <EyeIcon className="w-4 h-4" />
                </button>
                {editing && (
                  <button type="button" aria-label={`Delete ${doc.name}`} onClick={() => remove(doc)} disabled={saving}
                    className="p-1 text-muted-foreground hover:text-red-600 rounded-full">
                    <TrashIcon className="w-4 h-4" />
                  </button>
                )}
              </div>
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
