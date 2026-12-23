package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewFeedback;
import com.arthmatic.shumelahire.entity.InterviewPanelMember;
import com.arthmatic.shumelahire.entity.InterviewPanelRole;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewFeedbackDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Register #90 (end-to-end review): {@code getInterviewById} (and every other reader that goes
 * through {@code hydrateInterviews}) now populates the real feedback and panel data an
 * {@code Interview} needs to answer {@code requiresFeedback()}/{@code getFeedbackCount()}
 * correctly — see {@code InterviewFeedbackCompletionTest} for the entity-level logic this feeds.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewFeedbackHydrationTest {

    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private InterviewFeedbackDataRepository interviewFeedbackRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private InterviewPanelService interviewPanelService;

    @InjectMocks
    private InterviewService service;

    @Test
    @DisplayName("Fetching an interview hydrates it with its real feedback rows and expected panel")
    void getInterviewByIdHydratesFeedbackAndExpectedPanel() {
        Interview interview = new Interview();
        interview.setId("interview-1");
        interview.setInterviewerId("primary-1");

        InterviewPanelMember panelist = new InterviewPanelMember();
        panelist.setUserId("panelist-2");
        panelist.setRole(InterviewPanelRole.MEMBER);

        InterviewFeedback submitted = new InterviewFeedback();
        submitted.setSubmittedBy("primary-1");

        when(interviewRepository.findByIdWithDetails("interview-1")).thenReturn(Optional.of(interview));
        when(interviewPanelService.getPanelForInterview("interview-1")).thenReturn(List.of(panelist));
        when(interviewFeedbackRepository.findByInterviewIdOrderBySubmittedAtDesc("interview-1"))
                .thenReturn(List.of(submitted));

        Interview result = service.getInterviewById("interview-1");

        assertEquals(1, result.getFeedbackCount());
        assertTrue(result.getExpectedPanelistUserIds().containsAll(List.of("primary-1", "panelist-2")));
        assertEquals(2, result.getExpectedPanelistUserIds().size());
    }
}
