package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewStatus;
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
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Rescheduling an interview that has never been rescheduled.
 *
 * <p>{@code Interview} declares {@code rescheduleCount = 0}, but {@code DynamoInterviewRepository}
 * copies the stored value over that default, and a row written before the field existed has none —
 * which is every seeded interview. {@code rescheduleCount + 1} then threw, so moving one of them
 * answered 500 and the interview never moved.
 *
 * <p>Found by walking register #118 end to end on dev rather than from the unit tests, which mock
 * the repository and therefore always had a non-null count. A fixture that is tidier than real
 * stored data will not find this class of bug.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewRescheduleCountTest {

    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private InterviewFeedbackDataRepository interviewFeedbackRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;
    @Mock private InterviewPanelService interviewPanelService;

    @InjectMocks private InterviewService service;

    private static LocalDateTime businessHours(int daysOut) {
        LocalDateTime when = LocalDateTime.now().plusDays(daysOut).withHour(10).withMinute(0).withSecond(0).withNano(0);
        while (when.getDayOfWeek() == DayOfWeek.SATURDAY || when.getDayOfWeek() == DayOfWeek.SUNDAY) {
            when = when.plusDays(1);
        }
        return when;
    }

    private Interview storedWithCount(Integer count) {
        Interview interview = new Interview();
        interview.setId("interview-1");
        interview.setStatus(InterviewStatus.SCHEDULED);
        interview.setScheduledAt(businessHours(3));
        interview.setRescheduleCount(count);
        when(interviewRepository.findByIdWithDetails("interview-1")).thenReturn(Optional.of(interview));
        when(interviewRepository.save(any(Interview.class))).thenAnswer(i -> i.getArgument(0));
        return interview;
    }

    private Interview saved() {
        ArgumentCaptor<Interview> captor = ArgumentCaptor.forClass(Interview.class);
        verify(interviewRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("An interview stored without a reschedule count can still be moved, and starts at one")
    void nullCountDoesNotBlockTheMove() {
        storedWithCount(null);

        service.rescheduleInterview("interview-1", businessHours(6), "Clash", "coordinator-1");

        assertEquals(1, saved().getRescheduleCount());
    }

    @Test
    @DisplayName("An existing count still increments rather than resetting")
    void existingCountIncrements() {
        storedWithCount(2);

        service.rescheduleInterview("interview-1", businessHours(6), "Clash", "coordinator-1");

        assertEquals(3, saved().getRescheduleCount());
    }
}
