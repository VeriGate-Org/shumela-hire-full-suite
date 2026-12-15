'use client';

import React, { useState, useEffect } from 'react';
import {
  JobProfile,
  JobProfileContent,
  KpaSection,
  RequirementRow,
  RequirementCategory,
  CompetencyRating,
  UCF_COMPETENCIES,
  REQUIREMENT_CATEGORY_LABELS,
} from '@/types/jobProfile';
import { jobProfileService } from '@/services/jobProfileService';
import JobProfileVersionHistory from './JobProfileVersionHistory';
import RichTextEditor from '@/components/richtext/RichTextEditor';
import RatingToggle from './RatingToggle';
import { stripHtmlToPlainText } from '@/lib/richText';
import { ClockIcon, DocumentCheckIcon, ChevronDownIcon, XMarkIcon } from '@heroicons/react/24/outline';

interface JobProfileEditorProps {
  jobProfile?: JobProfile;
  onSave: () => void;
  onCancel: () => void;
  className?: string;
}

const EMPTY_CONTENT: JobProfileContent = {
  title: '',
  department: '',
  description: '',
  requirements: '',
  responsibilities: '',
  qualifications: '',
  reportingTo: '',
  division: '',
  managesOthers: false,
  occupationalLevel: '',
  jobFamily: '',
  jobGrade: '',
  levelOfWork: '',
  criticalCoreScarceRole: '',
  jobAnalyst: '',
  subjectMatterExperts: '',
  assessmentBatteryAndNorm: '',
  keyPerformanceAreas: [],
  basicRequirements: [],
  ucfCompetencyProfile: [],
};

const inputClasses =
  'w-full border border-border rounded-control px-3 py-2 bg-background text-foreground text-sm focus:ring-2 focus:ring-cta/40 focus:border-primary';
const labelClasses = 'block text-xs font-medium text-muted-foreground uppercase tracking-[0.05em] mb-1.5';

function ManagesOthersToggle({ checked, onChange }: { checked: boolean; onChange: (v: boolean) => void }) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={checked}
      aria-label="Manages others"
      onClick={() => onChange(!checked)}
      className={`relative inline-flex h-6 w-11 shrink-0 items-center rounded-full transition-colors cursor-pointer ${
        checked ? 'bg-accent-teal' : 'bg-border'
      }`}
    >
      <span
        className={`inline-block h-[18px] w-[18px] rounded-full bg-white shadow-sm transition-transform ${
          checked ? 'translate-x-[22px]' : 'translate-x-[3px]'
        }`}
      />
    </button>
  );
}

/**
 * Flat, repeatable list of KPA rows (category + optional subheading + bullet objectives) rather
 * than true nesting — matches how the source document itself mixes one category with several
 * named sub-headings against two others with none. Add/remove resend the whole array; there is no
 * per-item PATCH endpoint anywhere in this codebase (same convention as onboarding templates).
 */
function KeyPerformanceAreasSection({
  sections,
  onChange,
}: {
  sections: KpaSection[];
  onChange: (sections: KpaSection[]) => void;
}) {
  const [open, setOpen] = useState(false);
  const [category, setCategory] = useState('');
  const [subheading, setSubheading] = useState('');
  const [objectivesText, setObjectivesText] = useState('');

  const addSection = () => {
    if (!category.trim() || !objectivesText.trim()) return;
    const objectives = objectivesText.split('\n').map((line) => line.trim()).filter(Boolean);
    const next: KpaSection = {
      category: category.trim(),
      subheading: subheading.trim() || null,
      objectives,
      sortOrder: sections.length,
    };
    onChange([...sections, next]);
    setCategory('');
    setSubheading('');
    setObjectivesText('');
  };

  const removeSection = (index: number) => {
    onChange(sections.filter((_, i) => i !== index));
  };

  return (
    <div className="border border-border rounded-card mt-8">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        className="w-full flex items-center justify-between px-4 py-3 text-sm font-medium text-foreground"
      >
        <span>Key Performance Areas {sections.length > 0 && `(${sections.length})`}</span>
        <ChevronDownIcon className={`w-4 h-4 transition-transform ${open ? 'rotate-180' : ''}`} />
      </button>
      {open && (
        <div className="px-4 pb-4 space-y-3">
          {sections.map((section, index) => (
            <div key={index} className="border border-border rounded-control p-3">
              <div className="flex items-start justify-between gap-2">
                <div className="min-w-0">
                  <span className="inline-block px-1.5 py-0.5 text-[10px] font-medium uppercase tracking-[0.05em] bg-cta/10 text-cta rounded-[2px]">
                    {section.category}
                  </span>
                  {section.subheading && (
                    <p className="text-xs font-semibold text-foreground mt-1.5">{section.subheading}</p>
                  )}
                </div>
                <button
                  type="button"
                  onClick={() => removeSection(index)}
                  aria-label={`Remove ${section.category}${section.subheading ? ` — ${section.subheading}` : ''}`}
                  className="text-muted-foreground hover:text-destructive transition-colors shrink-0"
                >
                  <XMarkIcon className="w-4 h-4" />
                </button>
              </div>
              <ul className="list-disc list-inside text-xs text-muted-foreground mt-2 space-y-0.5">
                {section.objectives.map((objective, i) => (
                  <li key={i}>{objective}</li>
                ))}
              </ul>
            </div>
          ))}

          <div className="border border-dashed border-border rounded-control p-3 space-y-2">
            <div className="grid grid-cols-1 md:grid-cols-2 gap-2">
              <input
                type="text"
                value={category}
                onChange={(e) => setCategory(e.target.value)}
                className={inputClasses}
                placeholder="Category, e.g. FUNCTIONAL OPERATIONS MANAGEMENT"
              />
              <input
                type="text"
                value={subheading}
                onChange={(e) => setSubheading(e.target.value)}
                className={inputClasses}
                placeholder="Sub-heading (optional), e.g. HC Execution"
              />
            </div>
            <textarea
              value={objectivesText}
              onChange={(e) => setObjectivesText(e.target.value)}
              rows={3}
              className={inputClasses}
              placeholder="Objectives, one per line"
            />
            <button
              type="button"
              onClick={addSection}
              disabled={!category.trim() || !objectivesText.trim()}
              className="px-3 py-1.5 text-xs font-medium border border-border rounded-full text-foreground hover:bg-accent disabled:opacity-50 disabled:cursor-not-allowed transition-colors"
            >
              Add section
            </button>
          </div>
        </div>
      )}
    </div>
  );
}

const REQUIREMENT_CATEGORIES = Object.keys(REQUIREMENT_CATEGORY_LABELS) as RequirementCategory[];

/**
 * One flat list tagged with `category`, rendered as 5 grouped visual sub-tables via a render-time
 * filter — storage stays one array, matching JobProfileRequirementRow's shape on the backend.
 */
function BasicRequirementsSection({
  rows,
  onChange,
}: {
  rows: RequirementRow[];
  onChange: (rows: RequirementRow[]) => void;
}) {
  const [open, setOpen] = useState(false);
  const [category, setCategory] = useState<RequirementCategory>('FORMAL_QUALIFICATION');
  const [text, setText] = useState('');
  const [rating, setRating] = useState<'ESSENTIAL' | 'DESIRABLE'>('ESSENTIAL');

  const addRow = () => {
    if (!text.trim()) return;
    onChange([...rows, { category, text: text.trim(), rating, sortOrder: rows.length }]);
    setText('');
  };

  const removeRow = (index: number) => {
    onChange(rows.filter((_, i) => i !== index));
  };

  return (
    <div className="border border-border rounded-card mt-4">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        className="w-full flex items-center justify-between px-4 py-3 text-sm font-medium text-foreground"
      >
        <span>Basic Requirements for the Role {rows.length > 0 && `(${rows.length})`}</span>
        <ChevronDownIcon className={`w-4 h-4 transition-transform ${open ? 'rotate-180' : ''}`} />
      </button>
      {open && (
        <div className="px-4 pb-4 space-y-4">
          {REQUIREMENT_CATEGORIES.map((cat) => {
            const catRows = rows
              .map((row, index) => ({ row, index }))
              .filter(({ row }) => row.category === cat);
            if (catRows.length === 0) return null;
            return (
              <div key={cat}>
                <h4 className="text-xs font-semibold text-foreground mb-1.5">{REQUIREMENT_CATEGORY_LABELS[cat]}</h4>
                <div className="space-y-1.5">
                  {catRows.map(({ row, index }) => (
                    <div key={index} className="flex items-center justify-between gap-2 border border-border rounded-control p-2">
                      <p className="text-xs text-foreground min-w-0">{row.text}</p>
                      <div className="flex items-center gap-2 shrink-0">
                        <RatingToggle
                          value={row.rating}
                          options={['ESSENTIAL', 'DESIRABLE']}
                          labels={['Essential', 'Desirable']}
                          ariaLabel={`Rating for ${row.text}`}
                          onChange={(v) => onChange(rows.map((r, i) => (i === index ? { ...r, rating: v } : r)))}
                        />
                        <button
                          type="button"
                          onClick={() => removeRow(index)}
                          aria-label={`Remove ${row.text}`}
                          className="text-muted-foreground hover:text-destructive transition-colors"
                        >
                          <XMarkIcon className="w-4 h-4" />
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              </div>
            );
          })}

          <div className="border border-dashed border-border rounded-control p-3 space-y-2">
            <select
              value={category}
              onChange={(e) => setCategory(e.target.value as RequirementCategory)}
              className={inputClasses}
            >
              {REQUIREMENT_CATEGORIES.map((cat) => (
                <option key={cat} value={cat}>{REQUIREMENT_CATEGORY_LABELS[cat]}</option>
              ))}
            </select>
            <input
              type="text"
              value={text}
              onChange={(e) => setText(e.target.value)}
              className={inputClasses}
              placeholder="e.g., Relevant degree in Human Resources or related"
            />
            <div className="flex items-center justify-between">
              <RatingToggle
                value={rating}
                options={['ESSENTIAL', 'DESIRABLE']}
                labels={['Essential', 'Desirable']}
                ariaLabel="Rating for new requirement"
                onChange={setRating}
              />
              <button
                type="button"
                onClick={addRow}
                disabled={!text.trim()}
                className="px-3 py-1.5 text-xs font-medium border border-border rounded-full text-foreground hover:bg-accent disabled:opacity-50 disabled:cursor-not-allowed transition-colors"
              >
                Add requirement
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}

/**
 * The UCF Competency Profile is a fixed 12-item standard behavioural framework, not user-authored
 * — no add/remove UI, every competency always has a rating (defaulting to Essential if the saved
 * list doesn't yet include it).
 */
function UcfCompetencyProfileSection({
  ratings,
  onChange,
}: {
  ratings: CompetencyRating[];
  onChange: (ratings: CompetencyRating[]) => void;
}) {
  const [open, setOpen] = useState(false);

  const ratingFor = (name: string): 'ESSENTIAL' | 'IMPORTANT' =>
    ratings.find((r) => r.competencyName === name)?.rating || 'ESSENTIAL';

  const setRatingFor = (name: string, value: 'ESSENTIAL' | 'IMPORTANT') => {
    const existing = ratings.some((r) => r.competencyName === name);
    onChange(
      existing
        ? ratings.map((r) => (r.competencyName === name ? { ...r, rating: value } : r))
        : [...ratings, { competencyName: name, rating: value }]
    );
  };

  return (
    <div className="border border-border rounded-card mt-4">
      <button
        type="button"
        onClick={() => setOpen((v) => !v)}
        className="w-full flex items-center justify-between px-4 py-3 text-sm font-medium text-foreground"
      >
        <span>UCF Competency Profile (Behavioural)</span>
        <ChevronDownIcon className={`w-4 h-4 transition-transform ${open ? 'rotate-180' : ''}`} />
      </button>
      {open && (
        <div className="px-4 pb-4 space-y-1.5">
          {UCF_COMPETENCIES.map((name) => (
            <div key={name} className="flex items-center justify-between gap-2 border border-border rounded-control p-2">
              <p className="text-xs text-foreground min-w-0">{name}</p>
              <RatingToggle
                value={ratingFor(name)}
                options={['ESSENTIAL', 'IMPORTANT']}
                labels={['Essential', 'Important']}
                ariaLabel={`Rating for ${name}`}
                onChange={(v) => setRatingFor(name, v)}
              />
            </div>
          ))}
        </div>
      )}
    </div>
  );
}

const JobProfileEditor: React.FC<JobProfileEditorProps> = ({
  jobProfile,
  onSave,
  onCancel,
  className = '',
}) => {
  const [content, setContent] = useState<JobProfileContent>(EMPTY_CONTENT);
  const [changeReason, setChangeReason] = useState('');
  const [loading, setLoading] = useState(false);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [showVersionHistory, setShowVersionHistory] = useState(false);

  useEffect(() => {
    if (!jobProfile) {
      setContent(EMPTY_CONTENT);
      setChangeReason('');
      setShowVersionHistory(false);
      return;
    }
    const load = async () => {
      setLoading(true);
      setError(null);
      const detail = await jobProfileService.getProfile(jobProfile.id);
      if (detail) {
        const { currentVersion: v } = detail;
        setContent({
          title: v.title,
          department: v.department,
          description: v.description,
          requirements: v.requirements,
          responsibilities: v.responsibilities,
          qualifications: v.qualifications,
          reportingTo: v.reportingTo || '',
          division: v.division || '',
          managesOthers: v.managesOthers || false,
          occupationalLevel: v.occupationalLevel || '',
          jobFamily: v.jobFamily || '',
          jobGrade: v.jobGrade || '',
          levelOfWork: v.levelOfWork || '',
          criticalCoreScarceRole: v.criticalCoreScarceRole || '',
          jobAnalyst: v.jobAnalyst || '',
          subjectMatterExperts: v.subjectMatterExperts || '',
          assessmentBatteryAndNorm: v.assessmentBatteryAndNorm || '',
          keyPerformanceAreas: v.keyPerformanceAreas || [],
          basicRequirements: v.basicRequirements || [],
          ucfCompetencyProfile: v.ucfCompetencyProfile || [],
        });
      } else {
        setError('Failed to load this job profile');
      }
      setLoading(false);
    };
    load();
  }, [jobProfile]);

  const handleChange = (field: keyof JobProfileContent, value: string) => {
    setContent((prev) => ({ ...prev, [field]: value }));
  };

  const canSave = content.title.trim() && content.department.trim() && stripHtmlToPlainText(content.description).trim();

  const handleSave = async () => {
    if (!canSave) {
      setError('Title, department and description are required');
      return;
    }
    try {
      setSaving(true);
      setError(null);
      if (jobProfile) {
        const updated = await jobProfileService.updateProfile(jobProfile.id, content, changeReason || undefined);
        if (!updated) throw new Error('Failed to update job profile');
      } else {
        await jobProfileService.createProfile(content);
      }
      onSave();
    } catch (err) {
      setError(err instanceof Error ? err.message : 'Failed to save job profile');
    } finally {
      setSaving(false);
    }
  };

  const contentFields: Array<{ key: 'description' | 'requirements' | 'responsibilities' | 'qualifications'; label: string }> = [
    { key: 'description', label: 'Job Purpose' },
    { key: 'requirements', label: 'Requirements' },
    { key: 'responsibilities', label: 'Responsibilities' },
    { key: 'qualifications', label: 'Qualifications' },
  ];

  return (
    <div className={`bg-card rounded-card ${className}`}>
      <div className="px-4 md:px-5 py-4 border-b border-border">
        <div className="flex items-center justify-between">
          <div>
            <h2 className="text-lg font-semibold text-foreground">
              {jobProfile ? 'Edit Job Profile' : 'Create New Job Profile'}
            </h2>
            <p className="text-xs text-muted-foreground mt-0.5">
              {jobProfile ? `Editing: ${jobProfile.title}` : 'Create a reusable role template for new requisitions'}
            </p>
          </div>
          {jobProfile && (
            <button
              onClick={() => setShowVersionHistory((v) => !v)}
              aria-label={showVersionHistory ? 'Hide version history' : 'Show version history'}
              className={`inline-flex items-center px-3 py-1.5 text-xs rounded-full transition-colors ${
                showVersionHistory
                  ? 'border-2 border-cta text-cta'
                  : 'border border-border text-muted-foreground hover:bg-accent'
              }`}
            >
              <ClockIcon className="w-3.5 h-3.5 mr-1" />
              Version history
            </button>
          )}
        </div>
      </div>

      <div className="p-4 md:p-5">
        {error && (
          <div className="mb-5 p-4 bg-destructive/10 border border-destructive/30 rounded-card">
            <div className="text-destructive text-sm">{error}</div>
          </div>
        )}

        {showVersionHistory && jobProfile ? (
          <JobProfileVersionHistory jobProfileId={jobProfile.id} />
        ) : loading ? (
          <div className="text-sm text-muted-foreground">Loading…</div>
        ) : (
          <>
            <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
              <div>
                <label className={labelClasses}>
                  Title<span className="text-error font-bold" aria-hidden="true"> *</span>
                  <span className="sr-only">(required)</span>
                </label>
                <input
                  type="text"
                  value={content.title}
                  onChange={(e) => handleChange('title', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Investment Analyst"
                />
              </div>
              <div>
                <label className={labelClasses}>
                  Department<span className="text-error font-bold" aria-hidden="true"> *</span>
                  <span className="sr-only">(required)</span>
                </label>
                <input
                  type="text"
                  value={content.department}
                  onChange={(e) => handleChange('department', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Corporate Finance"
                />
              </div>
              <div>
                <label className={labelClasses}>Reporting Into</label>
                <input
                  type="text"
                  value={content.reportingTo || ''}
                  onChange={(e) => handleChange('reportingTo', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Senior Human Capital Business Partner"
                />
              </div>
              <div>
                <label className={labelClasses}>Division</label>
                <input
                  type="text"
                  value={content.division || ''}
                  onChange={(e) => handleChange('division', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Human Capital (HC)"
                />
              </div>
              <div>
                <label className={labelClasses}>Occupational Level (EEA)</label>
                <input
                  type="text"
                  value={content.occupationalLevel || ''}
                  onChange={(e) => handleChange('occupationalLevel', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Skilled Technical"
                />
              </div>
              <div>
                <label className={labelClasses}>Job Family</label>
                <input
                  type="text"
                  value={content.jobFamily || ''}
                  onChange={(e) => handleChange('jobFamily', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Human Capital"
                />
              </div>
              <div>
                <label className={labelClasses}>Job Grade</label>
                <input
                  type="text"
                  value={content.jobGrade || ''}
                  onChange={(e) => handleChange('jobGrade', e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., P Band"
                />
              </div>
              <div>
                <label className={labelClasses}>Level of Work</label>
                <input
                  type="text"
                  value={content.levelOfWork || ''}
                  onChange={(e) => handleChange('levelOfWork', e.target.value)}
                  className={inputClasses}
                />
              </div>
              <div>
                <label className={labelClasses}>Critical/Core/Scarce Role</label>
                <input
                  type="text"
                  value={content.criticalCoreScarceRole || ''}
                  onChange={(e) => handleChange('criticalCoreScarceRole', e.target.value)}
                  className={inputClasses}
                />
              </div>
              <div className="flex items-center justify-between">
                <label className={`${labelClasses} mb-0`}>Manages Others</label>
                <ManagesOthersToggle
                  checked={!!content.managesOthers}
                  onChange={(v) => setContent((prev) => ({ ...prev, managesOthers: v }))}
                />
              </div>
            </div>

            <div className="space-y-4 mt-4">
              {contentFields.map(({ key, label }) => (
                <div key={key}>
                  <label className={labelClasses}>
                    {label}
                    {key === 'description' && (
                      <>
                        <span className="text-error font-bold" aria-hidden="true"> *</span>
                        <span className="sr-only">(required)</span>
                      </>
                    )}
                  </label>
                  <RichTextEditor
                    value={content[key]}
                    onChange={(html) => handleChange(key, html)}
                  />
                </div>
              ))}
            </div>

            <KeyPerformanceAreasSection
              sections={content.keyPerformanceAreas || []}
              onChange={(sections) => setContent((prev) => ({ ...prev, keyPerformanceAreas: sections }))}
            />

            <BasicRequirementsSection
              rows={content.basicRequirements || []}
              onChange={(rows) => setContent((prev) => ({ ...prev, basicRequirements: rows }))}
            />

            <UcfCompetencyProfileSection
              ratings={content.ucfCompetencyProfile || []}
              onChange={(ratings) => setContent((prev) => ({ ...prev, ucfCompetencyProfile: ratings }))}
            />

            <div className="space-y-4 mt-8 pt-6 border-t border-border">
              <h3 className="text-xs font-bold text-foreground uppercase tracking-[0.08em]">Role Profile Detail</h3>
              <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
                <div>
                  <label className={labelClasses}>Job Analyst</label>
                  <input
                    type="text"
                    value={content.jobAnalyst || ''}
                    onChange={(e) => handleChange('jobAnalyst', e.target.value)}
                    className={inputClasses}
                  />
                </div>
                <div>
                  <label className={labelClasses}>Subject Matter Experts Involved</label>
                  <input
                    type="text"
                    value={content.subjectMatterExperts || ''}
                    onChange={(e) => handleChange('subjectMatterExperts', e.target.value)}
                    className={inputClasses}
                  />
                </div>
                <div className="md:col-span-2">
                  <label className={labelClasses}>Assessment Battery & Norm</label>
                  <input
                    type="text"
                    value={content.assessmentBatteryAndNorm || ''}
                    onChange={(e) => handleChange('assessmentBatteryAndNorm', e.target.value)}
                    className={inputClasses}
                  />
                </div>
              </div>
            </div>

            {jobProfile && (
              <div className="mt-4">
                <label className={labelClasses}>Reason for this change (optional)</label>
                <input
                  type="text"
                  value={changeReason}
                  onChange={(e) => setChangeReason(e.target.value)}
                  className={inputClasses}
                  placeholder="e.g., Updated requirements for new grading"
                />
              </div>
            )}
          </>
        )}
      </div>

      <div className="px-4 md:px-5 py-4 border-t border-border flex justify-end space-x-3">
        <button
          onClick={onCancel}
          className="px-4 py-2 border border-border text-muted-foreground text-sm rounded-full hover:bg-accent transition-colors"
        >
          Cancel
        </button>
        {!showVersionHistory && (
          <button
            onClick={handleSave}
            disabled={saving || !canSave}
            className="inline-flex items-center px-4 py-2 border-2 border-cta text-sm font-medium rounded-full text-cta-on-surface bg-transparent hover:bg-cta hover:text-cta-foreground disabled:opacity-50 uppercase tracking-wider transition-colors"
          >
            {saving ? (
              <>
                <div className="w-4 h-4 border-2 border-current border-t-transparent rounded-full animate-spin mr-2"></div>
                Saving...
              </>
            ) : (
              <>
                <DocumentCheckIcon className="w-4 h-4 mr-2" />
                {jobProfile ? 'Save New Version' : 'Create Profile'}
              </>
            )}
          </button>
        )}
      </div>
    </div>
  );
};

export default JobProfileEditor;
