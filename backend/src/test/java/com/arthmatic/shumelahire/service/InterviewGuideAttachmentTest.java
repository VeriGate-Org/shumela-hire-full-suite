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

import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * The attached interview guide has to be changeable after scheduling.
 *
 * <p>{@code updateInterview} copies fields one by one and {@code interviewGuideDocumentId} was not
 * in that list. A comment on {@code Interview} described the consequence as the attachment being
 * "silently dropped on update"; running these tests against the unfixed method shows that was
 * wrong, and only two of the three below fail. The copy targets the already-loaded interview, which
 * still holds its own guide, so the value survived an edit perfectly well — what was impossible was
 * changing it. A guide chosen while scheduling was final: it could not be swapped for the right one
 * and could not be removed, with no error to say so.
 *
 * <p>Copied unconditionally rather than null-guarded, unlike {@code questionSetId}: the scheduler
 * always sends this field and sends null when the picker is cleared, so a guard would keep
 * detaching impossible. All three cases are pinned below, including the one that already worked —
 * it is the one a careless null-guard would break.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class InterviewGuideAttachmentTest {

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

    private static LocalDateTime businessHours() {
        LocalDateTime candidate = LocalDateTime.now().plusDays(3).withHour(10).withMinute(0).withSecond(0).withNano(0);
        while (candidate.getDayOfWeek() == DayOfWeek.SATURDAY || candidate.getDayOfWeek() == DayOfWeek.SUNDAY) {
            candidate = candidate.plusDays(1);
        }
        return candidate;
    }

    /** The stored interview, already carrying a guide, as updateInterview would load it. */
    private Interview existing(String guideId) {
        Interview stored = new Interview();
        stored.setId("interview-1");
        stored.setScheduledAt(businessHours());
        stored.setInterviewGuideDocumentId(guideId);
        when(interviewRepository.findByIdWithDetails("interview-1")).thenReturn(Optional.of(stored));
        when(interviewRepository.save(any(Interview.class))).thenAnswer(i -> i.getArgument(0));
        return stored;
    }

    /** What the scheduler submits: same slot, so no re-validation, with whatever guide it carries. */
    private Interview submitted(LocalDateTime at, String guideId) {
        Interview update = new Interview();
        update.setScheduledAt(at);
        update.setInterviewGuideDocumentId(guideId);
        return update;
    }

    private Interview saved() {
        ArgumentCaptor<Interview> captor = ArgumentCaptor.forClass(Interview.class);
        verify(interviewRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("An edit that keeps the guide does not drop it")
    void editKeepsTheAttachedGuide() {
        Interview stored = existing("guide-1");

        service.updateInterview("interview-1", submitted(stored.getScheduledAt(), "guide-1"), "recruiter-1");

        assertEquals("guide-1", saved().getInterviewGuideDocumentId());
    }

    @Test
    @DisplayName("An edit can swap the guide for a different one")
    void editCanReplaceTheGuide() {
        Interview stored = existing("guide-1");

        service.updateInterview("interview-1", submitted(stored.getScheduledAt(), "guide-2"), "recruiter-1");

        assertEquals("guide-2", saved().getInterviewGuideDocumentId());
    }

    @Test
    @DisplayName("Clearing the picker detaches the guide, rather than being ignored")
    void clearingThePickerDetaches() {
        Interview stored = existing("guide-1");

        service.updateInterview("interview-1", submitted(stored.getScheduledAt(), null), "recruiter-1");

        assertNull(saved().getInterviewGuideDocumentId());
    }
}
