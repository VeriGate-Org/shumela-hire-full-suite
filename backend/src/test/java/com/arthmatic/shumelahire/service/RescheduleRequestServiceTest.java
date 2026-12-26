package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewStatus;
import com.arthmatic.shumelahire.entity.RescheduleRequest;
import com.arthmatic.shumelahire.entity.RescheduleRequestStatus;
import com.arthmatic.shumelahire.repository.RescheduleRequestDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Register #118. An interviewer cannot move an interview; they ask, and a coordinator decides.
 *
 * <p>The rule worth defending hardest is in {@link #acceptDelegatesTheActualMove()}: accepting
 * must go through {@code InterviewService.rescheduleInterview} rather than writing the new time
 * itself, so the business-hours rule, the availability check, the reschedule count and the
 * candidate notification all still apply. A second implementation would drift from the first the
 * moment either changed.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class RescheduleRequestServiceTest {

    @Mock private RescheduleRequestDataRepository requests;
    @Mock private InterviewService interviewService;
    @Mock private AuditLogService auditLogService;
    @Mock private NotificationService notificationService;

    @InjectMocks private RescheduleRequestService service;

    private static final String INTERVIEW = "interview-1";
    private static final String ME = "interviewer-1";

    @BeforeEach
    void setUp() {
        when(requests.save(any(RescheduleRequest.class))).thenAnswer(i -> i.getArgument(0));
        when(requests.findByInterviewId(anyString())).thenReturn(List.of());
        when(interviewService.getInterviewById(INTERVIEW)).thenReturn(reschedulable());
    }

    /** SCHEDULED and far enough out that canBeRescheduled() allows it. */
    private Interview reschedulable() {
        Interview interview = new Interview();
        interview.setId(INTERVIEW);
        interview.setTitle("Technical Interview");
        interview.setCreatedBy("coordinator-1");
        interview.setStatus(InterviewStatus.SCHEDULED);
        interview.setScheduledAt(LocalDateTime.now().plusDays(3));
        return interview;
    }

    private RescheduleRequest pending() {
        RescheduleRequest request = new RescheduleRequest();
        request.setId("req-1");
        request.setInterviewId(INTERVIEW);
        request.setRequestedBy(ME);
        request.setReason("Clashes with another panel");
        request.setStatus(RescheduleRequestStatus.PENDING);
        return request;
    }

    @Test
    @DisplayName("A request is raised pending, against the interview, with its reason")
    void raisesPending() {
        RescheduleRequest saved = service.request(INTERVIEW, ME, "Clashes with another panel", null);

        assertEquals(RescheduleRequestStatus.PENDING, saved.getStatus());
        assertEquals(INTERVIEW, saved.getInterviewId());
        assertEquals("Clashes with another panel", saved.getReason());
        verify(notificationService).sendInternalNotification(eq("coordinator-1"), anyString(), anyString(), any(), any());
    }

    @Test
    @DisplayName("A reason is required — a request nobody can act on is not a request")
    void reasonIsRequired() {
        assertThrows(IllegalArgumentException.class, () -> service.request(INTERVIEW, ME, "   ", null));
        verify(requests, never()).save(any());
    }

    @Test
    @DisplayName("An interview that cannot be rescheduled cannot be requested either")
    void refusesWhenTheInterviewCannotMove() {
        Interview done = reschedulable();
        done.setStatus(InterviewStatus.COMPLETED);
        when(interviewService.getInterviewById(INTERVIEW)).thenReturn(done);

        assertThrows(IllegalStateException.class, () -> service.request(INTERVIEW, ME, "Clash", null));
        verify(requests, never()).save(any());
    }

    @Test
    @DisplayName("Asking twice returns the open request rather than queueing it twice")
    void doesNotDuplicateAnOpenRequest() {
        RescheduleRequest existing = pending();
        when(requests.findByInterviewId(INTERVIEW)).thenReturn(List.of(existing));

        RescheduleRequest result = service.request(INTERVIEW, ME, "Still clashes", null);

        assertSame(existing, result);
        verify(requests, never()).save(any());
    }

    @Test
    @DisplayName("Accepting delegates the actual move, rather than writing the new time itself")
    void acceptDelegatesTheActualMove() {
        when(requests.findById("req-1")).thenReturn(Optional.of(pending()));
        LocalDateTime newTime = LocalDateTime.now().plusDays(5);

        RescheduleRequest result = service.accept("req-1", "coordinator-1", newTime);

        verify(interviewService).rescheduleInterview(eq(INTERVIEW), eq(newTime), anyString(), eq("coordinator-1"));
        assertEquals(RescheduleRequestStatus.ACCEPTED, result.getStatus());
        assertEquals("coordinator-1", result.getActionedBy());
    }

    @Test
    @DisplayName("Declining records the note, and tells the requester")
    void declineRecordsWhy() {
        when(requests.findById("req-1")).thenReturn(Optional.of(pending()));

        RescheduleRequest result = service.decline("req-1", "coordinator-1", "Candidate flies in that morning");

        assertEquals(RescheduleRequestStatus.DECLINED, result.getStatus());
        assertEquals("Candidate flies in that morning", result.getDecisionNote());
        verify(notificationService).sendInternalNotification(eq(ME), anyString(), anyString(), any(), any());
        verify(interviewService, never()).rescheduleInterview(anyString(), any(), anyString(), anyString());
    }

    @Test
    @DisplayName("Declining without a note is refused")
    void declineNeedsANote() {
        when(requests.findById("req-1")).thenReturn(Optional.of(pending()));
        assertThrows(IllegalArgumentException.class, () -> service.decline("req-1", "coordinator-1", ""));
    }

    @Test
    @DisplayName("Only the requester may withdraw, and only while it is open")
    void withdrawIsTheRequestersAlone() {
        when(requests.findById("req-1")).thenReturn(Optional.of(pending()));
        assertThrows(IllegalStateException.class, () -> service.withdraw("req-1", "someone-else"));

        assertEquals(RescheduleRequestStatus.WITHDRAWN, service.withdraw("req-1", ME).getStatus());
    }

    @Test
    @DisplayName("A request already decided cannot be actioned again")
    void settledRequestsAreClosed() {
        RescheduleRequest settled = pending();
        settled.setStatus(RescheduleRequestStatus.ACCEPTED);
        when(requests.findById("req-1")).thenReturn(Optional.of(settled));

        assertThrows(IllegalStateException.class,
                () -> service.decline("req-1", "coordinator-1", "too late"));
    }
}
