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
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #90: {@code interviewerId} is a {@code User} UUID string everywhere in this codebase
 * (see {@code Interview.interviewerId}, {@code getInterviewerSchedule}) except this one call site,
 * which cast it with {@code Long.valueOf(interviewerId)} — throwing {@code NumberFormatException}
 * for any real id, reachable by the INTERVIEWER role searching their own schedule. Fixed by
 * changing the signature chain (controller/service/repository interface/Dynamo impl) to
 * {@code String}, matching every other interviewer-id parameter in this service.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewSearchTest {

    private static final String REAL_UUID = "550e8400-e29b-41d4-a716-446655440000";

    @Mock private InterviewDataRepository interviewRepository;
    @Mock private ApplicationDataRepository applicationRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private InterviewFeedbackDataRepository interviewFeedbackRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;

    @InjectMocks
    private InterviewService service;

    @Test
    @DisplayName("a real interviewer UUID no longer throws NumberFormatException, and is passed through unchanged")
    void doesNotThrowAndPassesIdThroughUnchanged() {
        Pageable pageable = PageRequest.of(0, 20);
        Page<Interview> empty = new PageImpl<>(List.of());
        when(interviewRepository.searchInterviews(
                isNull(), isNull(), isNull(), isNull(), eq(REAL_UUID), isNull(), isNull(), any()))
                .thenReturn(empty);

        service.searchInterviews(null, null, null, null, REAL_UUID, null, null, pageable, null);

        ArgumentCaptor<String> idCaptor = ArgumentCaptor.forClass(String.class);
        verify(interviewRepository).searchInterviews(
                isNull(), isNull(), isNull(), isNull(), idCaptor.capture(), isNull(), isNull(), any());
        assertEquals(REAL_UUID, idCaptor.getValue());
    }
}
