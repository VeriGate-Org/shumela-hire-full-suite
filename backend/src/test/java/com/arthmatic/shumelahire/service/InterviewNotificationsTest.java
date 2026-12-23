package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewFeedback;
import com.arthmatic.shumelahire.entity.InterviewPanelMember;
import com.arthmatic.shumelahire.entity.InterviewPanelRole;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewFeedbackDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #90 (end-to-end review, not a build task): gaps found by reading every caller of the
 * notification methods involved — none of these had one. {@code notifyInterviewScheduled} existed,
 * with its own {@code NotificationType.INTERVIEW_SCHEDULED}, and nothing in {@code InterviewService}
 * ever called it, so a candidate was told about a reschedule, a cancellation and a completion, but
 * never about the original booking. {@code requestFeedback} ("chase write-ups") notified only
 * {@code interview.getInterviewerId()} — the primary — never the real panel roster (register #90)
 * sitting alongside them. And once it did reach the whole panel, it reached <em>all</em> of it,
 * including anyone who had already written theirs up — {@code Interview.requiresFeedback()} can't
 * tell the difference, because it reads an in-memory {@code feedbacks} list nothing ever populates
 * from storage; the real signal is each panelist's own {@code InterviewFeedback} row.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewNotificationsTest {

    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private InterviewFeedbackDataRepository interviewFeedbackRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;
    @Mock private InterviewPanelService interviewPanelService;

    @InjectMocks
    private InterviewService service;

    private static LocalDateTime nextBusinessHour() {
        LocalDateTime candidate = LocalDateTime.now().plusDays(3).withHour(10).withMinute(0).withSecond(0).withNano(0);
        while (candidate.getDayOfWeek() == DayOfWeek.SATURDAY || candidate.getDayOfWeek() == DayOfWeek.SUNDAY) {
            candidate = candidate.plusDays(1);
        }
        return candidate;
    }

    @Test
    @DisplayName("Booking an interview notifies the candidate, same as reschedule/cancel/completion already do")
    void createInterviewNotifiesCandidateOfTheBooking() {
        Applicant applicant = new Applicant();
        applicant.setId("applicant-1");

        Application application = new Application();
        application.setId("app-1");
        application.setPipelineStage(PipelineStage.INITIAL_SCREENING);
        application.setApplicant(applicant);
        application.setJobTitle("Senior Backend Engineer");

        Interview interview = new Interview();
        interview.setApplication(application);
        interview.setScheduledAt(nextBusinessHour());
        interview.setInterviewerId(null);

        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
        when(interviewRepository.save(any(Interview.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));

        service.createInterview(interview, "recruiter-1");

        ArgumentCaptor<Interview> captor = ArgumentCaptor.forClass(Interview.class);
        verify(notificationService).notifyInterviewScheduled(captor.capture());
        assertEquals("app-1", captor.getValue().getApplication().getId());
    }

    @Test
    @DisplayName("Chasing write-ups reaches the primary interviewer and every real panel roster member")
    void requestFeedbackReachesTheWholePanel() {
        Interview interview = new Interview();
        interview.setId("interview-1");
        interview.setInterviewerId("primary-1");

        InterviewPanelMember panelist = new InterviewPanelMember();
        panelist.setUserId("panelist-2");
        panelist.setRole(InterviewPanelRole.MEMBER);

        when(interviewRepository.findByIdWithDetails("interview-1")).thenReturn(Optional.of(interview));
        when(interviewPanelService.getPanelForInterview("interview-1")).thenReturn(List.of(panelist));

        service.requestFeedback("interview-1");

        ArgumentCaptor<Set<String>> recipients = ArgumentCaptor.forClass(Set.class);
        verify(notificationService).notifyInterviewFeedbackRequested(
                any(Interview.class), recipients.capture());
        assertTrue(recipients.getValue().containsAll(Set.of("primary-1", "panelist-2")));
        assertEquals(2, recipients.getValue().size());
    }

    @Test
    @DisplayName("A panelist who already wrote theirs up is not chased again")
    void requestFeedbackExcludesWhoeverAlreadySubmitted() {
        Interview interview = new Interview();
        interview.setId("interview-1");
        interview.setInterviewerId("primary-1");

        InterviewPanelMember panelist = new InterviewPanelMember();
        panelist.setUserId("panelist-2");
        panelist.setRole(InterviewPanelRole.MEMBER);

        InterviewFeedback alreadyFiled = new InterviewFeedback();
        alreadyFiled.setSubmittedBy("panelist-2");

        when(interviewRepository.findByIdWithDetails("interview-1")).thenReturn(Optional.of(interview));
        when(interviewPanelService.getPanelForInterview("interview-1")).thenReturn(List.of(panelist));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-1"))
                .thenReturn(List.of(alreadyFiled));

        service.requestFeedback("interview-1");

        ArgumentCaptor<Set<String>> recipients = ArgumentCaptor.forClass(Set.class);
        verify(notificationService).notifyInterviewFeedbackRequested(
                any(Interview.class), recipients.capture());
        assertEquals(Set.of("primary-1"), recipients.getValue());
    }

    @Test
    @DisplayName("Once everyone on the panel has written theirs up, chasing is a no-op")
    void requestFeedbackIsNoOpWhenEveryoneHasAlreadySubmitted() {
        Interview interview = new Interview();
        interview.setId("interview-1");
        interview.setInterviewerId("primary-1");

        InterviewFeedback alreadyFiled = new InterviewFeedback();
        alreadyFiled.setSubmittedBy("primary-1");

        when(interviewRepository.findByIdWithDetails("interview-1")).thenReturn(Optional.of(interview));
        when(interviewPanelService.getPanelForInterview("interview-1")).thenReturn(List.of());
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-1"))
                .thenReturn(List.of(alreadyFiled));

        service.requestFeedback("interview-1");

        verify(notificationService, never()).notifyInterviewFeedbackRequested(any(Interview.class), any());
        verify(interviewRepository, never()).save(any(Interview.class));
    }
}
