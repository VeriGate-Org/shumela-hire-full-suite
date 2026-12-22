'use client';

import React, { useState, useEffect, useCallback, useMemo } from 'react';
import { useAuth } from '@/contexts/AuthContext';
import { apiFetch } from '@/lib/api-fetch';
import { useDepartments } from '@/hooks/useDepartments';
import { useEmploymentTypes, useExperienceLevels, useSalaryCurrencies } from '@/hooks/useLookups';
import AiAssistPanel from '@/components/ai/AiAssistPanel';
import AiJobDescriptionWriter from '@/components/ai/AiJobDescriptionWriter';
import AiSkillKeywordSuggestion from '@/components/ai/AiSkillKeywordSuggestion';
import { JobDescriptionResult, SkillKeywordSuggestionResult } from '@/types/ai';
import { ArrowLeftIcon, BookmarkIcon } from '@heroicons/react/24/outline';
import { useToast } from '@/components/Toast';
import { useWizardDraft } from '@/hooks/useWizardDraft';
import WizardShell, { WizardStep } from '@/components/WizardShell';
import RichTextEditor from '@/components/richtext/RichTextEditor';
import { stripHtmlToPlainText, sanitizeHtmlForRender, wrapLegacyPlainText } from '@/lib/richText';

interface JobPostingFormProps {
  jobPostingId?: string | number;
  initialData?: Partial<JobPostingData>;
  currentUserId?: string | number | null;
  onSuccess?: (jobPosting: { id: string | number; title: string; status: string }) => void;
  onCancel?: () => void;
  /**
   * Defaults to 'page'. It defaulted to 'modal', which was invisible while every caller passed the
   * prop — and would have rendered an overlay on top of the new routes, which pass nothing.
   * RequisitionForm already defaulted to 'page', which is why /requisitions/new worked and these
   * would not have.
   */
  variant?: 'page' | 'modal';
}

interface JobPostingData {
  id?: number;
  /** Set when this posting was created from an approved requisition; never set otherwise. */
  requisitionId?: string;
  title: string;
  department: string;
  location: string;
  employmentType: string;
  experienceLevel: string;
  description: string;
  requirements: string;
  responsibilities: string;
  qualifications: string;
  benefits: string;
  requiredSkills: string[];
  preferredSkills: string[];
  sourcingKeywords: string[];
  salaryMin?: number;
  salaryMax?: number;
  salaryCurrency: string;
  remoteWorkAllowed: boolean;
  travelRequired: boolean;
  applicationDeadline?: string;
  positionsAvailable: number;
  internalNotes: string;
  seoTitle: string;
  seoDescription: string;
  seoKeywords: string;
  featured: boolean;
  urgent: boolean;
}

const WIZARD_STEPS: WizardStep[] = [
  { id: 'basic', label: 'Basics', description: 'Position details' },
  { id: 'details', label: 'Details', description: 'Description and requirements' },
  { id: 'compensation', label: 'Compensation', description: 'Salary range', skippable: true },
  { id: 'seo', label: 'SEO & Notes', description: 'Search and internal notes', skippable: true },
  { id: 'review', label: 'Review', description: 'Review and submit' },
];

const inputClass =
  'w-full px-3 py-2 text-sm border border-gray-200 dark:border-gray-700 rounded-[2px] bg-white dark:bg-charcoal text-gray-900 focus:ring-2 focus:ring-primary/30 focus:border-primary';

const errorInputClass =
  'w-full px-3 py-2 text-sm border border-red-300 dark:border-red-500 rounded-[2px] bg-white dark:bg-charcoal text-gray-900 focus:ring-2 focus:ring-red-300 focus:border-red-400';

const labelClass =
  'block text-xs font-medium text-gray-500 uppercase tracking-[0.05em] mb-1.5';

const DEFAULT_JOB_POSTING_DATA: JobPostingData = {
  title: '',
  department: '',
  location: '',
  employmentType: 'FULL_TIME',
  experienceLevel: 'MID_LEVEL',
  description: '',
  requirements: '',
  responsibilities: '',
  qualifications: '',
  benefits: '',
  requiredSkills: [],
  preferredSkills: [],
  sourcingKeywords: [],
  salaryCurrency: 'ZAR',
  remoteWorkAllowed: false,
  travelRequired: false,
  positionsAvailable: 1,
  internalNotes: '',
  seoTitle: '',
  seoDescription: '',
  seoKeywords: '',
  featured: false,
  urgent: false,
};

const escapeHtml = (text: string) =>
  text.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');

/** The AI writer returns plain string arrays; these fields render as rich-text HTML now, so build
 * a real <ul><li> list instead of a bare '\n'-join that would collapse to one run-on line. */
const toBulletList = (items: string[]) =>
  items.length ? `<ul>${items.map((item) => `<li>${escapeHtml(item)}</li>`).join('')}</ul>` : '';

export default function JobPostingForm({ jobPostingId, initialData, currentUserId, onSuccess, onCancel, variant = 'page' }: JobPostingFormProps) {
  const { user } = useAuth();
  const { toast } = useToast();
  const { departments: DEPARTMENTS } = useDepartments();
  const { employmentTypes: EMPLOYMENT_TYPES } = useEmploymentTypes();
  const { experienceLevels: EXPERIENCE_LEVELS } = useExperienceLevels();
  const { salaryCurrencies } = useSalaryCurrencies();
  const [formData, setFormData] = useState<JobPostingData>(() => ({
    title: '',
    department: '',
    location: '',
    employmentType: 'FULL_TIME',
    experienceLevel: 'MID_LEVEL',
    description: '',
    requirements: '',
    responsibilities: '',
    qualifications: '',
    benefits: '',
    requiredSkills: [],
    preferredSkills: [],
    sourcingKeywords: [],
    salaryCurrency: 'ZAR',
    remoteWorkAllowed: false,
    travelRequired: false,
    positionsAvailable: 1,
    internalNotes: '',
    seoTitle: '',
    seoDescription: '',
    seoKeywords: '',
    featured: false,
    urgent: false,
    ...(initialData ?? {}),
    id: undefined, // ensure no id for cloned postings
  }));

  const [currentStep, setCurrentStep] = useState(0);
  const [loading, setLoading] = useState(false);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [draftId, setDraftId] = useState<string | number | undefined>(undefined);
  const [requiredSkillInput, setRequiredSkillInput] = useState('');
  const [preferredSkillInput, setPreferredSkillInput] = useState('');
  const [sourcingKeywordInput, setSourcingKeywordInput] = useState('');

  const actorId = useMemo(() => {
    if (currentUserId) return String(currentUserId);
    return user?.id || null;
  }, [currentUserId, user?.id]);

  const draft = useWizardDraft(formData, {
    wizardType: 'job-posting',
    entityId: jobPostingId,
    initialData: DEFAULT_JOB_POSTING_DATA,
    currentStep,
    enabled: !jobPostingId,
    onDraftRestored: (data, step) => {
      setFormData(data);
      setCurrentStep(step);
    },
    backendSave: async (data) => {
      if (!actorId) throw new Error('Unable to determine the signed-in user');
      const submitData = {
        ...data,
        status: 'DRAFT',
        applicationDeadline: data.applicationDeadline
          ? new Date(data.applicationDeadline).toISOString() : null,
      };
      const isUpdate = !!draftId;
      const actorParam = isUpdate ? `updatedBy=${actorId}` : `createdBy=${actorId}`;
      const url = isUpdate
        ? `/api/job-postings/${draftId}?${actorParam}`
        : `/api/job-postings?${actorParam}`;
      const method = isUpdate ? 'PUT' : 'POST';
      const response = await apiFetch(url, {
        method,
        body: JSON.stringify(submitData),
      });
      if (response.ok) {
        const result = await response.json();
        if (!isUpdate && result.id) setDraftId(result.id);
        toast('Draft saved successfully', 'success');
      } else {
        const errorData = await response.json().catch(() => null);
        toast(`Error: ${errorData?.message || 'Failed to save draft'}`, 'error');
        throw new Error(errorData?.message || 'Failed to save draft');
      }
    },
  });

  useEffect(() => {
    if (draft.draftRestored) {
      toast('Draft restored', 'info', {
        label: 'Discard',
        onClick: () => {
          setFormData({ ...DEFAULT_JOB_POSTING_DATA });
          setCurrentStep(0);
          draft.discardDraft();
        },
      });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [draft.draftRestored]);

  const loadJobPosting = useCallback(async () => {
    if (!jobPostingId) return;
    try {
      setLoading(true);
      const response = await apiFetch(`/api/job-postings/${jobPostingId}`);
      if (response.ok) {
        const data = await response.json();
        // Backend can return null for optional fields (e.g. SEO metadata on
        // postings created before those fields existed). Fall back to the
        // form defaults so controlled inputs and .length reads never see
        // null instead of an empty string.
        const sanitized = { ...data };
        (Object.keys(DEFAULT_JOB_POSTING_DATA) as (keyof JobPostingData)[]).forEach((key) => {
          if (sanitized[key] === null) {
            sanitized[key] = DEFAULT_JOB_POSTING_DATA[key];
          }
        });
        setFormData({
          ...sanitized,
          applicationDeadline: data.applicationDeadline
            ? new Date(data.applicationDeadline).toISOString().slice(0, 16) : '',
          salaryMin: data.salaryMin || undefined,
          salaryMax: data.salaryMax || undefined,
        });
      }
    } catch (error) {
      console.error('Error loading job posting:', error);
    } finally {
      setLoading(false);
    }
  }, [jobPostingId]);

  useEffect(() => {
    if (jobPostingId) loadJobPosting();
  }, [jobPostingId, loadJobPosting]);

  const handleInputChange = <K extends keyof JobPostingData>(field: K, value: JobPostingData[K]) => {
    setFormData(prev => ({ ...prev, [field]: value }));
    if (errors[field]) {
      setErrors(prev => ({ ...prev, [field]: '' }));
    }
  };

  const handleAiDescriptionApply = useCallback((result: JobDescriptionResult) => {
    setFormData(prev => ({
      ...prev,
      description: wrapLegacyPlainText(result.intro),
      responsibilities: toBulletList(result.responsibilities),
      requirements: toBulletList(result.requirements),
      benefits: toBulletList(result.benefits),
    }));
    setErrors(prev => {
      const next = { ...prev };
      delete next.description;
      return next;
    });
  }, []);

  const handleSkillKeywordSuggestionApply = useCallback((result: SkillKeywordSuggestionResult) => {
    setFormData(prev => ({
      ...prev,
      requiredSkills: Array.from(new Set([...prev.requiredSkills, ...result.suggestedRequiredSkills])),
      preferredSkills: Array.from(new Set([...prev.preferredSkills, ...result.suggestedPreferredSkills])),
      sourcingKeywords: Array.from(new Set([...prev.sourcingKeywords, ...result.sourcingKeywords])),
    }));
  }, []);

  const addTag = (field: 'requiredSkills' | 'preferredSkills' | 'sourcingKeywords', value: string, setter: (v: string) => void) => {
    const trimmed = value.trim();
    if (!trimmed || formData[field].includes(trimmed)) return;
    setFormData(prev => ({ ...prev, [field]: [...prev[field], trimmed] }));
    setter('');
  };

  const removeTag = (field: 'requiredSkills' | 'preferredSkills' | 'sourcingKeywords', index: number) => {
    setFormData(prev => ({ ...prev, [field]: prev[field].filter((_, i) => i !== index) }));
  };

  const canProceedFromStep = (step: number): boolean => {
    switch (step) {
      case 0: // Basic
        return !!(formData.title.trim() && formData.department.trim());
      case 1: // Details
        return !!(formData.description.trim() && stripHtmlToPlainText(formData.description).length >= 100);
      case 2: // Compensation
        return !(formData.salaryMin && formData.salaryMax && formData.salaryMin > formData.salaryMax);
      case 3: // SEO
        return !(formData.seoTitle && formData.seoTitle.length > 60) &&
          !(formData.seoDescription && formData.seoDescription.length > 160);
      case 4: // Review
        return true;
      default:
        return false;
    }
  };

  const handleNext = () => {
    if (currentStep < WIZARD_STEPS.length - 1) {
      setCurrentStep(currentStep + 1);
    }
  };

  const handleBack = () => {
    if (currentStep > 0) {
      setCurrentStep(currentStep - 1);
    }
  };

  const handleSkip = () => {
    if (currentStep < WIZARD_STEPS.length - 1) {
      setCurrentStep(currentStep + 1);
    }
  };

  const handleSubmit = async () => {
    if (!actorId) {
      setErrors({ general: 'Unable to determine the signed-in user for audit tracking. Please sign in again.' });
      return;
    }

    setLoading(true);

    const submitData = {
      ...formData,
      applicationDeadline: formData.applicationDeadline
        ? new Date(formData.applicationDeadline).toISOString() : null,
    };

    const actorParam = jobPostingId ? `updatedBy=${actorId}` : `createdBy=${actorId}`;
    const url = jobPostingId
      ? `/api/job-postings/${jobPostingId}?${actorParam}`
      : `/api/job-postings?${actorParam}`;
    const method = jobPostingId ? 'PUT' : 'POST';

    try {
      const response = await apiFetch(url, {
        method,
        body: JSON.stringify(submitData),
      });

      if (response.ok) {
        const result = await response.json();
        draft.clearDraft();
        if (onSuccess) onSuccess(result);
      } else {
        const errorData = await response.json();
        setErrors({ general: errorData.message || 'Failed to save job posting' });
      }
    } catch (error) {
      console.error('Error saving job posting:', error);
      setErrors({ general: 'An error occurred while saving' });
    } finally {
      setLoading(false);
    }
  };

  const employmentLabel = EMPLOYMENT_TYPES.find(t => t.value === formData.employmentType)?.label || formData.employmentType;
  const experienceLabel = EXPERIENCE_LEVELS.find(l => l.value === formData.experienceLevel)?.label || formData.experienceLevel;

  // The label text inside these was a fixed gray-700 with no dark variant, over a hover that
  // darkens to gray-800 in dark mode — so hovering a checkbox dropped the text to near-invisible
  // and it reappeared when the pointer left. Theme tokens on both the ink and the hover fill.
  const checkboxClass =
    'flex items-center p-3 border border-border rounded-[2px] cursor-pointer hover:bg-accent transition-colors';

  const renderBasicStep = () => (
    <div className="space-y-5">
      <div className="grid grid-cols-1 md:grid-cols-2 gap-5">
        <div>
          <label htmlFor="job-title" className={labelClass}>Job Title *</label>
          <input
            type="text"
            id="job-title"
            value={formData.title}
            onChange={(e) => handleInputChange('title', e.target.value)}
            aria-required="true"
            aria-invalid={!!errors.title}
            className={errors.title ? errorInputClass : inputClass}
            placeholder="e.g. Senior Software Engineer"
          />
          {errors.title && <p role="alert" className="mt-1 text-xs text-red-600">{errors.title}</p>}
        </div>

        <div>
          <label htmlFor="job-department" className={labelClass}>Department *</label>
          <select
            id="job-department"
            value={formData.department}
            onChange={(e) => handleInputChange('department', e.target.value)}
            aria-required="true"
            aria-invalid={!!errors.department}
            className={errors.department ? errorInputClass : inputClass}
          >
            <option value="">Select Department</option>
            {(formData.department && !DEPARTMENTS.includes(formData.department)
              ? [formData.department, ...DEPARTMENTS]
              : DEPARTMENTS
            ).map(dept => (
              <option key={dept} value={dept}>{dept}</option>
            ))}
          </select>
          {errors.department && <p role="alert" className="mt-1 text-xs text-red-600">{errors.department}</p>}
        </div>

        <div>
          <label className={labelClass}>Location</label>
          <input
            type="text"
            value={formData.location}
            onChange={(e) => handleInputChange('location', e.target.value)}
            className={inputClass}
            placeholder="e.g. Cape Town, South Africa"
          />
        </div>

        <div>
          <label htmlFor="positions-available" className={labelClass}>Positions Available *</label>
          <input
            type="number"
            id="positions-available"
            min="1"
            value={formData.positionsAvailable}
            onChange={(e) => {
              const parsed = Number.parseInt(e.target.value, 10);
              handleInputChange('positionsAvailable', Number.isNaN(parsed) ? 0 : parsed);
            }}
            aria-required="true"
            aria-invalid={!!errors.positionsAvailable}
            className={errors.positionsAvailable ? errorInputClass : inputClass}
          />
          {errors.positionsAvailable && <p role="alert" className="mt-1 text-xs text-red-600">{errors.positionsAvailable}</p>}
        </div>

        <div>
          <label htmlFor="employment-type" className={labelClass}>Employment Type *</label>
          <select
            id="employment-type"
            value={formData.employmentType}
            onChange={(e) => handleInputChange('employmentType', e.target.value)}
            aria-required="true"
            className={inputClass}
          >
            {EMPLOYMENT_TYPES.map(type => (
              <option key={type.value} value={type.value}>{type.label}</option>
            ))}
          </select>
        </div>

        <div>
          <label htmlFor="experience-level" className={labelClass}>Experience Level *</label>
          <select
            id="experience-level"
            value={formData.experienceLevel}
            onChange={(e) => handleInputChange('experienceLevel', e.target.value)}
            aria-required="true"
            className={inputClass}
          >
            {EXPERIENCE_LEVELS.map(level => (
              <option key={level.value} value={level.value}>{level.label}</option>
            ))}
          </select>
        </div>
      </div>

      <div>
        <label className={labelClass}>Application Deadline</label>
        <input
          type="datetime-local"
          value={formData.applicationDeadline}
          onChange={(e) => handleInputChange('applicationDeadline', e.target.value)}
          className={inputClass}
        />
        <p className="text-[10px] text-gray-400 mt-1 uppercase tracking-[0.05em]">Leave empty for no deadline</p>
      </div>

      <div className="grid grid-cols-1 gap-2 md:grid-cols-2">
        <label className={checkboxClass}>
          <input
            type="checkbox"
            checked={formData.remoteWorkAllowed}
            onChange={(e) => handleInputChange('remoteWorkAllowed', e.target.checked)}
            className="mr-2 h-4 w-4 text-primary border-gray-300 dark:border-gray-600 rounded-[2px] focus:ring-primary/30"
          />
          <span className="text-sm text-foreground">Remote work allowed</span>
        </label>

        <label className={checkboxClass}>
          <input
            type="checkbox"
            checked={formData.travelRequired}
            onChange={(e) => handleInputChange('travelRequired', e.target.checked)}
            className="mr-2 h-4 w-4 text-primary border-gray-300 dark:border-gray-600 rounded-[2px] focus:ring-primary/30"
          />
          <span className="text-sm text-foreground">Travel required</span>
        </label>

        <label className={checkboxClass}>
          <input
            type="checkbox"
            checked={formData.featured}
            onChange={(e) => handleInputChange('featured', e.target.checked)}
            className="mr-2 h-4 w-4 text-primary border-gray-300 dark:border-gray-600 rounded-[2px] focus:ring-primary/30"
          />
          <span className="text-sm text-foreground">Featured position</span>
        </label>

        <label className={checkboxClass}>
          <input
            type="checkbox"
            checked={formData.urgent}
            onChange={(e) => handleInputChange('urgent', e.target.checked)}
            className="mr-2 h-4 w-4 text-primary border-gray-300 dark:border-gray-600 rounded-[2px] focus:ring-primary/30"
          />
          <span className="text-sm text-foreground">Urgent hiring</span>
        </label>
      </div>
    </div>
  );

  const renderDetailsStep = () => (
    <div className="space-y-5">
      <AiAssistPanel title="Generate with AI" feature="AI_JOB_DESCRIPTION" description="Auto-generate description, responsibilities, requirements, and benefits from the job title and department">
        <AiJobDescriptionWriter
          initialTitle={formData.title}
          initialDepartment={formData.department}
          onApply={handleAiDescriptionApply}
        />
      </AiAssistPanel>

      <div>
        <label htmlFor="job-description" className={labelClass}>Job Description *</label>
        <RichTextEditor
          id="job-description"
          value={formData.description}
          onChange={(html) => handleInputChange('description', html)}
          aria-required
          aria-invalid={!!errors.description}
          hasError={!!errors.description}
          placeholder="Provide a detailed description of the role..."
        />
        <div className="flex justify-between mt-1">
          {errors.description && <p role="alert" className="text-xs text-red-600">{errors.description}</p>}
          <p className="text-[10px] text-gray-400 ml-auto uppercase tracking-[0.05em]">
            {stripHtmlToPlainText(formData.description).length} characters (minimum 100)
          </p>
        </div>
      </div>

      <div>
        <label className={labelClass}>Key Responsibilities</label>
        <RichTextEditor
          value={formData.responsibilities}
          onChange={(html) => handleInputChange('responsibilities', html)}
          placeholder="List the main responsibilities and duties..."
        />
      </div>

      <div>
        <label className={labelClass}>Requirements</label>
        <RichTextEditor
          value={formData.requirements}
          onChange={(html) => handleInputChange('requirements', html)}
          placeholder="List the essential requirements, skills, and experience..."
        />
      </div>

      <div>
        <label className={labelClass}>Qualifications</label>
        <RichTextEditor
          value={formData.qualifications}
          onChange={(html) => handleInputChange('qualifications', html)}
          placeholder="Educational qualifications, certifications..."
        />
      </div>

      <div>
        <label className={labelClass}>Benefits & Perks</label>
        <RichTextEditor
          value={formData.benefits}
          onChange={(html) => handleInputChange('benefits', html)}
          placeholder="List the benefits, perks, and what makes this opportunity attractive..."
        />
      </div>

      <AiAssistPanel title="Suggest Skills & Keywords" feature="AI_SKILL_KEYWORD_SUGGESTION" description="Suggest required/preferred skills and sourcing keywords from the job title and description">
        <AiSkillKeywordSuggestion
          title={formData.title}
          description={stripHtmlToPlainText(formData.description)}
          onApply={handleSkillKeywordSuggestionApply}
        />
      </AiAssistPanel>

      <div>
        <label className={labelClass}>Required Skills</label>
        <div className="flex gap-2">
          <input type="text" value={requiredSkillInput} onChange={(e) => setRequiredSkillInput(e.target.value)}
            onKeyDown={(e) => { if (e.key === 'Enter') { e.preventDefault(); addTag('requiredSkills', requiredSkillInput, setRequiredSkillInput); } }}
            className={inputClass} placeholder="Add a required skill and press Enter" />
          <button type="button" onClick={() => addTag('requiredSkills', requiredSkillInput, setRequiredSkillInput)}
            className="px-3 py-2 text-sm bg-gray-100 text-gray-700 rounded-[2px] hover:bg-gray-200">Add</button>
        </div>
        {formData.requiredSkills.length > 0 && (
          <div className="flex flex-wrap gap-2 mt-2">
            {formData.requiredSkills.map((skill, i) => (
              <span key={i} className="inline-flex items-center gap-1 px-2 py-1 bg-gold-50 text-violet-700 text-xs rounded-control">
                {skill}
                <button type="button" onClick={() => removeTag('requiredSkills', i)} className="text-violet-400 hover:text-gold-600">&times;</button>
              </span>
            ))}
          </div>
        )}
      </div>

      <div>
        <label className={labelClass}>Preferred Skills</label>
        <div className="flex gap-2">
          <input type="text" value={preferredSkillInput} onChange={(e) => setPreferredSkillInput(e.target.value)}
            onKeyDown={(e) => { if (e.key === 'Enter') { e.preventDefault(); addTag('preferredSkills', preferredSkillInput, setPreferredSkillInput); } }}
            className={inputClass} placeholder="Add a preferred skill and press Enter" />
          <button type="button" onClick={() => addTag('preferredSkills', preferredSkillInput, setPreferredSkillInput)}
            className="px-3 py-2 text-sm bg-gray-100 text-gray-700 rounded-[2px] hover:bg-gray-200">Add</button>
        </div>
        {formData.preferredSkills.length > 0 && (
          <div className="flex flex-wrap gap-2 mt-2">
            {formData.preferredSkills.map((skill, i) => (
              <span key={i} className="inline-flex items-center gap-1 px-2 py-1 bg-gold-50 text-violet-700 text-xs rounded-control">
                {skill}
                <button type="button" onClick={() => removeTag('preferredSkills', i)} className="text-violet-400 hover:text-gold-600">&times;</button>
              </span>
            ))}
          </div>
        )}
      </div>

      <div>
        <label className={labelClass}>Sourcing Keywords</label>
        <p className="text-[10px] text-gray-400 mb-1 uppercase tracking-[0.05em]">Used by recruiters when searching external talent sources; not shown to applicants</p>
        <div className="flex gap-2">
          <input type="text" value={sourcingKeywordInput} onChange={(e) => setSourcingKeywordInput(e.target.value)}
            onKeyDown={(e) => { if (e.key === 'Enter') { e.preventDefault(); addTag('sourcingKeywords', sourcingKeywordInput, setSourcingKeywordInput); } }}
            className={inputClass} placeholder="Add a sourcing keyword and press Enter" />
          <button type="button" onClick={() => addTag('sourcingKeywords', sourcingKeywordInput, setSourcingKeywordInput)}
            className="px-3 py-2 text-sm bg-gray-100 text-gray-700 rounded-[2px] hover:bg-gray-200">Add</button>
        </div>
        {formData.sourcingKeywords.length > 0 && (
          <div className="flex flex-wrap gap-2 mt-2">
            {formData.sourcingKeywords.map((kw, i) => (
              <span key={i} className="inline-flex items-center gap-1 px-2 py-1 bg-gray-100 text-gray-700 text-xs rounded-control">
                {kw}
                <button type="button" onClick={() => removeTag('sourcingKeywords', i)} className="text-gray-400 hover:text-gray-600">&times;</button>
              </span>
            ))}
          </div>
        )}
      </div>
    </div>
  );

  const renderCompensationStep = () => (
    <div className="space-y-5">
      <div className="grid grid-cols-1 md:grid-cols-3 gap-4">
        <div>
          <label htmlFor="salary-min" className={labelClass}>Minimum Salary</label>
          <input
            type="number"
            id="salary-min"
            min="0"
            step="1000"
            value={formData.salaryMin || ''}
            onChange={(e) => handleInputChange('salaryMin', e.target.value ? parseFloat(e.target.value) : undefined)}
            className={inputClass}
            placeholder="e.g. 50000"
          />
        </div>

        <div>
          <label htmlFor="salary-max" className={labelClass}>Maximum Salary</label>
          <input
            type="number"
            id="salary-max"
            min="0"
            step="1000"
            value={formData.salaryMax || ''}
            onChange={(e) => handleInputChange('salaryMax', e.target.value ? parseFloat(e.target.value) : undefined)}
            aria-invalid={!!errors.salaryMax}
            className={errors.salaryMax ? errorInputClass : inputClass}
            placeholder="e.g. 80000"
          />
          {errors.salaryMax && <p role="alert" className="mt-1 text-xs text-red-600">{errors.salaryMax}</p>}
        </div>

        <div>
          <label htmlFor="salary-currency" className={labelClass}>Currency</label>
          <select
            id="salary-currency"
            value={formData.salaryCurrency}
            onChange={(e) => handleInputChange('salaryCurrency', e.target.value)}
            className={inputClass}
          >
            {salaryCurrencies.map(c => (
              <option key={c.value} value={c.value}>{c.label}</option>
            ))}
          </select>
        </div>
      </div>

      <div className="bg-muted dark:bg-gray-800/50 border border-gray-200 dark:border-gray-700 rounded-[2px] p-4">
        <div className="text-[10px] font-medium text-gray-400 uppercase tracking-[0.05em] mb-1">Salary Range Preview</div>
        <p className="text-sm text-foreground">
          {formData.salaryMin || formData.salaryMax ? (
            <>
              {formData.salaryMin && formData.salaryMax
                ? `${formData.salaryCurrency} ${formData.salaryMin.toLocaleString()} – ${formData.salaryMax.toLocaleString()}`
                : formData.salaryMin
                  ? `${formData.salaryCurrency} ${formData.salaryMin.toLocaleString()}+`
                  : `Up to ${formData.salaryCurrency} ${formData.salaryMax?.toLocaleString()}`
              } per annum
            </>
          ) : (
            'Salary negotiable'
          )}
        </p>
      </div>
    </div>
  );

  const renderSeoStep = () => (
    <div className="space-y-5">
      <div>
        <label htmlFor="seo-title" className={labelClass}>SEO Title</label>
        <input
          type="text"
          id="seo-title"
          maxLength={60}
          value={formData.seoTitle}
          onChange={(e) => handleInputChange('seoTitle', e.target.value)}
          aria-invalid={!!errors.seoTitle}
          className={errors.seoTitle ? errorInputClass : inputClass}
          placeholder="Custom title for search engines (optional)"
        />
        <div className="flex justify-between mt-1">
          {errors.seoTitle && <p role="alert" className="text-xs text-red-600">{errors.seoTitle}</p>}
          <p className="text-[10px] text-gray-400 ml-auto uppercase tracking-[0.05em]">
            {formData.seoTitle.length}/60
          </p>
        </div>
      </div>

      <div>
        <label htmlFor="seo-description" className={labelClass}>SEO Description</label>
        <textarea
          id="seo-description"
          maxLength={160}
          value={formData.seoDescription}
          onChange={(e) => handleInputChange('seoDescription', e.target.value)}
          rows={3}
          aria-invalid={!!errors.seoDescription}
          className={errors.seoDescription ? errorInputClass : inputClass}
          placeholder="Brief description for search engines (optional)"
        />
        <div className="flex justify-between mt-1">
          {errors.seoDescription && <p role="alert" className="text-xs text-red-600">{errors.seoDescription}</p>}
          <p className="text-[10px] text-gray-400 ml-auto uppercase tracking-[0.05em]">
            {formData.seoDescription.length}/160
          </p>
        </div>
      </div>

      <div>
        <label className={labelClass}>SEO Keywords</label>
        <input
          type="text"
          value={formData.seoKeywords}
          onChange={(e) => handleInputChange('seoKeywords', e.target.value)}
          className={inputClass}
          placeholder="Comma-separated keywords for search optimization"
        />
      </div>

      <div>
        <label className={labelClass}>Internal Notes</label>
        <textarea
          value={formData.internalNotes}
          onChange={(e) => handleInputChange('internalNotes', e.target.value)}
          rows={3}
          className={inputClass}
          placeholder="Internal notes for hiring team (not visible to applicants)"
        />
      </div>
    </div>
  );

  const renderReviewStep = () => {
    const flags = [
      formData.remoteWorkAllowed && 'Remote',
      formData.travelRequired && 'Travel Required',
      formData.featured && 'Featured',
      formData.urgent && 'Urgent',
    ].filter(Boolean);

    return (
      <div className="space-y-6">
        {errors.general && (
          <div className="bg-red-50 dark:bg-red-500/10 border border-red-200 dark:border-red-500/20 rounded-[2px] p-3 text-sm text-red-700 dark:text-red-400">
            {errors.general}
          </div>
        )}

        <div className="grid grid-cols-2 md:grid-cols-3 gap-3">
          <ReviewCard label="Job Title" value={formData.title} />
          <ReviewCard label="Department" value={formData.department} />
          <ReviewCard label="Location" value={formData.location || 'Not specified'} />
          <ReviewCard label="Employment Type" value={employmentLabel} />
          <ReviewCard label="Experience Level" value={experienceLabel} />
          <ReviewCard label="Positions" value={String(formData.positionsAvailable)} />
          <ReviewCard
            label="Salary"
            value={
              formData.salaryMin || formData.salaryMax
                ? `${formData.salaryCurrency} ${formData.salaryMin?.toLocaleString() || '—'} – ${formData.salaryMax?.toLocaleString() || '—'}`
                : 'Negotiable'
            }
          />
          <ReviewCard label="Deadline" value={formData.applicationDeadline ? new Date(formData.applicationDeadline).toLocaleDateString() : 'No deadline'} />
          {formData.requisitionId && (
            <ReviewCard label="Linked Requisition" value={formData.requisitionId} />
          )}
        </div>

        {flags.length > 0 && (
          <div className="flex flex-wrap gap-2">
            {flags.map(flag => (
              <span key={flag as string} className="inline-block px-2 py-1 text-[10px] font-medium uppercase tracking-[0.05em] bg-cta/10 text-cta border border-cta/20 rounded-[2px]">
                {flag}
              </span>
            ))}
          </div>
        )}

        {formData.description && (
          <div className="bg-muted dark:bg-gray-800/50 border border-gray-200 dark:border-gray-700 rounded-[2px] p-4">
            <div className="text-[10px] font-medium text-gray-400 uppercase tracking-[0.05em] mb-2">
              Description Preview
            </div>
            <div
              className="text-sm text-foreground prose prose-sm max-w-none line-clamp-6"
              dangerouslySetInnerHTML={{ __html: sanitizeHtmlForRender(formData.description) }}
            />
          </div>
        )}
      </div>
    );
  };

  const renderStepContent = () => {
    switch (currentStep) {
      case 0: return renderBasicStep();
      case 1: return renderDetailsStep();
      case 2: return renderCompensationStep();
      case 3: return renderSeoStep();
      case 4: return renderReviewStep();
      default: return null;
    }
  };

  const reviewFooter = currentStep === WIZARD_STEPS.length - 1 ? (
    <div className="flex items-center justify-between px-6 py-4 border-t border-gray-200 dark:border-gray-700">
      <button
        onClick={handleBack}
        className="inline-flex items-center gap-1.5 px-4 py-2 text-sm font-medium text-gray-600 border border-gray-200 dark:border-gray-700 rounded-full hover:bg-gray-50 dark:hover:bg-gray-800 transition-colors"
      >
        <ArrowLeftIcon className="w-3.5 h-3.5" />
        Back
      </button>
      <div className="flex items-center gap-2">
        {onCancel && (
          <button
            onClick={onCancel}
            className="px-4 py-2 text-sm text-gray-400 hover:text-gray-600 dark:hover:text-gray-300 transition-colors"
          >
            Cancel
          </button>
        )}
        {!jobPostingId && (
          <button
            onClick={() => { void draft.saveDraftToBackend(); }}
            disabled={loading || draft.isSavingToBackend}
            className="inline-flex items-center gap-1.5 px-4 py-2 text-sm font-medium text-gray-600 border border-gray-200 dark:border-gray-700 rounded-full hover:bg-gray-50 dark:hover:bg-gray-800 transition-colors disabled:opacity-40 disabled:cursor-not-allowed"
          >
            <BookmarkIcon className="w-3.5 h-3.5" />
            {draft.isSavingToBackend ? 'Saving...' : 'Save Draft'}
          </button>
        )}
        <button
          onClick={handleSubmit}
          disabled={loading}
          className="inline-flex items-center gap-1.5 px-5 py-2 text-sm font-semibold bg-cta text-cta-foreground rounded-full hover:bg-cta/90 transition-colors disabled:opacity-40 disabled:cursor-not-allowed"
        >
          {loading ? (
            <>
              <div className="animate-spin rounded-full h-3.5 w-3.5 border-b-2 border-cta-foreground" />
              Saving...
            </>
          ) : (
            jobPostingId ? 'Update Job Posting' : 'Create Job Posting'
          )}
        </button>
      </div>
    </div>
  ) : undefined;

  if (loading && jobPostingId) {
    return (
      <div className="flex items-center justify-center p-8">
        <div className="text-center">
          <div className="animate-spin rounded-full h-8 w-8 border-b-2 border-cta mx-auto mb-4" />
          <p className="text-sm text-gray-500">Loading job posting...</p>
        </div>
      </div>
    );
  }

  return (
    <WizardShell
      steps={WIZARD_STEPS}
      currentStep={currentStep}
      onNext={handleNext}
      onBack={handleBack}
      onSkip={handleSkip}
      canProceed={canProceedFromStep(currentStep)}
      title={jobPostingId ? 'Edit Job Posting' : 'Create Job Posting'}
      subtitle={jobPostingId ? 'Update job posting details and requirements' : 'Create a new job posting with detailed requirements'}
      footer={reviewFooter}
      variant={variant}
      maxWidth="4xl"
      onClose={onCancel}
      statusIndicator={draft.statusText || undefined}
    >
      {renderStepContent()}
    </WizardShell>
  );
}

function ReviewCard({ label, value }: { label: string; value: string }) {
  return (
    <div className="bg-muted dark:bg-gray-800/50 border border-gray-200 dark:border-gray-700 rounded-[2px] p-3">
      <div className="text-[10px] font-medium text-gray-400 uppercase tracking-[0.05em] mb-1">
        {label}
      </div>
      <div className="text-sm font-medium text-gray-900 truncate">
        {value}
      </div>
    </div>
  );
}
