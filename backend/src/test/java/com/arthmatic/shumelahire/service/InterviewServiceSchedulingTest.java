package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewFeedbackDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Register #58-adjacent: scheduling used to check only 4 terminal-ish statuses
 * ({@code canScheduleInterviewForApplication}), so an interview could still be booked while the
 * application was already sitting at Offer stage — the exact example that drove this guard.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewServiceSchedulingTest {

    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private InterviewFeedbackDataRepository interviewFeedbackRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private ApplicationLifecycleGuard applicationLifecycleGuard;

    @InjectMocks
    private InterviewService service;

    private Application application;
    private Interview interview;

    @BeforeEach
    void setUp() {
        application = new Application();
        application.setId("app-1");
        application.setPipelineStage(PipelineStage.OFFER_PREPARATION);

        interview = new Interview();
        interview.setApplication(application);

        when(applicationRepository.findById("app-1")).thenReturn(Optional.of(application));
    }

    @Test
    @DisplayName("Scheduling consults the guard with the actual stage range before touching scheduling details")
    void consultsGuardBeforeSchedulingLogic() {
        doThrow(new IllegalStateException("Cannot schedule an interview while the application is at Offer Preparation."))
                .when(applicationLifecycleGuard)
                .requireStageWithin(eq(application), eq(PipelineStage.APPLICATION_RECEIVED),
                        eq(PipelineStage.FINAL_INTERVIEW), eq("schedule an interview"));

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> service.createInterview(interview, "recruiter-1"));

        assertTrue(ex.getMessage().contains("Offer"));
        verify(interviewRepository, never()).save(any(Interview.class));
    }

    @Test
    @DisplayName("An unknown application is still rejected before the guard is ever consulted")
    void unknownApplicationNeverReachesGuard() {
        when(applicationRepository.findById("app-1")).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.createInterview(interview, "recruiter-1"));

        verifyNoInteractions(applicationLifecycleGuard);
    }
}
