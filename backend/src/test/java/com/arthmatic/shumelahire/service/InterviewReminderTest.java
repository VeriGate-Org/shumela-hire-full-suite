package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Interview;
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

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #90: {@code markReminderSent}'s own doc comment previously claimed it set only the
 * reminder timestamp, leaving {@code reminderSent} permanently false and an interview stuck on the
 * reminder list forever. Reading the method body directly shows that claim is stale — it already
 * sets both fields. This test pins the correct, current behaviour so a future edit can't silently
 * reintroduce the bug the comment described.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewReminderTest {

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
    @DisplayName("markReminderSent sets both reminderSent and reminderSentAt")
    void marksBothFields() {
        Interview interview = new Interview();
        interview.setId("interview-1");
        when(interviewRepository.findByIdWithDetails("interview-1")).thenReturn(Optional.of(interview));

        service.markReminderSent("interview-1");

        ArgumentCaptor<Interview> saved = ArgumentCaptor.forClass(Interview.class);
        verify(interviewRepository).save(saved.capture());
        assertTrue(saved.getValue().getReminderSent());
        assertNotNull(saved.getValue().getReminderSentAt());
    }
}
