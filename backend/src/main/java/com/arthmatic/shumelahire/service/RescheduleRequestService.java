package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.NotificationPriority;
import com.arthmatic.shumelahire.entity.NotificationType;
import com.arthmatic.shumelahire.entity.RescheduleRequest;
import com.arthmatic.shumelahire.entity.RescheduleRequestStatus;
import com.arthmatic.shumelahire.repository.RescheduleRequestDataRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Reschedule requests — register #118.
 *
 * <p>Interviewers cannot reschedule, cancel or postpone: each emails the candidate in IDC's name.
 * They raise one of these instead, and a coordinator accepts or declines it.
 */
@Service
@Transactional
public class RescheduleRequestService {

    @Autowired
    private RescheduleRequestDataRepository requests;

    @Autowired
    private InterviewService interviewService;

    @Autowired
    private AuditLogService auditLogService;

    @Autowired
    private NotificationService notificationService;

    private static final String ENTITY_TYPE = "RESCHEDULE_REQUEST";

    /**
     * Ask for an interview to be moved.
     *
     * <p>Returns the existing open request rather than raising a second one: the same person
     * asking twice is one problem, and a queue that shows it twice is a queue people stop reading.
     */
    public RescheduleRequest request(String interviewId, String requestedBy, String reason,
                                     LocalDateTime proposedAt) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("A reason is required — a request with none cannot be actioned");
        }
        Interview interview = interviewService.getInterviewById(interviewId);
        if (!interview.canBeRescheduled()) {
            throw new IllegalStateException(
                    "This interview cannot be rescheduled in its current state: " + interview.getStatus());
        }

        RescheduleRequest existing = openRequestBy(interviewId, requestedBy);
        if (existing != null) {
            return existing;
        }

        RescheduleRequest request = new RescheduleRequest();
        request.setInterviewId(interviewId);
        request.setRequestedBy(requestedBy);
        request.setReason(reason);
        request.setProposedAt(proposedAt);
        request.setStatus(RescheduleRequestStatus.PENDING);
        request.setCreatedAt(LocalDateTime.now());

        RescheduleRequest saved = requests.save(request);

        auditLogService.logUserAction(requestedBy, "INTERVIEW_RESCHEDULE_REQUESTED",
                ENTITY_TYPE, saved.getId(),
                String.format("Reschedule requested for interview %s: %s", interviewId, reason));

        notificationService.sendInternalNotification(interview.getCreatedBy(),
                "Reschedule requested",
                String.format("A panelist has asked for '%s' to be moved. Reason: %s",
                        interview.getTitle(), reason),
                NotificationType.INTERVIEW_RESCHEDULE_REQUESTED, NotificationPriority.HIGH);

        return saved;
    }

    /**
     * Accept, and actually move the interview.
     *
     * <p>Delegates to {@link InterviewService#rescheduleInterview} rather than writing the new time
     * here, so there stays exactly one code path that moves an interview — with its business-hours
     * rule, availability check, reschedule count and candidate notification intact. A second
     * implementation would drift from the first the moment either changed.
     */
    public RescheduleRequest accept(String requestId, String actionedBy, LocalDateTime newScheduledAt) {
        RescheduleRequest request = open(requestId);
        interviewService.rescheduleInterview(request.getInterviewId(), newScheduledAt,
                "Reschedule requested by a panelist: " + request.getReason(), actionedBy);
        return close(request, RescheduleRequestStatus.ACCEPTED, actionedBy, null,
                "Reschedule request accepted; interview moved to " + newScheduledAt);
    }

    /** Decline, with a note — "no" on its own sends the requester back to the same clash. */
    public RescheduleRequest decline(String requestId, String actionedBy, String decisionNote) {
        if (decisionNote == null || decisionNote.isBlank()) {
            throw new IllegalArgumentException("A note is required when declining, so the requester knows why");
        }
        RescheduleRequest request = open(requestId);
        return close(request, RescheduleRequestStatus.DECLINED, actionedBy, decisionNote,
                "Reschedule request declined: " + decisionNote);
    }

    /** The requester closing their own request — nobody else, and only while it is open. */
    public RescheduleRequest withdraw(String requestId, String requestedBy) {
        RescheduleRequest request = open(requestId);
        if (!request.getRequestedBy().equals(requestedBy)) {
            throw new IllegalStateException("Only the person who raised a request may withdraw it");
        }
        return close(request, RescheduleRequestStatus.WITHDRAWN, requestedBy, null,
                "Reschedule request withdrawn by the requester");
    }

    @Transactional(readOnly = true)
    public List<RescheduleRequest> forInterview(String interviewId) {
        return requests.findByInterviewId(interviewId);
    }

    /** The coordinator queue. */
    @Transactional(readOnly = true)
    public List<RescheduleRequest> pending() {
        return requests.findByStatus(RescheduleRequestStatus.PENDING);
    }

    private RescheduleRequest openRequestBy(String interviewId, String requestedBy) {
        return requests.findByInterviewId(interviewId).stream()
                .filter(r -> r.getStatus() != null && r.getStatus().isOpen())
                .filter(r -> requestedBy.equals(r.getRequestedBy()))
                .findFirst()
                .orElse(null);
    }

    private RescheduleRequest open(String requestId) {
        RescheduleRequest request = requests.findById(requestId)
                .orElseThrow(() -> new IllegalArgumentException("Reschedule request not found: " + requestId));
        if (request.getStatus() == null || !request.getStatus().isOpen()) {
            throw new IllegalStateException("This request has already been " + request.getStatus());
        }
        return request;
    }

    private RescheduleRequest close(RescheduleRequest request, RescheduleRequestStatus status,
                                    String actionedBy, String decisionNote, String auditDetail) {
        request.setStatus(status);
        request.setActionedBy(actionedBy);
        request.setActionedAt(LocalDateTime.now());
        request.setDecisionNote(decisionNote);
        RescheduleRequest saved = requests.save(request);

        auditLogService.logUserAction(actionedBy, "INTERVIEW_RESCHEDULE_" + status.name(),
                ENTITY_TYPE, saved.getId(), auditDetail);

        // The requester is told either way. A request that silently disappears from the queue is
        // indistinguishable, from their side, from one that was never read.
        if (status != RescheduleRequestStatus.WITHDRAWN) {
            notificationService.sendInternalNotification(saved.getRequestedBy(),
                    "Reschedule request " + status.name().toLowerCase(),
                    auditDetail,
                    NotificationType.INTERVIEW_RESCHEDULE_DECIDED, NotificationPriority.MEDIUM);
        }
        return saved;
    }
}
