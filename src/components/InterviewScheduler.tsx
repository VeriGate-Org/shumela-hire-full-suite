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
import { interviewQuestionBankService } from '@/services/interviewQuestionBankService';
import type { InterviewQuestionSet } from '@/services/interviewQuestionBankService';
import RichTextEditor from '@/components/richtext/RichTextEditor';
import { sanitizeHtmlForRender, wrapLegacyPlainText } from '@/lib/richText';
import AiAssistPanel from '@/components/ai/AiAssistPanel';
import AiInterviewQuestionGenerator from '@/components/ai/AiInterviewQuestionGenerator';
import type { GeneratedQuestion, InterviewType as AiInterviewType } from '@/types/ai';

/** The subset of InterviewType (useInterviewTypes()) that also names one of the AI generator's
 *  own question categories — used to default its Interview Type select instead of leaving it at
 *  'TECHNICAL' regardless of the round/type just chosen above it. */
const AI_INTERVIEW_TYPE_OVERLAP = new Set<string>(['TECHNICAL', 'BEHAVIOURAL', 'COMPETENCY', 'PANEL', 'CASE_STUDY']);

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

export interface Application {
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
  /** Resolved server-side from jobPostingId -> JobPosting.requisitionId — null for an
   *  application whose posting isn't linked to a requisition, which is a real, valid state
   *  (not every posting is requisition-driven), not a loading gap. */
  requisitionId?: string | null;
}

export interface RequisitionGroup { requisitionId: string; jobTitle: string; department: string; applications: Application[] }

// Grouped client-side from the same eligible-applications list applicationOptions already
// filters — no separate "requisitions needing interviews" endpoint exists or is needed, since
// this wizard already loads every schedulable application up front. An application with no
// requisitionId (its posting isn't requisition-linked) is simply not groupable here; it's still
// reachable via "By candidate name". Insertion order is preserved per group (first application
// seen becomes the group's jobTitle/department label), and groups themselves keep the order their
// first application was encountered in.
export const groupApplicationsByRequisition = (applications: Application[]): RequisitionGroup[] => {
  const groups = new Map<string, RequisitionGroup>();
  applications
    .filter((app) => app.canScheduleInterview !== false && app.requisitionId)
    .forEach((app) => {
      const id = app.requisitionId as string;
      const existing = groups.get(id);
      if (existing) {
        existing.applications.push(app);
      } else {
        groups.set(id, { requisitionId: id, jobTitle: app.jobTitle || 'Untitled role', department: app.department || '', applications: [app] });
      }
    });
  return Array.from(groups.values());
};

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
  // '' means "leave whatever's already assigned alone" (editing) or "none yet" (new) — never an
  // explicit detach. updateInterview's own questionSetId null-guard already treats null this same
  // way, so sending '' as null here can't silently clear a set assigned through some other path.
  questionSetId: string;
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

// ── Schedule step: calendar + slot grid ─────────────────────────────────
//
// Replaces the old "type a date, wait for the backend to check it" flow. A month of each
// panelist's SCHEDULED/RESCHEDULED interviews is fetched once per month (GET
// /api/interviews/calendar/{interviewerId}?year=&month=, already built for the calendar page —
// see InterviewController#getInterviewerCalendar) and every half-hour business-hour slot's
// availability is then derived client-side, with no further network calls as the user clicks
// around the grid. Cheaper than checking each candidate slot individually, and it's what lets a
// whole day's slots — and a whole month's "has anything free" dots — render at once.

const pad2 = (n: number): string => String(n).padStart(2, '0');

/** "YYYY-MM-DD" for a plain Date — local getters only, same reasoning as toLocalInputValue
 *  above: never toISOString, which would re-express the date in UTC. */
export const dayKey = (d: Date): string => `${d.getFullYear()}-${pad2(d.getMonth() + 1)}-${pad2(d.getDate())}`;

/** The exact "YYYY-MM-DDTHH:mm" shape formData.scheduledAt holds everywhere else. */
export const toScheduledAtValue = (d: Date): string => `${dayKey(d)}T${pad2(d.getHours())}:${pad2(d.getMinutes())}`;

export const isWeekendDay = (d: Date): boolean => d.getDay() === 0 || d.getDay() === 6;

const BUSINESS_START_MINUTES = 8 * 60;
const BUSINESS_END_MINUTES = 18 * 60;
const SLOT_STEP_MINUTES = 30;

/** Every slot start time (as "HH:mm") inside business hours whose END also fits inside them —
 *  a 60-minute interview can't start at 17:30 if the day ends at 18:00. */
export const businessHourSlots = (durationMinutes: number): string[] => {
  const slots: string[] = [];
  for (let m = BUSINESS_START_MINUTES; m + durationMinutes <= BUSINESS_END_MINUTES; m += SLOT_STEP_MINUTES) {
    slots.push(`${pad2(Math.floor(m / 60))}:${pad2(m % 60)}`);
  }
  return slots;
};

export interface BusyRange { start: Date; end: Date }

export const rangesOverlap = (aStart: Date, aEnd: Date, bStart: Date, bEnd: Date): boolean =>
  aStart < bEnd && bStart < aEnd;

export const isSlotFreeOfBusy = (slotStart: Date, slotEnd: Date, busy: BusyRange[]): boolean =>
  busy.every((b) => !rangesOverlap(slotStart, slotEnd, b.start, b.end));

/** Interview.scheduledAt is the same naive local-time string as formData.scheduledAt (see the
 *  comment above toLocalInputValue) — parsed the same way, never through toISOString. */
export const toBusyRange = (interview: { scheduledAt: string; durationMinutes: number }): BusyRange => {
  const start = new Date(interview.scheduledAt);
  return { start, end: new Date(start.getTime() + interview.durationMinutes * 60000) };
};

export const shiftMonth = (m: { year: number; month: number }, delta: number): { year: number; month: number } => {
  const zeroBased = m.month - 1 + delta;
  return { year: m.year + Math.floor(zeroBased / 12), month: ((zeroBased % 12) + 12) % 12 + 1 };
};

const inputClass = (hasError?: boolean) =>
  `w-full p-3 border rounded-[2px] bg-card text-foreground focus:ring-2 focus:ring-ring/40 focus:border-ring focus:outline-none ${hasError ? 'border-destructive' : 'border-border'}`;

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
  questionSetId: '',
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
  const [genericQuestionSets, setGenericQuestionSets] = useState<InterviewQuestionSet[]>([]);
  const [requisitionQuestionSets, setRequisitionQuestionSets] = useState<InterviewQuestionSet[]>([]);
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
  const [loading, setLoading] = useState(false);
  const [errors, setErrors] = useState<Record<string, string>>({});
  // Which month the Schedule step's calendar is showing, and which day within it is selected —
  // defaults to whatever formData.scheduledAt already holds (editing an existing interview), or
  // today, so the calendar never opens on a blank month with nothing selected.
  const [calendarMonth, setCalendarMonth] = useState(() => {
    const base = formData.scheduledAt ? new Date(formData.scheduledAt) : new Date();
    return { year: base.getFullYear(), month: base.getMonth() + 1 };
  });
  const [selectedDay, setSelectedDay] = useState<string | null>(() =>
    formData.scheduledAt ? dayKey(new Date(formData.scheduledAt)) : null,
  );
  // One entry per panelist, each the set of their SCHEDULED/RESCHEDULED interviews for
  // calendarMonth — fetched once per month per panelist, not once per candidate slot.
  const [monthBusyByInterviewer, setMonthBusyByInterviewer] = useState<Record<string, BusyRange[]>>({});
  const [calendarLoading, setCalendarLoading] = useState(false);
  // The generated title ("Round – Job Title") is right often enough that showing it as an
  // editable text field by default invited people to retype what was already correct. It now
  // reads as plain text until this is true, so editing is a deliberate choice, not a field you
  // tab past out of habit.
  const [editingTitle, setEditingTitle] = useState(false);
  // Candidate step: pick the requisition first, then who's shortlisted on it — or fall back to
  // searching by name directly, for whoever already knows exactly who they're scheduling.
  const [candidateSearchMode, setCandidateSearchMode] = useState<'requisition' | 'name'>('requisition');
  const [selectedRequisitionId, setSelectedRequisitionId] = useState<string | null>(null);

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

  const requisitionGroups: RequisitionGroup[] = useMemo(
    () => groupApplicationsByRequisition(applications),
    [applications],
  );

  useEffect(() => {
    if (selectedRequisitionId === null && requisitionGroups.length > 0) {
      setSelectedRequisitionId(requisitionGroups[0].requisitionId);
    }
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [requisitionGroups]);

  const selectedApplication = useMemo(
    () => applications.find((app) => app.id === formData.applicationId),
    [applications, formData.applicationId],
  );

  // Sets scoped to this candidate's own requisition, alongside the generic ones loaded on mount —
  // a requisition-specific set is exactly the kind of thing more will be added as (Arthur, 24 Dec).
  useEffect(() => {
    const requisitionId = selectedApplication?.requisitionId;
    if (!requisitionId) {
      setRequisitionQuestionSets([]);
      return;
    }
    let cancelled = false;
    interviewQuestionBankService.getSetsForRequisition(requisitionId).then((sets) => {
      if (!cancelled) setRequisitionQuestionSets(sets);
    });
    return () => { cancelled = true; };
  }, [selectedApplication?.requisitionId]);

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
          questionSetId: data.questionSetId || '',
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

  const loadQuestionSets = useCallback(async () => {
    setGenericQuestionSets(await interviewQuestionBankService.getGenericSets());
  }, []);

  useEffect(() => {
    void loadApplications();
    void loadInterviewers();
    void loadQuestionSets();
    if (interviewId) {
      void loadInterview();
    } else {
      void loadPrefilledApplication();
    }
  }, [interviewId, loadApplications, loadInterview, loadInterviewers, loadQuestionSets, loadPrefilledApplication]);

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

  // Register #106: generation lives in the Setup step now, beside the Question Set picker it
  // already has — so applying writes straight into whichever set is selected there, with no
  // second "Add to question set" dropdown of its own. A brand-new set is scoped to this
  // candidate's own requisition when there is one, same as the "For this requisition" group the
  // picker already offers, since that is the context AI generation runs in here.
  const [newAiQuestionSetTitle, setNewAiQuestionSetTitle] = useState('');
  const handleApplyAiQuestions = useCallback(async (questions: GeneratedQuestion[]) => {
    let targetSetId = formData.questionSetId;
    if (!targetSetId) {
      if (!newAiQuestionSetTitle.trim()) {
        toast('Name a question set (or pick an existing one above) before applying', 'error');
        return;
      }
      if (!user?.id) return;
      const requisitionId = selectedApplication?.requisitionId ?? undefined;
      const created = await interviewQuestionBankService.createSet(newAiQuestionSetTitle.trim(), user.id, requisitionId);
      if (!created) {
        toast('Could not create the question set', 'error');
        return;
      }
      targetSetId = created.id;
      if (requisitionId) {
        setRequisitionQuestionSets((prev) => [...prev, created]);
      } else {
        setGenericQuestionSets((prev) => [...prev, created]);
      }
      setNewAiQuestionSetTitle('');
      setFormData((prev) => ({ ...prev, questionSetId: created.id }));
    }
    const ok = await interviewQuestionBankService.importFromAi(targetSetId, questions);
    if (ok) {
      toast(`Added ${questions.length} question(s) to the question set`, 'success');
      void loadQuestionSets();
    } else {
      toast('Could not add the generated questions to the question set', 'error');
    }
  }, [formData.questionSetId, newAiQuestionSetTitle, user?.id, selectedApplication?.requisitionId, toast, loadQuestionSets]);

  // One GET per panelist for the whole displayed month (see InterviewController#calendar) —
  // every slot's availability and every calendar day's dot are then derived client-side with
  // no further requests as the user clicks between days.
  useEffect(() => {
    if (formData.interviewerIds.length === 0) {
      setMonthBusyByInterviewer({});
      return;
    }
    let cancelled = false;
    setCalendarLoading(true);
    (async () => {
      const entries = await Promise.all(
        formData.interviewerIds.map(async (id) => {
          const response = await apiFetch(
            `/api/interviews/calendar/${id}?year=${calendarMonth.year}&month=${calendarMonth.month}`,
          );
          if (!response.ok) return [id, []] as const;
          const monthInterviews = await response.json() as {
            id?: string;
            scheduledAt: string;
            durationMinutes: number;
            status: string;
          }[];
          const busy = monthInterviews
            .filter((iv) =>
              (iv.status === 'SCHEDULED' || iv.status === 'RESCHEDULED')
              // Editing an interview shouldn't show its own current slot as a conflict with
              // itself — Interview.id is a UUID string on the backend despite interviewId
              // being typed number on this prop; compare as strings, not Number(...).
              && String(iv.id) !== String(interviewId),
            )
            .map(toBusyRange);
          return [id, busy] as const;
        }),
      );
      if (cancelled) return;
      setMonthBusyByInterviewer(Object.fromEntries(entries));
      setCalendarLoading(false);
    })();
    return () => { cancelled = true; };
  }, [formData.interviewerIds, calendarMonth.year, calendarMonth.month, interviewId]);

  const handleSlotSelect = (day: string, time: string) => {
    handleInputChange('scheduledAt', `${day}T${time}`);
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
        // null here means "leave it alone" on update (see the field's own doc comment) and is a
        // normal, valid "none yet" on create — never an explicit detach either way.
        questionSetId: formData.questionSetId || null,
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

  const renderCandidateStep = () => {
    const selectedGroup = requisitionGroups.find((g) => g.requisitionId === selectedRequisitionId);

    return (
    <div>
      <h3 className="text-sm font-bold text-foreground mb-1">Select Candidate</h3>
      <p className="text-xs text-muted-foreground mb-5">
        Pick the requisition, then the candidate from its shortlist — or search by name directly.
      </p>

      <div className="mb-4 inline-flex rounded-full border border-border p-0.5">
        <button
          type="button"
          onClick={() => setCandidateSearchMode('requisition')}
          className={`rounded-full px-4 py-1.5 text-xs font-semibold transition-colors ${
            candidateSearchMode === 'requisition' ? 'bg-primary text-white' : 'text-muted-foreground hover:bg-accent'
          }`}
        >
          By requisition
        </button>
        <button
          type="button"
          onClick={() => setCandidateSearchMode('name')}
          className={`rounded-full px-4 py-1.5 text-xs font-semibold transition-colors ${
            candidateSearchMode === 'name' ? 'bg-primary text-white' : 'text-muted-foreground hover:bg-accent'
          }`}
        >
          By candidate name
        </button>
      </div>

      {candidateSearchMode === 'name' && (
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
      )}

      {candidateSearchMode === 'requisition' && (
        requisitionGroups.length === 0 ? (
          <p className="text-sm text-muted-foreground">
            {applicationsLoading
              ? 'Loading requisitions…'
              : <>No requisition has a shortlisted candidate right now — try <button type="button" onClick={() => setCandidateSearchMode('name')} className="font-semibold text-primary hover:underline">searching by name</button> instead.</>}
          </p>
        ) : (
          <>
            <div className="mb-4 grid grid-cols-1 gap-2 sm:grid-cols-2 lg:grid-cols-3">
              {requisitionGroups.map((group) => (
                <button
                  key={group.requisitionId}
                  type="button"
                  onClick={() => setSelectedRequisitionId(group.requisitionId)}
                  className={`rounded-control border p-3 text-left transition-colors ${
                    group.requisitionId === selectedRequisitionId
                      ? 'border-primary shadow-[0_0_0_3px_rgba(5,82,126,0.14)]'
                      : 'border-border hover:border-ring'
                  }`}
                >
                  <div className="text-sm font-bold text-foreground">{group.jobTitle}</div>
                  {group.department && <div className="text-xs text-muted-foreground">{group.department}</div>}
                  <span className="mt-1.5 inline-block rounded-full border border-border bg-muted/50 px-2 py-0.5 text-[10px] font-semibold text-muted-foreground">
                    {group.applications.length} shortlisted
                  </span>
                </button>
              ))}
            </div>

            {selectedGroup && (
              <div className="rounded-control border border-border overflow-hidden">
                {selectedGroup.applications.map((app) => (
                  <button
                    key={app.id}
                    type="button"
                    onClick={() => handleInputChange('applicationId', app.id)}
                    className={`flex w-full items-center gap-3 border-b border-border px-4 py-3 text-left last:border-b-0 ${
                      formData.applicationId === app.id ? 'bg-emerald-50 dark:bg-emerald-900/20' : 'hover:bg-accent'
                    }`}
                  >
                    <div className="flex h-8 w-8 shrink-0 items-center justify-center rounded-full bg-primary text-xs font-bold text-white">
                      {(app.applicantName || '?').split(' ').map((w) => w[0]).join('').slice(0, 2).toUpperCase()}
                    </div>
                    <span className="min-w-0 flex-1">
                      <span className="block truncate text-sm font-semibold text-foreground">{app.applicantName || 'Unknown'}</span>
                    </span>
                    <span
                      className={`h-4 w-4 shrink-0 rounded-full border-2 ${
                        formData.applicationId === app.id ? 'border-primary bg-primary' : 'border-border'
                      }`}
                    />
                  </button>
                ))}
              </div>
            )}
          </>
        )
      )}

      <div className="mt-4 p-3 bg-blue-50 dark:bg-blue-900/20 border border-blue-200 dark:border-blue-800 rounded-[2px] text-xs text-blue-700 dark:text-blue-300">
        Only candidates who haven&apos;t yet moved past the interview stage are shown.
      </div>
    </div>
    );
  };

  const renderSetupStep = () => (
    <div>
      <h3 className="text-sm font-bold text-foreground mb-1">Interview Setup</h3>
      <p className="text-xs text-muted-foreground mb-5">Configure the interview round, type, and panel.</p>

      <div className="overflow-x-auto">
        <p className="whitespace-nowrap text-lg font-bold leading-relaxed text-foreground">
          Schedule a{' '}
          <select
            aria-label="Interview Round"
            value={formData.round}
            onChange={(e) => handleInputChange('round', e.target.value)}
            className="cursor-pointer appearance-none border-0 border-b-2 border-dashed border-border bg-transparent pr-1 font-extrabold text-primary focus:border-ring focus:outline-none"
          >
            {INTERVIEW_ROUNDS.map((r) => (
              <option key={r.value} value={r.value}>{r.label}</option>
            ))}
          </select>{' '}
          <select
            aria-label="Interview Type"
            value={formData.type}
            onChange={(e) => handleInputChange('type', e.target.value)}
            className="cursor-pointer appearance-none border-0 border-b-2 border-dashed border-border bg-transparent pr-1 font-extrabold text-primary focus:border-ring focus:outline-none"
          >
            {INTERVIEW_TYPES.map((t) => (
              <option key={t.value} value={t.value}>{t.label}</option>
            ))}
          </select>{' '}
          interview.
        </p>
      </div>

      <div className="mt-5 mb-5 flex items-center gap-3 rounded-control border border-border bg-muted/50 p-3">
        {editingTitle ? (
          <input
            type="text"
            autoFocus
            value={formData.title}
            onChange={(e) => handleInputChange('title', e.target.value)}
            onBlur={() => setEditingTitle(false)}
            className={`${inputClass()} flex-1`}
          />
        ) : (
          <span className="flex-1 text-sm font-semibold text-foreground">{formData.title || '—'}</span>
        )}
        <button
          type="button"
          onClick={() => setEditingTitle((v) => !v)}
          className="shrink-0 text-xs font-semibold text-primary hover:underline"
        >
          {editingTitle ? 'Done' : 'Edit title'}
        </button>
      </div>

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

      {/* Picked here rather than left for whoever opens the interview to score it later — that
          path (InterviewScoreCapture) only ever offered the generic sets with no requisition
          context, and left anyone without ADMIN/HR_MANAGER/RECRUITER stuck unable to assign one
          at all. Optional: an empty selection here leaves the interview exactly as unassigned as
          it already was (or, when editing, leaves whatever's currently assigned untouched — the
          same "null means don't touch it" semantics updateInterview's own questionSetId handling
          already uses), never an explicit detach. */}
      <div className="mt-5">
        <label className={labelClass}>
          Question Set <span className="font-normal normal-case text-muted-foreground">(optional)</span>
        </label>
        <select
          aria-label="Question Set"
          value={formData.questionSetId}
          onChange={(e) => handleInputChange('questionSetId', e.target.value)}
          className={inputClass()}
        >
          <option value="">— Not set yet —</option>
          {requisitionQuestionSets.length > 0 && (
            <optgroup label="For this requisition">
              {requisitionQuestionSets.map((set) => (
                <option key={set.id} value={set.id}>{set.title}</option>
              ))}
            </optgroup>
          )}
          {genericQuestionSets.length > 0 && (
            <optgroup label="Generic">
              {genericQuestionSets.map((set) => (
                <option key={set.id} value={set.id}>{set.title}</option>
              ))}
            </optgroup>
          )}
        </select>
      </div>

      {/* Register #106: used to live at the bottom of the whole Interviews list, generating into a
          set picked from its own disconnected dropdown — no relation to anything on that page.
          Here it writes straight into whichever set the picker above already has selected, with
          Job Title pre-filled from the candidate just chosen in step one, and Interview Type
          defaulted from the round/type chosen above when that maps onto one of its own categories
          (Phone/Video/In-Person have no such mapping, so it is left at its own default then). */}
      <div className="mt-5">
        <AiAssistPanel
          title="Generate questions with AI"
          feature="AI_INTERVIEW_QUESTIONS"
          description="Generate role-specific interview questions, added straight into the question set above"
        >
          {!formData.questionSetId && (
            <input
              type="text"
              value={newAiQuestionSetTitle}
              onChange={(e) => setNewAiQuestionSetTitle(e.target.value)}
              placeholder="Name a new question set to generate into"
              className={`${inputClass()} mb-3`}
            />
          )}
          <AiInterviewQuestionGenerator
            jobTitle={selectedApplication?.jobTitle}
            initialInterviewType={
              AI_INTERVIEW_TYPE_OVERLAP.has(formData.type) ? (formData.type as AiInterviewType) : undefined
            }
            onApply={handleApplyAiQuestions}
          />
        </AiAssistPanel>
      </div>
    </div>
  );

  const renderScheduleStep = () => {
    const monthDate = new Date(calendarMonth.year, calendarMonth.month - 1, 1);
    const monthLabel = monthDate.toLocaleDateString('en-ZA', { month: 'long', year: 'numeric' });
    const daysInMonth = new Date(calendarMonth.year, calendarMonth.month, 0).getDate();
    const firstWeekdayOffset = (monthDate.getDay() + 6) % 7; // Monday-first grid: Mon=0..Sun=6
    const todayKey = dayKey(new Date());
    const nowFloor = minScheduledAt();
    const slots = businessHourSlots(formData.durationMinutes);
    const busyLists = Object.values(monthBusyByInterviewer);

    const dayIsSelectable = (d: number) => {
      const date = new Date(calendarMonth.year, calendarMonth.month - 1, d);
      return !isWeekendDay(date) && dayKey(date) >= todayKey;
    };

    const dayHasFreeSlot = (d: number) => {
      if (!dayIsSelectable(d)) return false;
      const key = dayKey(new Date(calendarMonth.year, calendarMonth.month - 1, d));
      return slots.some((time) => {
        if (`${key}T${time}` < nowFloor) return false;
        const [h, m] = time.split(':').map(Number);
        const slotStart = new Date(calendarMonth.year, calendarMonth.month - 1, d, h, m);
        const slotEnd = new Date(slotStart.getTime() + formData.durationMinutes * 60000);
        return busyLists.every((busy) => isSlotFreeOfBusy(slotStart, slotEnd, busy));
      });
    };

    const [selYear, selMonth, selDate] = selectedDay ? selectedDay.split('-').map(Number) : [];
    const selectedDayLabel = selectedDay
      ? new Date(selYear, selMonth - 1, selDate).toLocaleDateString('en-ZA', { weekday: 'long', day: 'numeric', month: 'long' })
      : null;

    const slotRows = selectedDay
      ? slots.map((time) => {
          const value = `${selectedDay}T${time}`;
          const [h, m] = time.split(':').map(Number);
          const slotStart = new Date(selYear, selMonth - 1, selDate, h, m);
          const slotEnd = new Date(slotStart.getTime() + formData.durationMinutes * 60000);
          const tooSoon = value < nowFloor;
          const perPanelist = formData.interviewerIds.map((id) => ({
            id,
            free: isSlotFreeOfBusy(slotStart, slotEnd, monthBusyByInterviewer[id] ?? []),
          }));
          return { time, value, tooSoon, perPanelist, allFree: !tooSoon && perPanelist.every((p) => p.free) };
        })
      : [];

    const scheduleError = getScheduleError();

    return (
    <div>
      <h3 className="text-sm font-bold text-foreground mb-1">Date and Time</h3>
      <p className="text-xs text-muted-foreground mb-5">Choose when the interview will take place. Availability is checked automatically.</p>

      <div className="grid grid-cols-1 gap-6 md:grid-cols-[17rem,1fr]">
        <div>
          <label className={labelClass}>Date</label>
          <div className="overflow-hidden rounded-control border border-border">
            <div className="flex items-center justify-between border-b border-border bg-muted/50 px-3 py-2.5">
              <button
                type="button"
                aria-label="Previous month"
                onClick={() => setCalendarMonth((m) => shiftMonth(m, -1))}
                className="h-6 w-6 rounded-control border border-border text-xs text-muted-foreground hover:bg-accent"
              >
                ‹
              </button>
              <span className="text-sm font-bold text-foreground">{monthLabel}</span>
              <button
                type="button"
                aria-label="Next month"
                onClick={() => setCalendarMonth((m) => shiftMonth(m, 1))}
                className="h-6 w-6 rounded-control border border-border text-xs text-muted-foreground hover:bg-accent"
              >
                ›
              </button>
            </div>
            <div className="grid grid-cols-7 px-2 pt-2">
              {['M', 'T', 'W', 'T', 'F', 'S', 'S'].map((d, i) => (
                <span key={i} className="text-center text-[10px] font-bold uppercase text-muted-foreground">{d}</span>
              ))}
            </div>
            <div className="grid grid-cols-7 gap-1 p-2">
              {Array.from({ length: firstWeekdayOffset }).map((_, i) => <div key={`blank-${i}`} />)}
              {Array.from({ length: daysInMonth }, (_, i) => i + 1).map((d) => {
                const selectable = dayIsSelectable(d);
                const key = dayKey(new Date(calendarMonth.year, calendarMonth.month - 1, d));
                const isSelected = selectedDay === key;
                return (
                  <button
                    key={d}
                    type="button"
                    disabled={!selectable}
                    onClick={() => setSelectedDay(key)}
                    className={`flex aspect-square flex-col items-center justify-center gap-0.5 rounded-control text-xs font-semibold ${
                      !selectable
                        ? 'cursor-not-allowed text-muted-foreground/40'
                        : isSelected
                          ? 'bg-primary text-white'
                          : 'text-foreground hover:bg-accent'
                    }`}
                  >
                    {d}
                    {selectable && dayHasFreeSlot(d) && (
                      <span className={`h-1 w-1 rounded-full ${isSelected ? 'bg-white' : 'bg-emerald-500'}`} />
                    )}
                  </button>
                );
              })}
            </div>
          </div>

          <label className={`${labelClass} mt-4 block`}>Duration</label>
          <div className="inline-flex overflow-hidden rounded-control border border-border">
            {[15, 30, 45, 60, 90].map((mins, i) => (
              <button
                key={mins}
                type="button"
                onClick={() => handleInputChange('durationMinutes', mins)}
                className={`px-3 py-2 text-xs font-semibold ${i > 0 ? 'border-l border-border' : ''} ${
                  formData.durationMinutes === mins ? 'bg-primary text-white' : 'bg-card text-muted-foreground hover:bg-accent'
                }`}
              >
                {mins}m
              </button>
            ))}
          </div>
        </div>

        <div>
          {selectedDay ? (
            <>
              <div className="mb-2 flex items-baseline justify-between">
                <span className="text-sm font-bold text-foreground">{selectedDayLabel}</span>
                {calendarLoading && <span className="text-xs text-primary">Checking availability…</span>}
              </div>
              <div className="max-h-80 overflow-y-auto rounded-control border border-border">
                {slotRows.map((row) => (
                  <button
                    key={row.time}
                    type="button"
                    disabled={!row.allFree}
                    onClick={() => handleSlotSelect(selectedDay, row.time)}
                    className={`flex w-full items-center justify-between border-b border-border px-3.5 py-2.5 text-left last:border-b-0 ${
                      !row.allFree
                        ? 'cursor-not-allowed bg-muted/50'
                        : formData.scheduledAt === row.value
                          ? 'bg-emerald-50 dark:bg-emerald-900/20'
                          : 'hover:bg-accent'
                    }`}
                  >
                    <span className={`text-sm font-semibold tabular-nums ${!row.allFree ? 'text-muted-foreground' : 'text-foreground'}`}>
                      {row.time}
                    </span>
                    <span className="flex items-center gap-1.5">
                      {row.perPanelist.map((p) => {
                        const panelistLabel = interviewerOptions.find((o) => o.value === p.id)?.label || '?';
                        return (
                          <span
                            key={p.id}
                            title={panelistLabel}
                            className={`flex h-5 w-5 items-center justify-center rounded-full text-[9px] font-bold text-white ${p.free ? 'bg-teal-600' : 'bg-red-500'}`}
                          >
                            {panelistLabel.split(' ').map((w) => w[0]).join('').slice(0, 2).toUpperCase()}
                          </span>
                        );
                      })}
                      {!row.allFree && (
                        <span className="text-[10px] font-semibold text-red-500">
                          {row.tooSoon && row.perPanelist.every((p) => p.free) ? 'Too soon' : 'Conflict'}
                        </span>
                      )}
                    </span>
                  </button>
                ))}
              </div>
            </>
          ) : (
            <p className="text-sm text-muted-foreground">Pick a day on the calendar to see available times.</p>
          )}
          {scheduleError && <p className="mt-2 text-xs text-red-500">{scheduleError}</p>}
        </div>
      </div>
    </div>
    );
  };

  const renderDetailsStep = () => {
    const roundLabel = INTERVIEW_ROUNDS.find((r) => r.value === formData.round)?.label || formData.round;
    const typeLabel = INTERVIEW_TYPES.find((t) => t.value === formData.type)?.label || formData.type;
    const candidateFirstName = (selectedApplication?.applicantName || 'the candidate').split(' ')[0];

    const previewChannel =
      formData.type === 'VIDEO' ? { icon: '🔗', label: 'Join link', value: formData.meetingLink } :
      formData.type === 'PHONE' ? { icon: '📞', label: 'Phone number', value: formData.phoneNumber } :
      { icon: '📍', label: 'Location', value: [formData.location, formData.meetingRoom].filter(Boolean).join(' · ') };

    return (
    <div>
      <h3 className="text-sm font-bold text-foreground mb-1">Interview Details</h3>
      <p className="text-xs text-muted-foreground mb-5">Add location, agenda, and candidate instructions.</p>

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-[1.2fr,1fr] lg:items-start">
      <div>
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

      {/* The organiser used to fill in a meeting link and instructions without ever seeing what
          the candidate actually receives. This mirrors it live, from the same form state —
          nothing here is sent anywhere, it only reads formData back. */}
      <div className="rounded-card border border-border overflow-hidden lg:sticky lg:top-4">
        <div className="border-b border-border bg-muted/50 px-4 py-3">
          <div className="text-[10px] font-semibold uppercase tracking-[0.05em] text-muted-foreground">
            What {candidateFirstName} will see
          </div>
          <div className="mt-0.5 text-sm font-bold text-foreground">{typeLabel} invitation</div>
        </div>
        <div className="space-y-3 px-4 py-4 text-sm">
          <div className="flex items-start gap-2.5">
            <span className="shrink-0">📅</span>
            <div className="min-w-0">
              <div className="font-semibold text-foreground">
                {formData.scheduledAt ? new Date(formData.scheduledAt).toLocaleString() : 'Date & time not set yet'}
              </div>
              <div className="text-xs text-muted-foreground">{roundLabel} — {selectedApplication?.jobTitle || 'this role'}</div>
            </div>
          </div>
          <div className="flex items-start gap-2.5">
            <span className="shrink-0">{previewChannel.icon}</span>
            <div className="min-w-0">
              <div className="break-words font-semibold text-foreground">{previewChannel.value || '—'}</div>
              <div className="text-xs text-muted-foreground">{previewChannel.label}</div>
            </div>
          </div>
          {formData.instructions && (
            <>
              <div className="border-t border-border" />
              <div
                className="prose prose-sm max-w-none text-sm text-muted-foreground"
                dangerouslySetInnerHTML={{ __html: sanitizeHtmlForRender(wrapLegacyPlainText(formData.instructions)) }}
              />
            </>
          )}
        </div>
      </div>
      </div>
    </div>
    );
  };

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

    const factRows: { label: string; value: string }[] = [
      {
        label: 'Date & Time',
        value: formData.scheduledAt
          ? `${new Date(formData.scheduledAt).toLocaleString()} (${formData.durationMinutes} min)`
          : '—',
      },
      { label: 'Interviewers', value: interviewerNames || '—' },
      { label: locationLabel, value: locationDisplay || '—' },
    ];

    return (
      <div>
        <h3 className="text-sm font-bold text-foreground mb-1">Review Interview</h3>
        <p className="text-xs text-muted-foreground mb-5">Confirm all details before scheduling.</p>

        {errors.general && (
          <div className="mb-4 p-3 bg-red-50 dark:bg-red-900/20 border border-red-200 dark:border-red-800 rounded-[2px] text-xs text-red-700 dark:text-red-300">
            {errors.general}
          </div>
        )}

        {/* One continuous document rather than a grid of identical boxes — reads top to bottom
            like the confirmation it actually is. */}
        <div className="rounded-card border border-border overflow-hidden">
          <div className="border-b border-dashed border-border bg-muted/50 px-6 py-5">
            <div className="mb-1.5 text-[10px] font-semibold uppercase tracking-[0.06em] text-muted-foreground">
              Interview confirmation
            </div>
            <div className="text-lg font-extrabold text-foreground">
              {selectedApplication?.applicantName || 'Candidate'}
              {selectedApplication?.jobTitle ? ` — ${selectedApplication.jobTitle}` : ''}
            </div>
            <div className="mt-0.5 text-sm text-muted-foreground">
              {roundLabel} · {typeLabel}
            </div>
          </div>

          <div className="px-6 py-5">
            {factRows.map((row) => (
              <div
                key={row.label}
                className="flex items-start justify-between gap-4 border-b border-border py-2.5 text-sm last:border-b-0"
              >
                <span className="font-medium text-muted-foreground">{row.label}</span>
                <span className="text-right font-semibold text-foreground break-words">{row.value}</span>
              </div>
            ))}

            {formData.agenda && (
              <div className="mt-5 border-t border-dashed border-border pt-4">
                <div className="mb-2 text-[11px] font-semibold uppercase tracking-[0.05em] text-muted-foreground">
                  Agenda
                </div>
                <div
                  className="prose prose-sm max-w-none text-sm text-foreground"
                  dangerouslySetInnerHTML={{ __html: sanitizeHtmlForRender(wrapLegacyPlainText(formData.agenda)) }}
                />
              </div>
            )}

            {formData.instructions && (
              <div className="mt-5 border-t border-dashed border-border pt-4">
                <div className="mb-2 text-[11px] font-semibold uppercase tracking-[0.05em] text-muted-foreground">
                  Candidate Instructions
                </div>
                <div
                  className="prose prose-sm max-w-none text-sm text-foreground"
                  dangerouslySetInnerHTML={{ __html: sanitizeHtmlForRender(wrapLegacyPlainText(formData.instructions)) }}
                />
              </div>
            )}
          </div>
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
