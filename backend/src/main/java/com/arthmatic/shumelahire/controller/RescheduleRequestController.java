package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.entity.RescheduleRequest;
import com.arthmatic.shumelahire.security.ActorResolver;
import com.arthmatic.shumelahire.service.RescheduleRequestService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Reschedule requests — register #118.
 *
 * <p>Raising one is open to interviewers, who cannot move an interview themselves. Actioning one
 * is not: accepting moves the booking and emails the candidate, which is the very thing the
 * restriction exists to keep out of a panelist's hands. The class rule is the wider of the two;
 * every actioning endpoint narrows it.
 */
@RestController
@RequestMapping("/api")
@PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER', 'HR_ADMINISTRATOR')")
public class RescheduleRequestController {

    private static final String COORDINATORS =
            "hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')";

    @Autowired
    private RescheduleRequestService rescheduleRequestService;

    @Autowired
    private ActorResolver actorResolver;

    @PostMapping("/interviews/{id}/reschedule-requests")
    public ResponseEntity<?> request(@PathVariable String id,
                                     @RequestParam String reason,
                                     @RequestParam(required = false)
                                     @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime proposedAt,
                                     Authentication authentication) {
        String actor = actorResolver.userId(authentication).orElse(null);
        if (actor == null) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of("error", "Your user record could not be found."));
        }
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(rescheduleRequestService.request(id, actor, reason, proposedAt));
    }

    @GetMapping("/interviews/{id}/reschedule-requests")
    public ResponseEntity<List<RescheduleRequest>> forInterview(@PathVariable String id) {
        return ResponseEntity.ok(rescheduleRequestService.forInterview(id));
    }

    /** The coordinator queue. Not an interviewer's to read: it spans other people's interviews. */
    @GetMapping("/reschedule-requests")
    @PreAuthorize(COORDINATORS)
    public ResponseEntity<List<RescheduleRequest>> pending() {
        return ResponseEntity.ok(rescheduleRequestService.pending());
    }

    @PostMapping("/reschedule-requests/{requestId}/accept")
    @PreAuthorize(COORDINATORS)
    public ResponseEntity<RescheduleRequest> accept(@PathVariable String requestId,
                                                    @RequestParam
                                                    @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
                                                    LocalDateTime newScheduledAt,
                                                    Authentication authentication) {
        String actor = actorResolver.userId(authentication).orElse(null);
        return ResponseEntity.ok(rescheduleRequestService.accept(requestId, actor, newScheduledAt));
    }

    @PostMapping("/reschedule-requests/{requestId}/decline")
    @PreAuthorize(COORDINATORS)
    public ResponseEntity<RescheduleRequest> decline(@PathVariable String requestId,
                                                     @RequestParam String decisionNote,
                                                     Authentication authentication) {
        String actor = actorResolver.userId(authentication).orElse(null);
        return ResponseEntity.ok(rescheduleRequestService.decline(requestId, actor, decisionNote));
    }

    /** The requester's own exit; the service refuses anyone else. */
    @PostMapping("/reschedule-requests/{requestId}/withdraw")
    public ResponseEntity<RescheduleRequest> withdraw(@PathVariable String requestId,
                                                      Authentication authentication) {
        String actor = actorResolver.userId(authentication).orElse(null);
        return ResponseEntity.ok(rescheduleRequestService.withdraw(requestId, actor));
    }
}
