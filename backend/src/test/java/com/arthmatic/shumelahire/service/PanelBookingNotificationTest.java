package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewPanelMember;
import com.arthmatic.shumelahire.entity.InterviewStatus;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewFeedbackDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;

import org.junit.jupiter.api.BeforeEach;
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

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The panel hears when the booking they have to attend changes.
 *
 * <p>Every interview notification wrote to the candidate and nobody else, so a panel whose
 * interview moved found out by turning up at the old time. Postponing was worse: it notified
 * nobody at all, candidate included.
 *
 * <p>The panel is the primary interviewer plus the roster, the same set that is chased for a
 * write-up — so a panelist who is not named lead is included, which is the normal shape of a panel.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class PanelBookingNotificationTest {

    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private InterviewFeedbackDataRepository interviewFeedbackRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private InterviewPanelService interviewPanelService;

    @InjectMocks private InterviewService service;

    private static final String LEAD = "lead-1";
    private static final String PANELIST = "panelist-2";

    private static LocalDateTime businessHours(int daysOut) {
        LocalDateTime when = LocalDateTime.now().plusDays(daysOut).withHour(10).withMinute(0).withSecond(0).withNano(0);
        while (when.getDayOfWeek() == DayOfWeek.SATURDAY || when.getDayOfWeek() == DayOfWeek.SUNDAY) {
            when = when.plusDays(1);
        }
        return when;
    }

    @BeforeEach
    void setUp() {
        Applicant applicant = new Applicant();
        applicant.setId("applicant-1");
        Application application = new Application();
        application.setId("app-1");
        application.setApplicant(applicant);
        application.setJobTitle("Senior Backend Engineer");

        Interview interview = new Interview();
        interview.setId("interview-1");
        interview.setTitle("Technical Interview");
        interview.setStatus(InterviewStatus.SCHEDULED);
        interview.setScheduledAt(businessHours(3));
        interview.setInterviewerId(LEAD);
        interview.setRescheduleCount(0);
        interview.setApplication(application);

        InterviewPanelMember seat = new InterviewPanelMember();
        seat.setInterviewId("interview-1");
        seat.setUserId(PANELIST);

        when(interviewRepository.findByIdWithDetails("interview-1")).thenReturn(Optional.of(interview));
        when(interviewRepository.save(any(Interview.class))).thenAnswer(i -> i.getArgument(0));
        when(interviewPanelService.getPanelForInterview("interview-1")).thenReturn(List.of(seat));
    }

    @SuppressWarnings("unchecked")
    private Set<String> notifiedPanel(NotificationType expectedType) {
        ArgumentCaptor<Set<String>> captor = ArgumentCaptor.forClass(Set.class);
        verify(notificationService).notifyPanelOfBookingChange(
                any(Interview.class), captor.capture(), anyString(), anyString(), eq(expectedType));
        return captor.getValue();
    }

    @Test
    @DisplayName("Moving an interview tells the lead and the roster, not just the candidate")
    void reschedulingReachesThePanel() {
        service.rescheduleInterview("interview-1", businessHours(6), "Clash", "coordinator-1");

        assertTrue(notifiedPanel(NotificationType.INTERVIEW_RESCHEDULED).containsAll(Set.of(LEAD, PANELIST)));
        verify(notificationService).notifyInterviewRescheduled(any(Interview.class));
    }

    @Test
    @DisplayName("Cancelling tells the panel not to attend")
    void cancellingReachesThePanel() {
        service.cancelInterview("interview-1", "Role withdrawn", "coordinator-1");

        assertTrue(notifiedPanel(NotificationType.INTERVIEW_CANCELLED).containsAll(Set.of(LEAD, PANELIST)));
    }

    @Test
    @DisplayName("Postponing now tells the candidate and the panel, where it told nobody")
    void postponingReachesBothSides() {
        service.postponeInterview("interview-1", "Panel unavailable", "coordinator-1");

        assertTrue(notifiedPanel(NotificationType.INTERVIEW_POSTPONED).containsAll(Set.of(LEAD, PANELIST)));
        verify(notificationService).notifyInterviewPostponed(any(Interview.class), eq("Panel unavailable"));
    }
}
