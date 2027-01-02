'use client';

import React, { useEffect, useState } from 'react';
import { apiFetch } from '@/lib/api-fetch';
import { useToast } from '@/components/Toast';
import { useWizardDraft } from '@/hooks/useWizardDraft';
import { useDepartments } from '@/hooks/useDepartments';
import { useEmploymentTypes } from '@/hooks/useLookups';
import { useHiringManagers } from '@/hooks/useHiringManagers';
import { useRecruiters } from '@/hooks/useRecruiters';
import { useTeamCandidates } from '@/hooks/useTeamCandidates';
import TeamPicker from '@/components/requisitions/TeamPicker';
import ConfirmDialog from '@/components/ConfirmDialog';
import { useHrManagers } from '@/hooks/useHrManagers';
import { useExecutives } from '@/hooks/useExecutives';
import { departmentService } from '@/services/departmentService';
import ReferenceSelect from '@/components/ReferenceSelect';
import { requisitionService } from '@/services/requisitionService';
import { jobProfileService } from '@/services/jobProfileService';
import { JobProfile } from '@/types/jobProfile';
import { RequisitionCompetency } from '@/types/workflow';
import { flattenJobProfileToHtml } from './flattenJobProfile';
import { CardSkeleton } from '@/components/LoadingComponents';
import ErrorState from '@/components/ErrorState';
import {
  ArrowLeftIcon,
  DocumentTextIcon,
  BookmarkIcon,
  BookOpenIcon,
  ChevronDownIcon,
} from '@heroicons/react/24/outline';
import SearchableDropdown from '@/components/SearchableDropdown';
import WizardShell, { WizardStep } from '@/components/WizardShell';
import RichTextEditor from '@/components/richtext/RichTextEditor';
import { sanitizeHtmlForRender, stripHtmlToPlainText, wrapLegacyPlainText } from '@/lib/richText';
import { useCheckTypeCatalogue } from '@/components/requisitions/VerificationRequirementsPanel';
import CompetencyEditor from '@/components/requisitions/CompetencyEditor';

interface RequisitionFormData {
  jobTitle: string;
  department: string;
  location: string;
  employmentType: string;
  /** Tenure. A different question from employmentType, which is hours. Register #144. */
  contractType: string;
  salaryMin: string;
  salaryMax: string;
  description: string;
  hiringManagerId?: string;
  /** HR Manager who approves at the HR stage; defaults to the department's designated HR Manager. */
  hrApproverId?: string;
  /** Executive who approves the preferred candidate's sign-off chain at its APPROVED_BY stage —
   *  register #125. No department default; set manually or reassigned via the chain itself. */
  executiveApproverId?: string;
  /** Named recruiter(s) responsible for this requisition — register #48. Additive metadata only. */
  assignedRecruiterIds?: string[];
  /** Everyone else working on this requisition. HR Administrators here are notified of work. */
  teamMemberIds?: string[];
  justification?: string;
  jobProfileId?: string;
  jobProfileVersionNumber?: number;
  jobGrade?: string;
  occupationalLevel?: string;
  contractDuration?: string;
  /** Leadership/technical/behavioural competencies — register #45. */
  competencies?: RequisitionCompetency[];
  /** JSON array of check-type codes — the API stores it as a string. */
  requiredCheckTypes: string;
  enforceCheckCompletion: boolean;
  /** Working days allowed from approval to all positions filled — register #40. Defaults to 45. */
  timeToHireTargetWorkingDays: number;
}

interface FormErrors {
  jobTitle?: string;
  department?: string;
  location?: string;
  employmentType?: string;
  contractType?: string;
  salaryMin?: string;
  salaryMax?: string;
  description?: string;
}

interface RequisitionFormProps {
  onSaveDraft?: (data: RequisitionFormData) => void;
  onSubmitForApproval?: (data: RequisitionFormData) => void;
  initialData?: Partial<RequisitionFormData>;
  /** The requisition being edited — present only in edit mode. Mirrors JobPostingForm's jobPostingId. */
  requisitionId?: string;
  onSuccess?: (requisition: unknown) => void;
  variant?: 'page' | 'modal';
  onCancel?: () => void;
}

const WIZARD_STEPS: WizardStep[] = [
  { id: 'role', label: 'Role', description: 'Position details' },
  { id: 'compensation', label: 'Compensation', description: 'Salary range', skippable: true },
  { id: 'description', label: 'Description', description: 'Job description' },
  { id: 'verification', label: 'Verification', description: 'Background checks required', skippable: true },
  { id: 'review', label: 'Review', description: 'Review and submit' },
];

const inputClass =
  'w-full px-3 py-2 text-sm border border-gray-200 dark:border-gray-700 rounded-[2px] bg-white dark:bg-charcoal text-gray-900 focus:ring-2 focus:ring-primary/30 focus:border-primary';

const labelClass =
  'block text-xs font-medium text-gray-500 uppercase tracking-[0.05em] mb-1.5';

const errorInputClass =
  'w-full px-3 py-2 text-sm border border-red-300 dark:border-red-500 rounded-[2px] bg-white dark:bg-charcoal text-gray-900 focus:ring-2 focus:ring-red-300 focus:border-red-400';

const DEFAULT_REQUISITION_DATA: RequisitionFormData = {
  jobTitle: '',
  department: '',
  location: '',
  employmentType: '',
  contractType: '',
  salaryMin: '',
  salaryMax: '',
  description: '',
  hiringManagerId: undefined,
  hrApproverId: undefined,
  executiveApproverId: undefined,
  assignedRecruiterIds: undefined,
  teamMemberIds: undefined,
  justification: undefined,
  jobProfileId: undefined,
  jobProfileVersionNumber: undefined,
  jobGrade: undefined,
  occupationalLevel: undefined,
  contractDuration: undefined,
  competencies: [],
  requiredCheckTypes: '[]',
  enforceCheckCompletion: false,
  timeToHireTargetWorkingDays: 45,
};

const RequisitionForm: React.FC<RequisitionFormProps> = ({
  onSaveDraft,
  onSubmitForApproval,
  initialData = {},
  requisitionId,
  onSuccess,
  variant = 'page',
  onCancel,
}) => {
  const { toast } = useToast();
  const { departments } = useDepartments();
  const { employmentTypes } = useEmploymentTypes();
  const { hiringManagers } = useHiringManagers();
  const { recruiters, loading: recruitersLoading } = useRecruiters();
  const teamCandidates = useTeamCandidates();
  const { hrManagers } = useHrManagers();
  const { executives } = useExecutives();

  // Each department's designated HR Manager, by department name (requisitions store the name).
  const [departmentHrManagers, setDepartmentHrManagers] = useState<Record<string, string>>({});
  // Once someone picks an HR approver by hand, changing the department no longer overrides it.
  const [hrApproverChosen, setHrApproverChosen] = useState(Boolean(initialData.hrApproverId));
  useEffect(() => {
    let cancelled = false;
    departmentService.getAll(true).then((list) => {
      if (cancelled) return;
      const map: Record<string, string> = {};
      list.forEach((d) => { if (d.hrManagerId) map[d.name] = d.hrManagerId; });
      setDepartmentHrManagers(map);
    }).catch(() => {});
    return () => { cancelled = true; };
  }, []);
  const [currentStep, setCurrentStep] = useState(0);
  const [formData, setFormData] = useState<RequisitionFormData>({
    jobTitle: initialData.jobTitle || '',
    department: initialData.department || '',
    location: initialData.location || '',
    employmentType: initialData.employmentType || '',
    contractType: initialData.contractType || '',
    salaryMin: initialData.salaryMin || '',
    salaryMax: initialData.salaryMax || '',
    description: initialData.description || '',
    hiringManagerId: initialData.hiringManagerId || '',
    hrApproverId: initialData.hrApproverId || '',
    executiveApproverId: initialData.executiveApproverId || '',
    assignedRecruiterIds: initialData.assignedRecruiterIds || [],
    teamMemberIds: initialData.teamMemberIds || [],
    justification: initialData.justification || '',
    // Must be hydrated here too, not just carried in handleSelectProfile: update() now copies
    // these unconditionally from formData, so leaving them out of the initial state would make
    // re-saving an existing requisition silently erase them instead of silently preserving them.
    jobProfileId: initialData.jobProfileId || undefined,
    jobProfileVersionNumber: initialData.jobProfileVersionNumber || undefined,
    jobGrade: initialData.jobGrade || undefined,
    occupationalLevel: initialData.occupationalLevel || undefined,
    contractDuration: initialData.contractDuration || undefined,
    competencies: initialData.competencies || [],
    requiredCheckTypes: initialData.requiredCheckTypes || '[]',
    enforceCheckCompletion: initialData.enforceCheckCompletion || false,
    timeToHireTargetWorkingDays: initialData.timeToHireTargetWorkingDays ?? 45,
  });

  const isEditMode = !!requisitionId;

  // What the form opened with, so Cancel only asks when there is something to lose.
  const [openedWith, setOpenedWith] = useState(formData);
  const descriptionTouched = React.useRef(false);
  const [confirmingCancel, setConfirmingCancel] = useState(false);
  // Stops autosave once the person has left, so a pending save cannot bring back a discarded draft.
  const [leaving, setLeaving] = useState(false);

  const draft = useWizardDraft(formData, {
    wizardType: 'requisition',
    entityId: requisitionId,
    initialData: DEFAULT_REQUISITION_DATA,
    currentStep,
    enabled: !isEditMode && !leaving,
    onDraftRestored: (data, step) => {
      setFormData(data);
      setCurrentStep(step);
    },
    backendSave: async (data) => {
      if (onSaveDraft) {
        onSaveDraft(data);
        return;
      }
      const response = await apiFetch('/api/requisitions', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          ...data,
          salaryMin: data.salaryMin ? Number(data.salaryMin) : undefined,
          salaryMax: data.salaryMax ? Number(data.salaryMax) : undefined,
        }),
      });
      if (response.ok) {
        const result = await response.json();
        toast('Draft saved successfully', 'success');
        if (onSuccess) onSuccess(result);
      } else {
        const err = await response.json().catch(() => null);
        toast(`Error: ${err?.message || 'Failed to save draft'}`, 'error');
        throw new Error(err?.message || 'Failed to save draft');
      }
    },
  });

  React.useEffect(() => {
    if (draft.draftRestored) {
      toast('Draft restored', 'info', {
        label: 'Discard',
        onClick: () => {
          setFormData(DEFAULT_REQUISITION_DATA);
          setCurrentStep(0);
          draft.discardDraft();
        },
      });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [draft.draftRestored]);

  const leave = () => {
    setConfirmingCancel(false);
    draft.clearDraft();
    setLeaving(true);
    onCancel?.();
  };

  const handleCancel = () => {
    if (JSON.stringify(formData) === JSON.stringify(openedWith)) {
      leave();
    } else {
      setConfirmingCancel(true);
    }
  };

  const [errors, setErrors] = useState<FormErrors>({});
  const [isSubmitting, setIsSubmitting] = useState(false);

  // Job profile library picker — separate from formData since this is selection UI state, not
  // a form field itself.
  const [jobProfiles, setJobProfiles] = useState<JobProfile[]>([]);
  const [profilesLoading, setProfilesLoading] = useState(false);
  const [profilesError, setProfilesError] = useState<string | null>(null);
  const [selectedProfileId, setSelectedProfileId] = useState<string | null>(null);
  const [showProfilePicker, setShowProfilePicker] = useState(false);
  // Register #45 — which competency names came from the linked profile's UCF list (for the "from
  // job profile" badge) and which of the profile's own behavioural competencies this requisition
  // is currently missing (the warning CompetencyEditor renders, not computed-and-never-shown).
  const [profileCompetencyNames, setProfileCompetencyNames] = useState<Set<string>>(new Set());
  const [missingCompetencies, setMissingCompetencies] = useState<string[]>([]);

  useEffect(() => {
    if (!requisitionId) return;
    requisitionService.getCompetencyCheck(requisitionId).then(setMissingCompetencies).catch(() => {});
  }, [requisitionId]);

  const loadJobProfiles = async () => {
    try {
      setProfilesLoading(true);
      setProfilesError(null);
      setJobProfiles(await jobProfileService.getAllProfiles({ status: 'ACTIVE' }));
    } catch {
      setProfilesError('Failed to load the job profile library');
    } finally {
      setProfilesLoading(false);
    }
  };

  const handleSelectProfile = async (profile: JobProfile) => {
    if (selectedProfileId === profile.id) {
      // Deselect: clear provenance only, leave whatever the user has already typed.
      setSelectedProfileId(null);
      setFormData(prev => ({
        ...prev,
        jobProfileId: undefined,
        jobProfileVersionNumber: undefined,
        jobGrade: undefined,
        occupationalLevel: undefined,
      }));
      return;
    }
    const detail = await jobProfileService.getProfile(profile.id);
    if (!detail) return;
    const { currentVersion: v } = detail;
    setSelectedProfileId(profile.id);
    setFormData(prev => ({
      ...prev,
      jobTitle: profile.title,
      department: profile.department,
      description: flattenJobProfileToHtml(v),
      jobProfileId: profile.id,
      jobProfileVersionNumber: profile.currentVersionNumber,
      jobGrade: profile.jobGrade,
      occupationalLevel: v.occupationalLevel,
      // Register #45 — the one piece of "validated against the source job profile" that's
      // mechanically checkable: pre-populate BEHAVIOURAL from the profile's own UCF list.
      // LEADERSHIP/TECHNICAL entries (typed manually, if any) survive a profile pick unchanged —
      // only the BEHAVIOURAL slice is profile-derived.
      competencies: [
        ...(prev.competencies ?? []).filter(c => c.category !== 'BEHAVIOURAL'),
        ...(v.ucfCompetencyProfile ?? []).map((c): RequisitionCompetency => ({
          category: 'BEHAVIOURAL',
          competencyName: c.competencyName,
          required: c.rating === 'ESSENTIAL',
        })),
      ],
    }));
    setProfileCompetencyNames(new Set((v.ucfCompetencyProfile ?? []).map(c => c.competencyName)));
  };

  const handleInputChange = (e: React.ChangeEvent<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>) => {
    const { name, value } = e.target;
    setFormData(prev => {
      const next = { ...prev, [name]: value };
      if (name === 'hrApproverId') {
        setHrApproverChosen(value !== '');
      }
      if (name === 'department' && !hrApproverChosen) {
        next.hrApproverId = departmentHrManagers[value] || '';
      }
      // Hand-editing the title or department after picking a profile is the clear signal the
      // library link no longer describes what's actually in the form — those two fields are
      // exactly what's "pinned at the moment this requisition is built from a library entry".
      // Editing description does NOT clear it: that field is already a lossy, editable
      // concatenation by design, and tweaking it is expected.
      if ((name === 'jobTitle' || name === 'department') && prev.jobProfileId) {
        next.jobProfileId = undefined;
        next.jobProfileVersionNumber = undefined;
        setSelectedProfileId(null);
      }
      return next;
    });

    if (errors[name as keyof FormErrors]) {
      setErrors(prev => ({ ...prev, [name]: undefined }));
    }
  };

  const validateSalary = (): FormErrors => {
    const salaryErrors: FormErrors = {};
    const salaryMin = parseFloat(formData.salaryMin);
    const salaryMax = parseFloat(formData.salaryMax);

    if (formData.salaryMin && (isNaN(salaryMin) || salaryMin < 0)) {
      salaryErrors.salaryMin = 'Minimum salary must be a valid positive number';
    }
    if (formData.salaryMax && (isNaN(salaryMax) || salaryMax < 0)) {
      salaryErrors.salaryMax = 'Maximum salary must be a valid positive number';
    }
    if (formData.salaryMin && formData.salaryMax && salaryMin >= salaryMax) {
      salaryErrors.salaryMax = 'Maximum salary must be greater than minimum salary';
    }
    return salaryErrors;
  };

  const canProceedFromStep = (step: number): boolean => {
    switch (step) {
      case 0: // Role
        return !!(formData.jobTitle.trim() && formData.department.trim() && formData.location.trim() && formData.employmentType);
      case 1: // Compensation
        return Object.keys(validateSalary()).length === 0;
      case 2: // Description
        return true;
      case 3: // Verification
        return true;
      case 4: // Review
        return true;
      default:
        return false;
    }
  };

  const handleNext = () => {
    if (currentStep === 1) {
      const salaryErrors = validateSalary();
      if (Object.keys(salaryErrors).length > 0) {
        setErrors(salaryErrors);
        return;
      }
    }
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

  /**
   * Edit-mode-only save. This repurposes what was a dead function: the "Save Draft" button's
   * onClick never called the old handleSaveDraft — it called draft.saveDraftToBackend() directly,
   * which is itself a true no-op in edit mode (useWizardDraft returns enabled:false here, required
   * so a stale localStorage draft can't overwrite a just-fetched server record). Rewiring the
   * button (below) to call this instead is what makes "Save Changes" in edit mode actually do
   * something.
   */
  const handleSaveChanges = async () => {
    setIsSubmitting(true);

    const salaryErrors = validateSalary();
    if (Object.keys(salaryErrors).length > 0) {
      setErrors(salaryErrors);
      setIsSubmitting(false);
      return;
    }

    try {
      // RequisitionService.update() is a full overwrite, not a merge-patch — every field on the
      // existing record is unconditionally replaced from this payload. formData is fully populated
      // from the fetched record on load, so sending the complete snapshot is correct; this must
      // never be refactored into a "changed fields only" payload without also changing the
      // backend to merge.
      const updated = await requisitionService.updateRequisition(requisitionId!, {
        ...formData,
        salaryMin: formData.salaryMin ? Number(formData.salaryMin) : undefined,
        salaryMax: formData.salaryMax ? Number(formData.salaryMax) : undefined,
      });
      toast('Changes saved', 'success');
      if (onSuccess) onSuccess(updated);
    } catch (error) {
      toast(error instanceof Error ? error.message : 'Error saving changes', 'error');
    }

    setIsSubmitting(false);
  };

  const handleSubmitForApproval = async () => {
    setIsSubmitting(true);

    if (!stripHtmlToPlainText(formData.description).trim()) {
      setErrors({ description: 'Description is required for submission' });
      toast('Description is required for submission', 'info');
      setCurrentStep(2);
      setIsSubmitting(false);
      return;
    }

    try {
      if (onSubmitForApproval) {
        onSubmitForApproval(formData);
      } else {
        let targetId: string;

        if (isEditMode) {
          // Save the edited draft before advancing it — the requisition being edited is always a
          // DRAFT (the only entry point to this screen), so "Submit for Approval" still means
          // save-then-advance, exactly as in create mode. Skipping the save here would silently
          // submit the requisition's pre-edit field values.
          try {
            await requisitionService.updateRequisition(requisitionId!, {
              ...formData,
              salaryMin: formData.salaryMin ? Number(formData.salaryMin) : undefined,
              salaryMax: formData.salaryMax ? Number(formData.salaryMax) : undefined,
            });
          } catch (err) {
            toast(err instanceof Error ? err.message : 'Error saving requisition before submission', 'error');
            setIsSubmitting(false);
            return;
          }
          targetId = requisitionId!;
        } else {
          const createResponse = await apiFetch('/api/requisitions', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json' },
            body: JSON.stringify({
              ...formData,
              salaryMin: formData.salaryMin ? Number(formData.salaryMin) : undefined,
              salaryMax: formData.salaryMax ? Number(formData.salaryMax) : undefined,
            }),
          });

          if (!createResponse.ok) {
            const err = await createResponse.json().catch(() => null);
            toast(`Error creating requisition: ${err?.message || 'Failed to create'}`, 'error');
            setIsSubmitting(false);
            return;
          }

          const created = await createResponse.json();
          targetId = created.id;
        }

        const submitResponse = await apiFetch(`/api/requisitions/${targetId}/submit`, {
          method: 'POST',
        });

        if (submitResponse.ok) {
          const submitted = await submitResponse.json();
          draft.clearDraft();
          toast('Requisition submitted for approval successfully', 'success');
          if (onSuccess) onSuccess(submitted);
        } else {
          const err = await submitResponse.json().catch(() => null);
          toast(`Error submitting for approval: ${err?.message || 'Submit failed'}`, 'error');
        }
      }
    } catch (error) {
      console.error('Error submitting for approval:', error);
      toast('Error submitting for approval', 'error');
    }

    setIsSubmitting(false);
  };

  const employmentLabel = employmentTypes.find(t => t.value === formData.employmentType)?.label || formData.employmentType;

  const renderRoleStep = () => (
    <div className="space-y-5">
      <div className="border border-border rounded-card">
        <button
          type="button"
          onClick={() => {
            const next = !showProfilePicker;
            setShowProfilePicker(next);
            if (next && jobProfiles.length === 0) loadJobProfiles();
          }}
          className="w-full flex items-center justify-between px-4 py-3 text-sm font-medium text-foreground"
        >
          <span className="flex items-center gap-2">
            <BookOpenIcon className="w-4 h-4" />
            Start from a Job Profile (optional)
          </span>
          <ChevronDownIcon className={`w-4 h-4 transition-transform ${showProfilePicker ? 'rotate-180' : ''}`} />
        </button>
        {showProfilePicker && (
          <div className="px-4 pb-4">
            {profilesLoading && <CardSkeleton count={2} />}
            {profilesError && (
              <ErrorState title="Failed to load job profiles" message={profilesError} onRetry={loadJobProfiles} />
            )}
            {!profilesLoading && !profilesError && jobProfiles.length === 0 && (
              <p className="text-sm text-muted-foreground">No active job profiles in the library yet.</p>
            )}
            {!profilesLoading && !profilesError && jobProfiles.length > 0 && (
              <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
                {jobProfiles.map(profile => (
                  <div
                    key={profile.id}
                    onClick={() => handleSelectProfile(profile)}
                    role="button"
                    tabIndex={0}
                    onKeyDown={(e) => { if (e.key === 'Enter' || e.key === ' ') handleSelectProfile(profile); }}
                    className={`p-4 border-2 rounded-card cursor-pointer transition-colors ${
                      selectedProfileId === profile.id ? 'border-cta bg-cta/10' : 'border-border hover:border-muted-foreground'
                    }`}
                  >
                    <h3 className="text-sm font-semibold text-foreground">{profile.title}</h3>
                    <p className="text-xs text-muted-foreground mt-1">{profile.department}</p>
                  </div>
                ))}
              </div>
            )}
          </div>
        )}
      </div>

      <div>
        <label htmlFor="jobTitle" className={labelClass}>Job Title *</label>
        <input
          type="text"
          id="jobTitle"
          name="jobTitle"
          value={formData.jobTitle}
          onChange={handleInputChange}
          aria-required="true"
          aria-invalid={!!errors.jobTitle}
          className={errors.jobTitle ? errorInputClass : inputClass}
          placeholder="e.g., Senior Software Engineer"
        />
        {errors.jobTitle && (
          <p role="alert" className="mt-1 text-xs text-red-600">{errors.jobTitle}</p>
        )}
      </div>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-5">
        <div>
          <label htmlFor="department" className={labelClass}>Department *</label>
          <select
            id="department"
            name="department"
            value={formData.department}
            onChange={handleInputChange}
            aria-required="true"
            aria-invalid={!!errors.department}
            className={errors.department ? errorInputClass : inputClass}
          >
            <option value="">Select Department</option>
            {(formData.department && !departments.includes(formData.department)
              ? [formData.department, ...departments]
              : departments
            ).map(dept => (
              <option key={dept} value={dept}>{dept}</option>
            ))}
          </select>
          {errors.department && (
            <p role="alert" className="mt-1 text-xs text-red-600">{errors.department}</p>
          )}
        </div>

        <div>
          <label htmlFor="location" className={labelClass}>Location *</label>
          {/* Free text until the tenant seeds WORK_LOCATION, a select once they have. Register
              #140: this field is how "Sandton", "Sandton, Gauteng" and "IDC Snadtom" all became
              work locations in IDC's production data. */}
          <ReferenceSelect
            listType="WORK_LOCATION"
            id="location"
            name="location"
            value={formData.location}
            onChange={handleInputChange}
            required
            aria-invalid={!!errors.location}
            className={errors.location ? errorInputClass : inputClass}
            placeholder="e.g., New York, NY or Remote"
            emptyOptionLabel="Select Location"
          />
          {errors.location && (
            <p role="alert" className="mt-1 text-xs text-red-600">{errors.location}</p>
          )}
        </div>
      </div>

      <div>
        <label htmlFor="employmentType" className={labelClass}>Employment Type *</label>
        <select
          id="employmentType"
          name="employmentType"
          value={formData.employmentType}
          onChange={handleInputChange}
          aria-required="true"
          aria-invalid={!!errors.employmentType}
          className={errors.employmentType ? errorInputClass : inputClass}
        >
          <option value="">Select Employment Type</option>
          {employmentTypes.map(t => (
            <option key={t.value} value={t.value}>{t.label}</option>
          ))}
        </select>
        {errors.employmentType && (
          <p role="alert" className="mt-1 text-xs text-red-600">{errors.employmentType}</p>
        )}
        <p className="mt-1 text-xs text-muted-foreground">How much time the job takes.</p>
      </div>

      <div>
        <label htmlFor="contractType" className={labelClass}>Contract Type</label>
        {/* Tenure, not hours — a post can be full-time AND fixed-term for 24 months. Free text
            until the tenant seeds CONTRACT_TYPE, a picker once they have. Register #144. */}
        <ReferenceSelect
          listType="CONTRACT_TYPE"
          id="contractType"
          name="contractType"
          value={formData.contractType}
          onChange={handleInputChange}
          className={inputClass}
          placeholder="e.g. Permanent or Fixed Term Contract (24 months)"
          emptyOptionLabel="Select Contract Type"
        />
        <p className="mt-1 text-xs text-muted-foreground">How long the engagement lasts.</p>
      </div>

      <div>
        <label htmlFor="contractDuration" className={labelClass}>Contract Duration</label>
        {/* Not a new field. `contractDuration` has been on the Requisition entity and mapped in
            DynamoRequisitionRepository all along, and the review step already renders it — but no
            input existed anywhere, so it could only ever be set through the API. Register #144
            gives it one, because the alternative is encoding the term inside the contract type
            ("Fixed Term Contract (24 months)"), which makes "every fixed-term contract ending this
            quarter" unanswerable. Offer already models this properly as contractDurationMonths. */}
        <input
          type="text"
          id="contractDuration"
          name="contractDuration"
          value={formData.contractDuration || ''}
          onChange={handleInputChange}
          className={inputClass}
          placeholder="e.g. 24 months"
        />
        <p className="mt-1 text-xs text-muted-foreground">
          Leave blank for a permanent appointment.
        </p>
      </div>

      <div>
        <label htmlFor="hiringManagerId" className={labelClass}>Hiring Manager</label>
        <select
          id="hiringManagerId"
          name="hiringManagerId"
          value={formData.hiringManagerId}
          onChange={handleInputChange}
          className={inputClass}
        >
          <option value="">Select Hiring Manager</option>
          {hiringManagers.map(hm => (
            <option key={hm.id} value={hm.id}>{hm.name}</option>
          ))}
          {formData.hiringManagerId && !hiringManagers.some(hm => hm.id === formData.hiringManagerId) && (
            <option value={formData.hiringManagerId}>{formData.hiringManagerId}</option>
          )}
        </select>
      </div>

      <div>
        <label htmlFor="hrApproverId" className={labelClass}>HR Approver</label>
        <select
          id="hrApproverId"
          name="hrApproverId"
          value={formData.hrApproverId}
          onChange={handleInputChange}
          className={inputClass}
        >
          <option value="">
            {formData.department && departmentHrManagers[formData.department]
              ? 'Department default'
              : 'Any HR Manager'}
          </option>
          {hrManagers.map(hr => (
            <option key={hr.id} value={hr.id}>{hr.name}</option>
          ))}
          {formData.hrApproverId && !hrManagers.some(hr => hr.id === formData.hrApproverId) && (
            <option value={formData.hrApproverId}>{formData.hrApproverId}</option>
          )}
        </select>
        <p className="mt-1 text-xs text-muted-foreground">
          Only this HR Manager can approve the requisition at the HR stage. It can be forwarded to another HR Manager later.
        </p>
      </div>

      <div>
        <label htmlFor="executiveApproverId" className={labelClass}>Executive Approver</label>
        <select
          id="executiveApproverId"
          name="executiveApproverId"
          value={formData.executiveApproverId}
          onChange={handleInputChange}
          className={inputClass}
        >
          <option value="">Any Executive</option>
          {executives.map(exec => (
            <option key={exec.id} value={exec.id}>{exec.name}</option>
          ))}
          {formData.executiveApproverId && !executives.some(exec => exec.id === formData.executiveApproverId) && (
            <option value={formData.executiveApproverId}>{formData.executiveApproverId}</option>
          )}
        </select>
        <p className="mt-1 text-xs text-muted-foreground">
          Who approves the preferred candidate&apos;s sign-off at its final stage. Can be reassigned from the sign-off chain itself later.
        </p>
      </div>

      <div>
        {/* Register #48: metadata only — picking recruiters here does not change who can already
            see or act on this requisition. Every recruiter already can, via RequisitionAccess. */}
        <label htmlFor="assignedRecruiterIds" className={labelClass}>Assigned Recruiters</label>
        <SearchableDropdown
          id="assignedRecruiterIds"
          options={[
            ...recruiters.map((r) => ({ value: r.id, label: r.name, description: r.email })),
            // Someone assigned earlier who is no longer listed as a recruiter stays assigned, and
            // visible, until they are removed here.
            ...(formData.assignedRecruiterIds || [])
              .filter((id) => !recruiters.some((r) => r.id === id))
              .map((id) => ({ value: id, label: 'No longer a recruiter', description: id })),
          ]}
          value={formData.assignedRecruiterIds || []}
          onChange={(selected) => setFormData((prev) => ({ ...prev, assignedRecruiterIds: selected }))}
          loading={recruitersLoading}
          placeholder="Select recruiters"
          searchPlaceholder="Search recruiters by name or email"
        />
        <p className="mt-1 text-xs text-gray-500">
          Select as many as you need. For cover and notifications — does not restrict who can
          already see this requisition.
        </p>
      </div>

      <div>
        <label htmlFor="teamMemberIds" className={labelClass}>Team</label>
        <TeamPicker
          id="teamMemberIds"
          value={formData.teamMemberIds || []}
          onChange={(selected) => setFormData((prev) => ({ ...prev, teamMemberIds: selected }))}
          {...teamCandidates}
        />
        <p className="mt-1 text-xs text-gray-500">
          HR Administrators and anyone else working on this requisition. HR Administrators are
          notified when it is approved and when a candidate needs an interview or checks.
        </p>
      </div>

      <div>
        <label className={labelClass}>Competencies</label>
        <CompetencyEditor
          value={formData.competencies ?? []}
          onChange={(next) => setFormData((prev) => ({ ...prev, competencies: next }))}
          fromJobProfile={profileCompetencyNames}
          missingFromProfile={missingCompetencies}
        />
        <p className="mt-1 text-xs text-gray-500">
          Behavioural entries pre-fill from the linked job profile&apos;s UCF list when you pick one
          above. Leadership and technical entries are always entered here.
        </p>
      </div>

      <div>
        <label htmlFor="timeToHireTargetWorkingDays" className={labelClass}>
          Time-to-hire target (working days)
        </label>
        <input
          type="number"
          id="timeToHireTargetWorkingDays"
          name="timeToHireTargetWorkingDays"
          value={formData.timeToHireTargetWorkingDays}
          onChange={(e) =>
            setFormData((prev) => ({
              ...prev,
              timeToHireTargetWorkingDays: e.target.value === '' ? 45 : Number(e.target.value),
            }))
          }
          min="1"
          step="1"
          className={inputClass}
        />
        <p className="mt-1 text-xs text-gray-500">
          Working days from approval to every position being filled. Defaults to 45; change it for
          a role that needs longer.
        </p>
      </div>
    </div>
  );

  const renderCompensationStep = () => (
    <div className="space-y-5">
      <div>
        <p className="text-sm text-gray-600 mb-4">
          Specify the salary range for this position. This step is optional — you can skip it and add later.
        </p>
      </div>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-5">
        <div>
          <label htmlFor="salaryMin" className={labelClass}>Minimum Salary (R)</label>
          <input
            type="number"
            id="salaryMin"
            name="salaryMin"
            value={formData.salaryMin}
            onChange={handleInputChange}
            min="0"
            step="1000"
            aria-invalid={!!errors.salaryMin}
            className={errors.salaryMin ? errorInputClass : inputClass}
            placeholder="50000"
          />
          {errors.salaryMin && (
            <p role="alert" className="mt-1 text-xs text-red-600">{errors.salaryMin}</p>
          )}
        </div>
        <div>
          <label htmlFor="salaryMax" className={labelClass}>Maximum Salary (R)</label>
          <input
            type="number"
            id="salaryMax"
            name="salaryMax"
            value={formData.salaryMax}
            onChange={handleInputChange}
            min="0"
            step="1000"
            aria-invalid={!!errors.salaryMax}
            className={errors.salaryMax ? errorInputClass : inputClass}
            placeholder="80000"
          />
          {errors.salaryMax && (
            <p role="alert" className="mt-1 text-xs text-red-600">{errors.salaryMax}</p>
          )}
        </div>
      </div>
    </div>
  );

  const { catalogue: checkTypes, loading: catalogueLoading } = useCheckTypeCatalogue();

  const selectedCheckTypes = React.useMemo<string[]>(() => {
    try {
      const parsed = JSON.parse(formData.requiredCheckTypes || '[]');
      return Array.isArray(parsed) ? parsed : [];
    } catch {
      return [];
    }
  }, [formData.requiredCheckTypes]);

  const toggleCheckType = (code: string) => {
    const next = selectedCheckTypes.includes(code)
      ? selectedCheckTypes.filter((c) => c !== code)
      : [...selectedCheckTypes, code];
    setFormData((prev) => ({
      ...prev,
      requiredCheckTypes: JSON.stringify(next),
      // Enforcing an empty list would show a control that blocks nobody.
      enforceCheckCompletion: next.length === 0 ? false : prev.enforceCheckCompletion,
    }));
  };

  const renderDescriptionStep = () => (
    <div className="space-y-4">
      <div>
        <label htmlFor="justification" className={labelClass}>Justification (internal)</label>
        <textarea
          id="justification"
          name="justification"
          rows={4}
          value={formData.justification}
          onChange={handleInputChange}
          className={inputClass}
          placeholder="Why is this role needed now? (headcount growth, backfill, restructure, etc.)"
        />
      </div>

      <div>
        <label htmlFor="description" className={labelClass}>Job Description</label>
        <div onFocusCapture={() => { descriptionTouched.current = true; }}>
          <RichTextEditor
            id="description"
            value={formData.description}
            onChange={(html) => {
              // The editor tidies stored HTML as it opens. That is not the person's change, so it
              // must not make Cancel ask about discarding one.
              if (!descriptionTouched.current && formData.description === openedWith.description) {
                setOpenedWith(prev => ({ ...prev, description: html }));
              }
              setFormData(prev => ({ ...prev, description: html }));
              if (errors.description) setErrors(prev => ({ ...prev, description: undefined }));
            }}
            aria-invalid={!!errors.description}
            hasError={!!errors.description}
            placeholder="Describe the role, responsibilities, requirements, and qualifications..."
          />
        </div>
        {errors.description && (
          <p role="alert" className="mt-1 text-xs text-red-600">{errors.description}</p>
        )}
        <p className="mt-1.5 text-[10px] text-gray-400 uppercase tracking-[0.05em]">
          Required for submission. You can save as draft without a description.
        </p>
      </div>
    </div>
  );

  const renderVerificationStep = () => (
    <div className="space-y-4">
      {/* Deciding what must be verified is a role decision, made here before a job posting even
          exists. Any posting later raised from this requisition inherits a read-only copy. It stays
          changeable afterwards on the requisition itself (see the requisition detail page) — the
          need for a check is often discovered later, and by then the general edit path is closed. */}
      <div>
        <label className={labelClass}>Verification required before hire</label>
        {catalogueLoading ? (
          <p className="text-sm text-gray-500">Loading check types…</p>
        ) : checkTypes.length === 0 ? (
          <p className="text-sm text-gray-500">
            No verification provider is configured. This can be set later on the requisition.
          </p>
        ) : (
          <>
            <div className="grid gap-2 sm:grid-cols-2">
              {checkTypes.map((ct) => {
                const checked = selectedCheckTypes.includes(ct.code);
                return (
                  <label
                    key={ct.code}
                    className={`flex items-start gap-2.5 p-3 border rounded-[2px] cursor-pointer transition-colors ${
                      checked
                        ? 'border-primary/40 bg-primary/5'
                        : 'border-gray-200 dark:border-gray-700'
                    }`}
                  >
                    <input
                      type="checkbox"
                      className="mt-0.5"
                      checked={checked}
                      onChange={() => toggleCheckType(ct.code)}
                      aria-label={ct.name}
                    />
                    <span className="min-w-0">
                      <span className="block text-sm font-medium text-gray-900">{ct.name}</span>
                      {ct.turnaround && (
                        <span className="block text-xs text-gray-500 mt-0.5">{ct.turnaround}</span>
                      )}
                    </span>
                  </label>
                );
              })}
            </div>

            <label className="flex items-start gap-2.5 mt-4 cursor-pointer">
              <input
                type="checkbox"
                className="mt-0.5"
                checked={formData.enforceCheckCompletion}
                disabled={selectedCheckTypes.length === 0}
                onChange={(e) =>
                  setFormData((prev) => ({ ...prev, enforceCheckCompletion: e.target.checked }))
                }
                aria-label="Block progression until every required check is clear"
              />
              <span>
                <span className="block text-sm font-medium text-gray-900">
                  Block progression until every required check is clear
                </span>
                <span className="block text-xs text-gray-500 mt-0.5">
                  {selectedCheckTypes.length === 0
                    ? 'Select at least one check to enable this.'
                    : 'Candidates cannot pass Background Check until each selected check comes back clear.'}
                </span>
              </span>
            </label>
          </>
        )}
      </div>
    </div>
  );

  const renderReviewStep = () => {
    const descriptionPlainText = stripHtmlToPlainText(formData.description).trim();
    const hasDescription = !!descriptionPlainText;
    const nameOf = (people: { id: string; name: string }[], id?: string) =>
      id ? people.find((person) => person.id === id)?.name ?? null : null;
    const recruiterNames = (formData.assignedRecruiterIds || [])
      .map((id) => nameOf(recruiters, id))
      .filter((name): name is string => Boolean(name));
    const teamIds = formData.teamMemberIds || [];
    const teamNames = teamIds
      .map((id) => nameOf(teamCandidates.people, id))
      .filter((name): name is string => Boolean(name));
    const checkNames = selectedCheckTypes.map(
      (code) => checkTypes.find((ct) => ct.code === code)?.name ?? code.replace(/_/g, ' '),
    );
    const profile = jobProfiles.find((candidate) => candidate.id === (selectedProfileId ?? formData.jobProfileId));

    return (
      <div className="space-y-5" data-testid="requisition-review">
        <ReviewSection title="Role" onEdit={() => setCurrentStep(0)}>
          <ReviewGrid>
            <ReviewCard label="Job Title" value={formData.jobTitle || 'Not provided'} />
            <ReviewCard label="Department" value={formData.department || 'Not provided'} />
            <ReviewCard label="Location" value={formData.location || 'Not provided'} />
            <ReviewCard label="Employment Type" value={employmentLabel || 'Not provided'} />
            {formData.contractDuration && <ReviewCard label="Contract Duration" value={formData.contractDuration} />}
            {(profile || formData.jobProfileId) && (
              <ReviewCard
                label="Job Profile"
                value={[
                  profile?.title ?? 'Selected profile',
                  formData.jobProfileVersionNumber ? `version ${formData.jobProfileVersionNumber}` : null,
                ].filter(Boolean).join(', ')}
              />
            )}
            {formData.jobGrade && <ReviewCard label="Job Grade" value={formData.jobGrade} />}
            {formData.occupationalLevel && <ReviewCard label="Occupational Level" value={formData.occupationalLevel} />}
            <ReviewCard
              label="Hiring Manager"
              value={nameOf(hiringManagers, formData.hiringManagerId) ?? (formData.hiringManagerId ? 'Selected' : 'Not specified')}
            />
            <ReviewCard
              label="HR Approver"
              value={nameOf(hrManagers, formData.hrApproverId) ?? (formData.hrApproverId ? 'Selected' : 'Set from the department on submit')}
            />
            <ReviewCard
              label="Executive Approver"
              value={nameOf(executives, formData.executiveApproverId) ?? (formData.executiveApproverId ? 'Selected' : 'Any Executive')}
            />
            <ReviewCard
              label="Assigned Recruiters"
              value={recruiterNames.length > 0 ? recruiterNames.join(', ') : 'None assigned'}
            />
            <ReviewCard
              label="Team"
              value={
                teamNames.length > 0
                  ? teamNames.join(', ')
                  : teamIds.length > 0 ? `${teamIds.length} selected` : 'Nobody added'
              }
            />
            <ReviewCard
              label="Time-to-hire Target"
              value={`${formData.timeToHireTargetWorkingDays} working days`}
            />
          </ReviewGrid>
        </ReviewSection>

        <ReviewSection title="Compensation" onEdit={() => setCurrentStep(1)}>
          <ReviewGrid>
            <ReviewCard label="Minimum Salary" value={rand(formData.salaryMin) ?? 'Not specified'} />
            <ReviewCard label="Maximum Salary" value={rand(formData.salaryMax) ?? 'Not specified'} />
          </ReviewGrid>
        </ReviewSection>

        <ReviewSection title="Description" onEdit={() => setCurrentStep(2)}>
          {hasDescription ? (
            <div
              className="text-sm text-gray-700 prose prose-sm max-w-none"
              dangerouslySetInnerHTML={{ __html: sanitizeHtmlForRender(wrapLegacyPlainText(formData.description)) }}
            />
          ) : (
            <p className="m-0 text-xs text-amber-700 dark:text-amber-400">
              No description provided. You can save as draft, but a description is required to submit for approval.
            </p>
          )}
          <div className="mt-4">
            <div className="text-[10px] font-medium text-gray-400 uppercase tracking-[0.05em] mb-1">
              Justification (internal)
            </div>
            <p className="m-0 text-sm text-gray-900 whitespace-pre-wrap break-words">
              {formData.justification?.trim() || 'Not provided'}
            </p>
          </div>
        </ReviewSection>

        <ReviewSection title="Verification required before hire" onEdit={() => setCurrentStep(3)}>
          {checkNames.length > 0 ? (
            <>
              <ul className="m-0 flex list-none flex-col gap-2 p-0">
                {checkNames.map((name) => (
                  <li key={name} className="flex items-center gap-2.5 text-sm font-medium text-gray-900">
                    <span
                      aria-hidden="true"
                      className="grid h-[17px] w-[17px] flex-none place-items-center rounded-[5px] bg-surface-teal text-[0.625rem] font-extrabold text-accent-teal"
                    >
                      &#10003;
                    </span>
                    {name}
                  </li>
                ))}
              </ul>
              <p className="mt-3 mb-0 text-xs text-gray-500">
                {formData.enforceCheckCompletion
                  ? 'Progression is blocked past Background Check until every one of these is completed and clear.'
                  : 'Not enforced: candidates can progress before these are complete.'}
              </p>
            </>
          ) : (
            <p className="m-0 text-sm text-gray-500">No pre-hire verification required.</p>
          )}
        </ReviewSection>
      </div>
    );
  };

  const renderStepContent = () => {
    switch (currentStep) {
      case 0:
        return renderRoleStep();
      case 1:
        return renderCompensationStep();
      case 2:
        return renderDescriptionStep();
      case 3:
        return renderVerificationStep();
      case 4:
        return renderReviewStep();
      default:
        return null;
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
            type="button"
            onClick={handleCancel}
            disabled={isSubmitting || draft.isSavingToBackend}
            className="px-4 py-2 text-sm text-muted-foreground hover:text-gray-600 dark:hover:text-gray-300 transition-colors disabled:opacity-40 disabled:cursor-not-allowed"
          >
            Cancel
          </button>
        )}
        <button
          onClick={() => { if (isEditMode) { void handleSaveChanges(); } else { void draft.saveDraftToBackend(); } }}
          disabled={isSubmitting || draft.isSavingToBackend}
          className="inline-flex items-center gap-1.5 px-4 py-2 text-sm font-medium text-gray-600 border border-gray-200 dark:border-gray-700 rounded-full hover:bg-gray-50 dark:hover:bg-gray-800 transition-colors disabled:opacity-40 disabled:cursor-not-allowed"
        >
          <BookmarkIcon className="w-3.5 h-3.5" />
          {isEditMode
            ? (isSubmitting ? 'Saving...' : 'Save Changes')
            : (draft.isSavingToBackend ? 'Saving...' : 'Save Draft')}
        </button>
        <button
          onClick={handleSubmitForApproval}
          disabled={isSubmitting}
          className="inline-flex items-center gap-1.5 px-5 py-2 text-sm font-semibold bg-cta text-cta-foreground rounded-full hover:bg-cta/90 transition-colors disabled:opacity-40 disabled:cursor-not-allowed"
        >
          <DocumentTextIcon className="w-4 h-4" />
          {isSubmitting ? 'Submitting...' : 'Submit for Approval'}
        </button>
      </div>
    </div>
  ) : undefined;

  return (
    <WizardShell
      steps={WIZARD_STEPS}
      currentStep={currentStep}
      onNext={handleNext}
      onBack={handleBack}
      onSkip={handleSkip}
      canProceed={canProceedFromStep(currentStep)}
      title="Job Requisition"
      subtitle="Create a new job requisition for your department"
      footer={reviewFooter}
      variant={variant}
      onClose={onCancel ? handleCancel : undefined}
      onCancel={onCancel ? handleCancel : undefined}
      statusIndicator={draft.statusText || undefined}
    >
      {renderStepContent()}
      <ConfirmDialog
        open={confirmingCancel}
        title={isEditMode ? 'Discard your changes?' : 'Discard this requisition?'}
        message={isEditMode
          ? 'The requisition will stay as it was last saved.'
          : 'What you have entered will be lost. To keep it, go to the Review step and choose Save Draft.'}
        confirmLabel="Discard"
        cancelLabel="Keep editing"
        variant="danger"
        onConfirm={leave}
        onCancel={() => setConfirmingCancel(false)}
      />
    </WizardShell>
  );
};

/** "460000" → "R 460 000"; null when empty or not a number. */
function rand(value?: string): string | null {
  if (!value || !value.trim()) return null;
  const amount = Number(value);
  return Number.isFinite(amount) ? `R ${amount.toLocaleString('en-ZA', { maximumFractionDigits: 2 })}` : null;
}

/** One wizard step's answers, with a way back to that step. */
function ReviewSection({ title, onEdit, children }: { title: string; onEdit: () => void; children: React.ReactNode }) {
  return (
    <section aria-label={title} className="border border-gray-200 dark:border-gray-700 rounded-[2px]">
      <div className="flex items-center justify-between gap-3 px-4 py-2.5 border-b border-gray-200 dark:border-gray-700">
        <h3 className="m-0 text-sm font-semibold text-gray-900">{title}</h3>
        <button
          type="button"
          onClick={onEdit}
          className="text-xs font-medium text-primary hover:underline"
          aria-label={`Edit ${title}`}
        >
          Edit
        </button>
      </div>
      <div className="p-4">{children}</div>
    </section>
  );
}

function ReviewGrid({ children }: { children: React.ReactNode }) {
  return <div className="grid grid-cols-1 sm:grid-cols-2 md:grid-cols-3 gap-3">{children}</div>;
}

function ReviewCard({ label, value }: { label: string; value: string }) {
  return (
    <div className="bg-muted dark:bg-gray-800/50 border border-gray-200 dark:border-gray-700 rounded-[2px] p-3">
      <div className="text-[10px] font-medium text-gray-400 uppercase tracking-[0.05em] mb-1">
        {label}
      </div>
      {/* Wrapped, not truncated: the review is where every value must be readable in full. */}
      <div className="text-sm font-medium text-gray-900 break-words">
        {value}
      </div>
    </div>
  );
}

export default RequisitionForm;
