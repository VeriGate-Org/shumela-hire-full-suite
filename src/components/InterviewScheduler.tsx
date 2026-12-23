'use client';

import React, { useCallback, useEffect, useMemo, useState } from 'react';
import { useAuth } from '@/contexts/AuthContext';
import { apiFetch } from '@/lib/api-fetch';
import SearchableDropdown from '@/components/SearchableDropdown';
import { useInterviewTypes, useInterviewRounds } from '@/hooks/useLookups';
import WizardShell from '@/components/WizardShell';
import type { WizardStep } from '@/components/WizardShell';
import type { DropdownOption } from '@/components/SearchableDropdown';
import { useToast } from '@/components/Toast';
import { useWizardDraft } from '@/hooks/useWizardDraft';
import { CardSkeleton } from '@/components/LoadingComponents';
import ErrorState from '@/components/ErrorState';
import DocumentLibraryPicker from '@/components/documents/DocumentLibraryPicker';
import { interviewPanelService } from '@/services/interviewPanelService';
import RichTextEditor from '@/components/richtext/RichTextEditor';
import { sanitizeHtmlForRender, wrapLegacyPlainText } from '@/lib/richText';

interface InterviewSchedulerProps {
  interviewId?: number;
  applicationId?: string;
  onSuccess?: (interview: InterviewSaveResponse) => void;
  onCancel?: () => void;
  /**
   * Defaults to 'page'. It defaulted to 'modal', which was invisible while every caller passed the
   * prop — and would have rendered an overlay on top of the new routes, which pass nothing.
   * RequisitionForm already defaulted to 'page', which is why /requisitions/new worked and these
   * would not have.
   */
  variant?: 'page' | 'modal';
}

interface Application {
  id: string;
  applicantId: string;
  applicantName: string;
  applicantEmail: string;
  jobAdId: string;
  jobTitle: string;
  department: string;
  status: string;
  /** Mirrors `ApplicationLifecycleGuard`'s own range for `InterviewService.createInterview`. */
  canScheduleInterview?: boolean;
}

interface InterviewData {
  id?: number;
  title: string;
  type: string;
  round: string;
  scheduledAt: string;
  durationMinutes: number;
  location: string;
  meetingLink: string;
  phoneNumber: string;
  meetingRoom: string;
  instructions: string;
  agenda: string;
  interviewerId: number;
  interviewerIds: string[];
  // Application ids are UUID strings, like every other id in this component.
  // This was typed `number` and the picker below coerced the selected value
  // with Number(...), which is always NaN for a UUID — and `NaN > 0` is false,
  // so canProceedFromStep(0) never became true and the wizard could not be
  // left. Same defect as the interviewerIds and getActorId comments below.
  applicationId: string;
  interviewGuideDocumentId: string | null;
}

interface InterviewSaveResponse {
  id: number;
  title: string;
  scheduledAt: string;
  application: {
    id: number;
  };
}

interface Interviewer {
  id: number;
  name: string;
  email: string;
  role: string;
}

const WIZARD_STEPS: WizardStep[] = [
  { id: 'candidate', label: 'Candidate', description: 'Select application' },
  { id: 'setup', label: 'Setup', description: 'Round, type & panel' },
  { id: 'schedule', label: 'Schedule', description: 'Date & availability' },
  { id: 'details', label: 'Details', description: 'Location & agenda' },
  { id: 'review', label: 'Review', description: 'Confirm & schedule' },
];

// The backend's Interview.scheduledAt is a plain LocalDateTime — a naive
// wall-clock string with no timezone ("2026-06-30T09:12:38", never a "Z" or
// offset) — and every backend rule (business hours, 2-hour lead time,
// LocalDateTime.now() comparisons) evaluates it as-is, in whatever local
// time it represents. Round-tripping these through `new Date(x).toISOString()`
// re-expresses the value in UTC, silently shifting it by the browser's
// timezone offset (e.g. SAST, UTC+2, turns an intended 09:12 into a stored
// 07:12) — which either trips the backend's business-hours check (a
// legitimate update gets misreported as 404, see updateInterview's
// catch-all IllegalArgumentException -> notFound() mapping) or, worse,
// silently schedules the interview 2 hours off from what was entered with
// no error at all. Treat these values as plain strings instead.
const toLocalInputValue = (backendDateTime: string): string => backendDateTime.slice(0, 16);
const toBackendDateTime = (localInputValue: string): string =>
  localInputValue.length === 16 ? `${localInputValue}:00` : localInputValue;

// The datetime-local input's own `min` attribute — a browser-level floor so a time that's
// already too soon can't even be picked, rather than only being caught after the fact. It
// cannot express "weekdays only" or "08:00-18:00"; those stay in getScheduleError below.
// Built from local getters only, like every other date in this file (see the comment above
// toLocalInputValue) — never through toISOString, which would silently re-express it in UTC.
export const minScheduledAt = (now: number = Date.now()): string => {
  const d = new Date(now + 2 * 60 * 60 * 1000);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}T${pad(d.getHours())}:${pad(d.getMinutes())}`;
};

// Names the panelists an availability check found busy, in the same sentence shape whether
// it's one or several: "Jane Doe is not available at this time" / "Jane Doe, John Smith are
// not available at this time".
export const describeUnavailablePanelists = (labels: string[]): string =>
  `${labels.join(', ')} ${labels.length === 1 ? 'is' : 'are'} not available at this time`;

// Suggestions are generated from one panelist's free slots (see checkAvailability) — this
// keeps only the ones every OTHER panelist also has free, so a panel of three doesn't get
// offered a time only one of them can actually make. otherChecks[i] holds one availability
// boolean per other panelist for suggestions[i]; a suggestion with no companion checks (a
// single-panelist interview) passes through unfiltered.
export const suggestionsFreeForEveryone = (suggestions: string[], otherChecks: boolean[][]): string[] =>
  suggestions.filter((_, i) => (otherChecks[i] ?? []).every(Boolean));

const inputClass = (hasError?: boolean) =>
  `w-full p-3 border rounded-[2px] bg-card text-foreground focus:ring-2 focus:ring-ring/40 focus:border-ring focus:outline-none ${hasError ? 'border-destructive' : 'border-border'}`;

const selectClass =
  'w-full p-3 border border-border rounded-[2px] bg-card text-foreground focus:ring-2 focus:ring-ring/40 focus:border-ring focus:outline-none';

const labelClass = 'block text-xs font-semibold text-muted-foreground uppercase tracking-[0.05em] mb-1.5';

const DEFAULT_INTERVIEW_DATA: InterviewData = {
  title: '',
  type: 'VIDEO',
  round: 'SCREENING',
  scheduledAt: '',
  durationMinutes: 60,
  location: '',
  meetingLink: '',
  phoneNumber: '',
  meetingRoom: '',
  instructions: '',
  agenda: '',
  interviewerId: 1,
  interviewerIds: [],
  applicationId: '',
  interviewGuideDocumentId: null,
};

/**
 * Register #90: which panelists to add/remove to turn the real roster into the picker's current
 * selection. Pure so it's testable without rendering the whole wizard.
 */
export function reconcilePanelRoster(
  currentPanel: { userId: string }[],
  desiredUserIds: string[],
): { toRemove: string[]; toAdd: string[] } {
  const currentIds = new Set(currentPanel.map((m) => m.userId));
  const desiredIds = new Set(desiredUserIds);
  return {
    toRemove: currentPanel.map((m) => m.userId).filter((id) => !desiredIds.has(id)),
    toAdd: desiredUserIds.filter((id) => !currentIds.has(id)),
  };
}

export default function InterviewScheduler({ interviewId, applicationId: prefilledApplicationId, onSuccess, onCancel, variant = 'page' }: InterviewSchedulerProps) {
  const { user } = useAuth();
  const { toast } = useToast();
  const { interviewTypes: INTERVIEW_TYPES } = useInterviewTypes();
  const { interviewRounds: INTERVIEW_ROUNDS } = useInterviewRounds();
  const skipCandidateStep = !!prefilledApplicationId;
  const [currentStep, setCurrentStep] = useState(interviewId || skipCandidateStep ? 1 : 0);
  const [interviewers, setInterviewers] = useState<Interviewer[]>([]);
  // Whether the Teams integration preview on the Details step has been demonstrated. Presentation
  // only — nothing is connected to Microsoft Graph, and the panel says so on screen.
  const [teamsPreviewUsed, setTeamsPreviewUsed] = useState(false);
  const [formData, setFormData] = useState<InterviewData>({
    ...DEFAULT_INTERVIEW_DATA,
    applicationId: prefilledApplicationId || '',
  });

  const draft = useWizardDraft(formData, {
    wizardType: 'interview',
    entityId: interviewId,
    initialData: { ...DEFAULT_INTERVIEW_DATA, applicationId: prefilledApplicationId || '' },
    currentStep,
    enabled: !interviewId,
    onDraftRestored: (data, step) => {
      setFormData(data);
      setCurrentStep(step);
    },
  });

  useEffect(() => {
    if (draft.draftRestored) {
      toast('Draft restored', 'info', {
        label: 'Discard',
        onClick: () => {
          setFormData({ ...DEFAULT_INTERVIEW_DATA, applicationId: prefilledApplicationId || '' });
          setCurrentStep(skipCandidateStep ? 1 : 0);
          draft.discardDraft();
        },
      });
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [draft.draftRestored]);

  const [applications, setApplications] = useState<Application[]>([]);
  const [applicationsLoading, setApplicationsLoading] = useState(false);
  const [availability, setAvailability] = useState<string[]>([]);
  const [loading, setLoading] = useState(false);
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [checkingAvailability, setCheckingAvailability] = useState(false);

  // user.id is a UUID string (DynamoDB single-table id), not a numeric id —
  // Number(user?.id) always evaluated to NaN here, so this blocked every
  // interview create/update for every user with "Unable to identify current
  // user". Both /api/interviews createdBy/updatedBy params are plain
  // Strings on the backend, so there was never a reason to coerce this.
  const getActorId = useCallback((): string | null => {
    const actorId = user?.id;
    if (!actorId) {
      setErrors((prev) => ({ ...prev, general: 'Unable to identify current user. Please sign in again.' }));
      return null;
    }
    return actorId;
  }, [user]);

  const interviewerOptions: DropdownOption[] = useMemo(() => {
    return interviewers.map((i) => ({ value: String(i.id), label: i.name, description: i.role }));
  }, [interviewers]);

  const applicationOptions: DropdownOption[] = useMemo(
    () => applications
      .filter((app) => app.canScheduleInterview !== false)
      .map((app) => ({
        value: String(app.id),
        label: `${app.applicantName || 'Unknown'} - ${app.jobTitle || 'Unknown'}`,
        description: app.department ? `Department: ${app.department}` : undefined,
      })),
    [applications],
  );

  const selectedApplication = useMemo(
    () => applications.find((app) => app.id === formData.applicationId),
    [applications, formData.applicationId],
  );

  const loadApplications = useCallback(async () => {
    try {
      setApplicationsLoading(true);
      // Narrows the round-trip to the coarse ApplicationStatus values that can still be
      // schedulable — it used to be SCREENING alone, which silently excluded a candidate already
      // at Interview stage from their own re-schedule picker. canScheduleInterview (computed
      // server-side against the fine-grained PipelineStage the backend guard actually checks) is
      // the real, authoritative filter, applied client-side in applicationOptions below; this
      // query only avoids fetching candidates that could never pass it.
      const response = await apiFetch(
        '/api/applications?status=SUBMITTED,SCREENING,INTERVIEW_SCHEDULED,INTERVIEW_COMPLETED&size=200',
      );
      if (response.ok) {
        const data = await response.json();
        setApplications(data.content || data);
      }
    } catch (error) {
      console.error('Error loading applications:', error);
    } finally {
      setApplicationsLoading(false);
    }
  }, []);

  const loadInterview = useCallback(async () => {
    if (!interviewId) return;
    try {
      setLoading(true);
      const response = await apiFetch(`/api/interviews/${interviewId}`);
      if (response.ok) {
        const data = await response.json();
        setFormData({
          ...data,
          scheduledAt: toLocalInputValue(data.scheduledAt),
          applicationId: data.application?.id ?? '',
          // Register #90: additional panelists beyond the primary interviewer now come from the
          // real, structured panel roster (merged in below), not the old comma-separated-name
          // additionalInterviewers field. Seed with just the primary interviewer so .length reads
          // never throw before that fetch resolves.
          interviewerIds: data.interviewerId != null ? [String(data.interviewerId)] : [],
        });

        // Register #90: merge in the real panel roster — the primary interviewer stays first,
        // every other assigned panelist (a real, resolvable userId, not a parsed name) follows.
        try {
          const panel = await interviewPanelService.getPanel(String(interviewId));
          const additionalIds = panel.map((m) => m.userId).filter((id) => id !== String(data.interviewerId));
          if (additionalIds.length > 0) {
            setFormData((prev) => ({
              ...prev,
              interviewerIds: [...prev.interviewerIds, ...additionalIds],
            }));
          }
        } catch (err) {
          console.error('Error loading interview panel:', err);
        }

        // loadApplications() only ever loads SCREENING-stage candidates for
        // the "create new interview" picker. By the time an interview
        // exists to edit, its application has usually moved past that
        // stage (e.g. INTERVIEW, OFFER), so it's simply absent from that
        // list — selectedApplication then never resolves, and the Review
        // step's Candidate field silently shows "—" even though the
        // interview genuinely has one. Fetch this specific application
        // directly so it's always resolvable regardless of its current
        // status, and merge it in rather than replacing the list.
        const applicationId = data.application?.id;
        if (applicationId) {
          try {
            const appResponse = await apiFetch(`/api/applications/${applicationId}`);
            if (appResponse.ok) {
              const appData = await appResponse.json();
              setApplications((prev) => (prev.some((a) => a.id === appData.id) ? prev : [...prev, appData]));
            }
          } catch (err) {
            console.error('Error loading interview application:', err);
          }
        }
      }
    } catch (error) {
      console.error('Error loading interview:', error);
    } finally {
      setLoading(false);
    }
  }, [interviewId]);

  // The prefilled-applicationId create path (skipCandidateStep) jumps straight past the picker,
  // so loadApplications()'s SCREENING-only fetch never resolves this candidate either — same gap
  // loadInterview's own merge-in above exists to close, for the create rather than the edit case.
  // Without this, a late-stage candidate's canScheduleInterview was never known, and the form let
  // someone fill out all five steps before the backend's 400 on submit.
  const loadPrefilledApplication = useCallback(async () => {
    if (!prefilledApplicationId || interviewId) return;
    try {
      const response = await apiFetch(`/api/applications/${prefilledApplicationId}`);
      if (response.ok) {
        const appData = await response.json();
        setApplications((prev) => (prev.some((a) => a.id === appData.id) ? prev : [...prev, appData]));
      }
    } catch (err) {
      console.error('Error loading prefilled application:', err);
    }
  }, [prefilledApplicationId, interviewId]);

  const loadInterviewers = useCallback(async () => {
    try {
      const response = await apiFetch('/api/auth/interviewers');
      if (response.ok) {
        const data = await response.json();
        setInterviewers(data);
      }
    } catch (error) {
      console.error('Error loading interviewers:', error);
    }
  }, []);

  useEffect(() => {
    void loadApplications();
    void loadInterviewers();
    if (interviewId) {
      void loadInterview();
    } else {
      void loadPrefilledApplication();
    }
  }, [interviewId, loadApplications, loadInterview, loadInterviewers, loadPrefilledApplication]);

  useEffect(() => {
    if (formData.applicationId && formData.round) {
      const application = applications.find((app) => app.id === formData.applicationId);
      if (application) {
        const roundLabel = INTERVIEW_ROUNDS.find((round) => round.value === formData.round)?.label || '';
        setFormData((prev) => ({
          ...prev,
          title: `${roundLabel} - ${application.jobTitle || 'Untitled Position'}`,
        }));
      }
    }
  }, [formData.applicationId, formData.round, applications]);

  const handleInputChange = <K extends keyof InterviewData>(field: K, value: InterviewData[K]) => {
    setFormData((prev) => ({ ...prev, [field]: value }));
    if (errors[field]) {
      setErrors((prev) => ({ ...prev, [field]: '' }));
    }
  };

  const checkInterviewerAvailable = async (interviewerId: string, startTime: string): Promise<boolean> => {
    const response = await apiFetch(
      `/api/interviews/availability/interviewer/${interviewerId}?startTime=${startTime}&durationMinutes=${formData.durationMinutes}`,
    );
    if (!response.ok) return true; // a failed check should not itself read as a conflict
    const data = await response.json();
    return data.available !== false;
  };

  const checkAvailability = async () => {
    // interviewerIds holds UUID strings (see interviewerOptions above) —
    // Number(...) on one of these is always NaN, which sent every
    // availability/suggestion request to ".../interviewer/NaN". Use the id
    // as-is; it's a path segment, not a number.
    const [primaryInterviewerId, ...otherInterviewerIds] = formData.interviewerIds;
    if (!formData.scheduledAt || !primaryInterviewerId) return;

    try {
      setCheckingAvailability(true);
      const startTime = toBackendDateTime(formData.scheduledAt);

      // Every panelist is checked, not just the first — a panel's second or third
      // interviewer previously had no availability check run against them at all, so a
      // conflict for any of them never surfaced here and was only discovered on submit.
      const checks = await Promise.all(
        formData.interviewerIds.map(async (id) => ({ id, available: await checkInterviewerAvailable(id, startTime) })),
      );
      const unavailable = checks.filter((c) => !c.available);
      if (unavailable.length > 0) {
        const labels = unavailable.map(
          (c) => interviewerOptions.find((o) => o.value === c.id)?.label ?? c.id,
        );
        setErrors((prev) => ({ ...prev, scheduledAt: describeUnavailablePanelists(labels) }));
      } else {
        setErrors((prev) => ({ ...prev, scheduledAt: '' }));
      }

      const suggestionsResponse = await apiFetch(
        `/api/interviews/suggestions/interviewer/${primaryInterviewerId}?preferredDate=${startTime}&durationMinutes=${formData.durationMinutes}&numberOfSuggestions=5`,
      );

      if (suggestionsResponse.ok) {
        const suggestions = await suggestionsResponse.json() as string[];
        if (otherInterviewerIds.length === 0) {
          setAvailability(suggestions);
        } else {
          // Each suggestion is only free for the primary panelist by construction (see
          // getSuggestedTimeSlots) — filter down to the ones everyone else is free for too,
          // rather than offering a time that works for one person on the panel.
          const otherChecks = await Promise.all(
            suggestions.map((time) =>
              Promise.all(otherInterviewerIds.map((id) => checkInterviewerAvailable(id, time))),
            ),
          );
          setAvailability(suggestionsFreeForEveryone(suggestions, otherChecks));
        }
      }
    } catch (error) {
      console.error('Error checking availability:', error);
    } finally {
      setCheckingAvailability(false);
    }
  };

  const handleSuggestedTimeSelect = (suggestedTime: string) => {
    // GET /api/interviews/suggestions/interviewer/{id} returns a plain
    // List<LocalDateTime> — naive wall-clock strings with no timezone, same
    // as scheduledAt everywhere else (see toLocalInputValue above). Take it
    // as-is rather than parsing through Date/toISOString, which would
    // incorrectly reinterpret it as a UTC instant and shift it by the
    // browser's offset.
    handleInputChange('scheduledAt', toLocalInputValue(suggestedTime));
  };

  // ── Per-step validation ──────────────────────────────────────────────

  // Returns why the current scheduledAt fails the weekday/business-hours/
  // lead-time rule, or null if it's fine. The Next button used to just go
  // disabled with nothing but a static hint paragraph to explain why —
  // indistinguishable from "nothing I pick ever works". This gives a
  // specific, live reason instead, shown in the same slot as that hint.
  const getScheduleError = (): string | null => {
    if (!formData.scheduledAt) return null; // handled separately as "required"
    const d = new Date(formData.scheduledAt);
    if (isNaN(d.getTime())) return 'Enter a valid date and time';
    const day = d.getDay();
    if (day === 0 || day === 6) return 'Interviews can only be scheduled on a weekday (Monday–Friday)';
    const hour = d.getHours();
    if (hour < 8 || hour >= 18) return 'Interview time must be between 08:00 and 18:00';
    const hoursAhead = (d.getTime() - Date.now()) / (1000 * 60 * 60);
    if (hoursAhead < 2) return 'Interviews must be scheduled at least 2 hours from now';
    return null;
  };

  // Availability used to be checked only on blur — nothing on screen showed anything until
  // you'd already finished typing a date, which read as "does this even work?" for anyone who
  // paused mid-edit. A debounced effect checks as soon as there's a validly-shaped date,
  // without waiting for the field to lose focus. Skipped while the date itself already fails
  // getScheduleError's rule — no point asking the backend about a weekend or a Sunday 3am.
  useEffect(() => {
    if (!formData.scheduledAt || formData.interviewerIds.length === 0) return;
    if (getScheduleError()) return;
    const timeout = setTimeout(() => { void checkAvailability(); }, 400);
    return () => clearTimeout(timeout);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [formData.scheduledAt, formData.interviewerIds, formData.durationMinutes]);

  // Permissive until the application resolves (the prefill/edit fetches above are async), so this
  // never blocks a step before there's anything to judge it against — only an application that has
  // actually come back with canScheduleInterview: false stops the wizard.
  const candidateSchedulable = selectedApplication?.canScheduleInterview !== false;

  const canProceedFromStep = (step: number): boolean => {
    if (!candidateSchedulable) return false;
    switch (step) {
      case 0: return !!formData.applicationId;
      case 1: return !!formData.round && !!formData.type && formData.interviewerIds.length > 0;
      case 2: {
        if (!formData.scheduledAt) return false;
        if (formData.durationMinutes < 15 || formData.durationMinutes > 480) return false;
        if (getScheduleError()) return false;
        return true;
      }
      case 3: {
        if (formData.type === 'PHONE' && !formData.phoneNumber.trim()) return false;
        if (formData.type === 'VIDEO' && !formData.meetingLink.trim()) return false;
        if (['IN_PERSON', 'PANEL', 'GROUP'].includes(formData.type) && !formData.location.trim()) return false;
        return true;
      }
      case 4: return true;
      default: return false;
    }
  };

  const handleNext = () => {
    if (currentStep < WIZARD_STEPS.length - 1 && canProceedFromStep(currentStep)) {
      setCurrentStep((s) => s + 1);
    }
  };

  const handleBack = () => {
    if (currentStep > (interviewId ? 1 : 0)) {
      setCurrentStep((s) => s - 1);
    }
  };

  const handleSubmit = async () => {
    const actorId = getActorId();
    if (!actorId) return;

    try {
      setLoading(true);

      // interviewerIds holds UUID strings — Number(...) on one of these is
      // always NaN, which JSON.stringify then always serializes as null.
      // That's exactly why every update/create silently saved with no
      // interviewer attached, and (worse) why validateInterviewScheduling's
      // isInterviewerAvailable(null, ...) call could itself throw, which the
      // controller's catch-all reports back as a plain 404.
      const primaryInterviewerId = formData.interviewerIds[0] ?? null;

      const additionalIds = formData.interviewerIds.slice(1);

      const submitData = {
        title: formData.title,
        type: formData.type,
        round: formData.round,
        scheduledAt: toBackendDateTime(formData.scheduledAt),
        durationMinutes: formData.durationMinutes,
        location: formData.location || null,
        meetingLink: formData.meetingLink || null,
        phoneNumber: formData.phoneNumber || null,
        meetingRoom: formData.meetingRoom || null,
        instructions: formData.instructions || null,
        agenda: formData.agenda || null,
        interviewerId: primaryInterviewerId,
        applicationId: formData.applicationId,
        interviewGuideDocumentId: formData.interviewGuideDocumentId || null,
      };

      const url = interviewId
        ? `/api/interviews/${interviewId}?updatedBy=${actorId}`
        : `/api/interviews?createdBy=${actorId}`;
      const method = interviewId ? 'PUT' : 'POST';

      const response = await apiFetch(url, {
        method,
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(submitData),
      });

      if (response.ok) {
        const result = await response.json() as InterviewSaveResponse;
        const savedInterviewId = String(result.id);

        // Register #90: reconcile the real panel roster against the picker's current selection —
        // additionalInterviewers (a parsed name string) is retired; every non-primary interviewer
        // is now assigned as a structured, resolvable InterviewPanelMember row instead.
        try {
          const currentPanel = await interviewPanelService.getPanel(savedInterviewId);
          const { toRemove, toAdd } = reconcilePanelRoster(currentPanel, additionalIds);
          await Promise.all([
            ...toRemove.map((userId) => interviewPanelService.removePanelMember(savedInterviewId, userId)),
            ...toAdd.map((userId) => interviewPanelService.assignPanelMember(savedInterviewId, userId)),
          ]);
        } catch (err) {
          console.error('Error reconciling interview panel:', err);
          toast('Interview saved, but the panel roster may not be up to date', 'error');
        }

        draft.clearDraft();
        toast('Interview scheduled successfully', 'success');
        onSuccess?.(result);
      } else {
        let errorMessage = 'Failed to save interview';
        try {
          const errorData = await response.json();
          errorMessage = errorData.message || errorData.error || errorMessage;
        } catch {
          // Response body may be empty on 400
        }
        setErrors({ general: errorMessage });
        toast('Failed to save interview', 'error');
      }
    } catch (error) {
      console.error('Error saving interview:', error);
      setErrors({ general: 'An error occurred while saving' });
      toast('Failed to save interview', 'error');
    } finally {
      setLoading(false);
    }
  };

  // ── Step renderers ───────────────────────────────────────────────────

  const renderCandidateStep = () => (
    <div>
      <h3 className="text-sm font-bold text-foreground mb-1">Select Candidate</h3>
      <p className="text-xs text-muted-foreground mb-5">Search for the application you want to schedule an interview for.</p>

      <SearchableDropdown
        label="Application"
        required
        options={applicationOptions}
        value={formData.applicationId ? [formData.applicationId] : []}
        onChange={(vals) => handleInputChange('applicationId', vals.length > 0 ? vals[0] : '')}
        multi={false}
        loading={applicationsLoading}
        placeholder="Search by candidate name or job title..."
        searchPlaceholder="Search by candidate name or job title..."
      />

      <div className="mt-4 p-3 bg-blue-50 dark:bg-blue-900/20 border border-blue-200 dark:border-blue-800 rounded-[2px] text-xs text-blue-700 dark:text-blue-300">
        Only candidates who haven&apos;t yet moved past the interview stage are shown.
      </div>
    </div>
  );

  const renderSetupStep = () => (
    <div>
      <h3 className="text-sm font-bold text-foreground mb-1">Interview Setup</h3>
      <p className="text-xs text-muted-foreground mb-5">Configure the interview round, type, and panel.</p>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
        <div>
          <label htmlFor="interview-round" className={labelClass}>Interview Round *</label>
          <select
            id="interview-round"
            value={formData.round}
            onChange={(e) => handleInputChange('round', e.target.value)}
            className={selectClass}
          >
            {INTERVIEW_ROUNDS.map((r) => (
              <option key={r.value} value={r.value}>{r.label}</option>
            ))}
          </select>
        </div>
        <div>
          <label htmlFor="interview-type" className={labelClass}>Interview Type *</label>
          <select
            id="interview-type"
            value={formData.type}
            onChange={(e) => handleInputChange('type', e.target.value)}
            className={selectClass}
          >
            {INTERVIEW_TYPES.map((t) => (
              <option key={t.value} value={t.value}>{t.label}</option>
            ))}
          </select>
        </div>
      </div>

      <div className="mt-4">
        <label htmlFor="interview-title" className={labelClass}>Interview Title</label>
        <input
          type="text"
          id="interview-title"
          value={formData.title}
          onChange={(e) => handleInputChange('title', e.target.value)}
          className={inputClass()}
          placeholder="Auto-populated from round + job title"
        />
        <p className="text-[10px] text-muted-foreground mt-1">Auto-populated from round and job title</p>
      </div>

      <div className="mt-4">
        <SearchableDropdown
          label="Interviewer(s)"
          required
          options={interviewerOptions}
          value={formData.interviewerIds}
          onChange={(vals) => handleInputChange('interviewerIds', vals as unknown as string[])}
          multi={true}
          placeholder="Select interviewers..."
          searchPlaceholder="Search by name or role..."
        />
      </div>
    </div>
  );

  const renderScheduleStep = () => {
    const scheduleError = getScheduleError();
    // One slot, one message: the rule by default, that same rule in red the moment it's
    // broken, the specific panelist conflict once the backend has had a chance to answer, or
    // a transient "checking" note while it's in flight. Previously this was two separate,
    // sometimes-redundant blocks — a static amber rule banner below the grid that never
    // changed, plus up to three stacked messages under the field it was restating.
    const scheduleHint = scheduleError || errors.scheduledAt
      || (checkingAvailability ? 'Checking availability…' : 'Weekdays only, 08:00 – 18:00. Must be at least 2 hours from now.');
    const scheduleHintTone = scheduleError || errors.scheduledAt
      ? 'text-red-500'
      : checkingAvailability ? 'text-primary' : 'text-muted-foreground';
    return (
    <div>
      <h3 className="text-sm font-bold text-foreground mb-1">Date and Time</h3>
      <p className="text-xs text-muted-foreground mb-5">Choose when the interview will take place. Availability is checked automatically.</p>

      <div className="grid grid-cols-1 md:grid-cols-2 gap-4">
        <div>
          <label htmlFor="scheduled-at" className={labelClass}>Date &amp; Time *</label>
          <input
            type="datetime-local"
            id="scheduled-at"
            min={minScheduledAt()}
            value={formData.scheduledAt}
            onChange={(e) => handleInputChange('scheduledAt', e.target.value)}
            className={inputClass(!!errors.scheduledAt || !!scheduleError)}
          />
          <p className={`text-xs mt-1 ${scheduleHintTone}`}>{scheduleHint}</p>
        </div>
        <div>
          <label htmlFor="duration-minutes" className={labelClass}>Duration (minutes) *</label>
          <input
            type="number"
            id="duration-minutes"
            min="15"
            max="480"
            step="15"
            value={formData.durationMinutes}
            onChange={(e) => handleInputChange('durationMinutes', Number(e.target.value))}
            className={inputClass(!!errors.durationMinutes)}
          />
          {errors.durationMinutes && <p className="text-red-500 text-xs mt-1">{errors.durationMinutes}</p>}
        </div>
      </div>

      {availability.length > 0 && (
        <div className="mt-4 p-4 bg-emerald-50 dark:bg-emerald-900/20 border border-emerald-200 dark:border-emerald-800 rounded-[2px]">
          <p className="text-xs font-bold text-emerald-700 dark:text-emerald-300 mb-2">
            {formData.interviewerIds.length > 1 ? 'Suggested times free for every panelist' : 'Suggested available times'}
          </p>
          <div className="flex flex-wrap gap-2">
            {availability.map((time) => (
              <button
                key={time}
                type="button"
                onClick={() => handleSuggestedTimeSelect(time)}
                className="px-3 py-1.5 bg-card border border-border rounded-full text-xs font-medium text-foreground hover:bg-accent transition-colors"
              >
                {new Date(time).toLocaleString()}
              </button>
            ))}
          </div>
        </div>
      )}
    </div>
    );
  };

  const renderDetailsStep = () => (
    <div>
      <h3 className="text-sm font-bold text-foreground mb-1">Interview Details</h3>
      <p className="text-xs text-muted-foreground mb-5">Add location, agenda, and candidate instructions.</p>

      {/* Conditional location fields */}
      {formData.type === 'VIDEO' && (
        <div className="mb-4">
          <label htmlFor="meeting-link" className={labelClass}>Meeting Link *</label>
          <input
            type="url"
            id="meeting-link"
            value={formData.meetingLink}
            onChange={(e) => handleInputChange('meetingLink', e.target.value)}
            className={inputClass(!!errors.meetingLink)}
            placeholder="https://meet.google.com/..."
          />
          {errors.meetingLink && <p className="text-red-500 text-xs mt-1">{errors.meetingLink}</p>}

          {/* Shows what scheduling looks like once a calendar is connected: the organiser stops
              pasting a link and the meeting is created here instead. Deliberately inert — it
              fills the field above with an example address and nothing is sent anywhere. The
              panel states that it is not connected so a walkthrough cannot be read as a working
              integration; replacing it with real Microsoft Graph calls is a separate piece of
              work, and until then the honest version of this is a labelled preview. */}
          <div className="mt-3 rounded-control border border-dashed border-border bg-muted/50 p-3">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <div className="min-w-0">
                <p className="text-xs font-semibold text-foreground">Microsoft Teams</p>
                <p className="text-[11px] text-muted-foreground">
                  Not connected — preview of how scheduling would work once it is.
                </p>
              </div>
              <button
                type="button"
                onClick={() => {
                  handleInputChange(
                    'meetingLink',
                    'https://teams.microsoft.com/l/meetup-join/19%3ameeting_EXAMPLE',
                  );
                  setTeamsPreviewUsed(true);
                }}
                className="shrink-0 rounded-full border border-border px-3 py-1.5 text-[11px] font-semibold uppercase tracking-wider text-foreground hover:bg-accent"
              >
                Create Teams meeting
              </button>
            </div>
            {teamsPreviewUsed && (
              <p className="mt-2 text-[11px] text-muted-foreground">
                With Teams connected, the link above is generated when the interview is saved, and
                the candidate and every interviewer receive the invitation on their calendars. This
                example link is not a real meeting.
              </p>
            )}
          </div>
        </div>
      )}

      {formData.type === 'PHONE' && (
        <div className="mb-4">
          <label htmlFor="phone-number" className={labelClass}>Phone Number *</label>
          <input
            type="tel"
            id="phone-number"
            value={formData.phoneNumber}
            onChange={(e) => handleInputChange('phoneNumber', e.target.value)}
            className={inputClass(!!errors.phoneNumber)}
            placeholder="+27 11 123 4567"
          />
          {errors.phoneNumber && <p className="text-red-500 text-xs mt-1">{errors.phoneNumber}</p>}
        </div>
      )}

      {['IN_PERSON', 'PANEL', 'GROUP'].includes(formData.type) && (
        <div className="grid grid-cols-1 md:grid-cols-2 gap-4 mb-4">
          <div>
            <label htmlFor="interview-location" className={labelClass}>Location *</label>
            <input
              type="text"
              id="interview-location"
              value={formData.location}
              onChange={(e) => handleInputChange('location', e.target.value)}
              className={inputClass(!!errors.location)}
              placeholder="Conference Room A, 2nd Floor"
            />
            {errors.location && <p className="text-red-500 text-xs mt-1">{errors.location}</p>}
          </div>
          {['PANEL', 'GROUP'].includes(formData.type) && (
            <div>
              <label className={labelClass}>Meeting Room</label>
              <input
                type="text"
                value={formData.meetingRoom}
                onChange={(e) => handleInputChange('meetingRoom', e.target.value)}
                className={inputClass()}
                placeholder="Boardroom 1"
              />
            </div>
          )}
        </div>
      )}

      <div className="mb-4">
        <label className={labelClass}>Interview Agenda</label>
        <RichTextEditor
          value={formData.agenda}
          onChange={(html) => handleInputChange('agenda', html)}
          placeholder="Outline the topics and structure of the interview..."
        />
      </div>

      <div className="mb-4">
        <label className={labelClass}>Instructions for Candidate</label>
        <RichTextEditor
          value={formData.instructions}
          onChange={(html) => handleInputChange('instructions', html)}
          placeholder="What to prepare, where to go, what to bring..."
        />
      </div>

      <DocumentLibraryPicker
        category="INTERVIEW_GUIDE"
        value={formData.interviewGuideDocumentId}
        onChange={(documentId) => handleInputChange('interviewGuideDocumentId', documentId)}
        label="Interview Guide"
      />
    </div>
  );

  const renderReviewStep = () => {
    const roundLabel = INTERVIEW_ROUNDS.find((r) => r.value === formData.round)?.label || formData.round;
    const typeLabel = INTERVIEW_TYPES.find((t) => t.value === formData.type)?.label || formData.type;
    const interviewerNames = formData.interviewerIds
      .map((id) => interviewerOptions.find((o) => o.value === id)?.label)
      .filter(Boolean)
      .join(', ');

    const locationDisplay =
      formData.type === 'VIDEO' ? formData.meetingLink :
      formData.type === 'PHONE' ? formData.phoneNumber :
      formData.location || '—';

    const locationLabel =
      formData.type === 'VIDEO' ? 'Meeting Link' :
      formData.type === 'PHONE' ? 'Phone Number' :
      'Location';

    return (
      <div>
        <h3 className="text-sm font-bold text-foreground mb-1">Review Interview</h3>
        <p className="text-xs text-muted-foreground mb-5">Confirm all details before scheduling.</p>

        {errors.general && (
          <div className="mb-4 p-3 bg-red-50 dark:bg-red-900/20 border border-red-200 dark:border-red-800 rounded-[2px] text-xs text-red-700 dark:text-red-300">
            {errors.general}
          </div>
        )}

        <div className="grid grid-cols-1 md:grid-cols-2 gap-3">
          <ReviewCard label="Candidate" value={selectedApplication?.applicantName || '—'} sub={selectedApplication ? `${selectedApplication.jobTitle} — ${selectedApplication.department}` : undefined} />
          <ReviewCard label="Interview" value={`${roundLabel} — ${typeLabel}`} />
          <ReviewCard label="Date & Time" value={formData.scheduledAt ? new Date(formData.scheduledAt).toLocaleString() : '—'} sub={`${formData.durationMinutes} minutes`} />
          <ReviewCard label="Interviewers" value={interviewerNames || '—'} />
          <div className="md:col-span-2">
            <ReviewCard label={locationLabel} value={locationDisplay} />
          </div>
          {formData.agenda && (
            <div className="md:col-span-2">
              <ReviewCard label="Agenda" html={formData.agenda} />
            </div>
          )}
          {formData.instructions && (
            <div className="md:col-span-2">
              <ReviewCard label="Candidate Instructions" html={formData.instructions} />
            </div>
          )}
        </div>
      </div>
    );
  };

  // ── Render ───────────────────────────────────────────────────────────

  if (loading && interviewId) {
    return <CardSkeleton count={2} />;
  }

  const steps = interviewId ? WIZARD_STEPS.slice(1) : WIZARD_STEPS;
  const effectiveStep = interviewId ? currentStep - 1 : currentStep;

  const stepContent = [renderCandidateStep, renderSetupStep, renderScheduleStep, renderDetailsStep, renderReviewStep];

  const reviewFooter = (
    <div className="flex items-center justify-between px-6 py-4 border-t border-border">
      <button
        onClick={handleBack}
        className="inline-flex items-center gap-1.5 px-4 py-2 text-sm font-medium text-muted-foreground border border-border rounded-full hover:bg-accent transition-colors"
      >
        &larr; Back
      </button>
      <div className="flex items-center gap-2">
        {onCancel && (
          <button
            onClick={onCancel}
            className="px-4 py-2 text-sm text-muted-foreground hover:text-foreground transition-colors"
          >
            Cancel
          </button>
        )}
        <button
          onClick={handleSubmit}
          disabled={loading || !candidateSchedulable}
          className="inline-flex items-center gap-1.5 px-5 py-2 text-sm font-semibold btn-cta rounded-full transition-colors disabled:opacity-40 disabled:cursor-not-allowed"
        >
          {loading ? (
            <>
              <div className="animate-spin rounded-full h-3.5 w-3.5 border-b-2 border-white" />
              Saving...
            </>
          ) : (
            interviewId ? 'Update Interview' : 'Schedule Interview'
          )}
        </button>
      </div>
    </div>
  );

  return (
    <WizardShell
      steps={steps}
      currentStep={effectiveStep}
      onNext={handleNext}
      onBack={handleBack}
      canProceed={canProceedFromStep(currentStep)}
      title={interviewId ? 'Edit Interview' : 'Schedule Interview'}
      subtitle={selectedApplication ? `${selectedApplication.applicantName} — ${selectedApplication.jobTitle}` : undefined}
      footer={currentStep === 4 || (interviewId && currentStep === 4) ? reviewFooter : undefined}
      variant={variant}
      onClose={onCancel}
      statusIndicator={draft.statusText || undefined}
    >
      {/* Shown on every step, not only the review step's own errors.general — a prefilled
          applicationId skips straight to step 1, and this candidate's status is known from the
          very first render, not only after filling out the rest of the form. */}
      {!candidateSchedulable && (
        <div className="mb-4 p-3 bg-red-50 dark:bg-red-900/20 border border-red-200 dark:border-red-800 rounded-[2px] text-xs text-red-700 dark:text-red-300">
          {selectedApplication?.applicantName || 'This candidate'} has already moved past the
          interview stage and cannot be scheduled for another one.
        </div>
      )}
      {stepContent[currentStep]()}
    </WizardShell>
  );
}

function ReviewCard({ label, value, sub, html }: { label: string; value?: string; sub?: string; html?: string }) {
  return (
    <div className="bg-muted/50 border border-border rounded-[2px] p-4">
      <div className="text-[10px] font-semibold text-muted-foreground uppercase tracking-[0.05em] mb-1">{label}</div>
      {html !== undefined ? (
        <div
          className="prose prose-sm max-w-none text-sm text-foreground"
          dangerouslySetInnerHTML={{ __html: sanitizeHtmlForRender(wrapLegacyPlainText(html)) }}
        />
      ) : (
        <div className="text-sm font-semibold text-foreground break-words">{value}</div>
      )}
      {sub && <div className="text-xs text-muted-foreground mt-0.5">{sub}</div>}
    </div>
  );
}
