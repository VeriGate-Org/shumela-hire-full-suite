package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.AssignedInterviewResponse;
import com.arthmatic.shumelahire.dto.InterviewSummaryResponse;
import com.arthmatic.shumelahire.entity.*;
import com.arthmatic.shumelahire.service.InterviewPanelService;
import com.arthmatic.shumelahire.service.InterviewScoringService;
import com.arthmatic.shumelahire.service.InterviewScoringService.QuestionScoreInput;
import com.arthmatic.shumelahire.service.InterviewService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.constraints.NotBlank;
import org.springframework.validation.annotation.Validated;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Map;

@Validated
@RestController
@RequestMapping("/api/interviews")
@PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER', 'HR_ADMINISTRATOR')")
public class InterviewController {

    @Autowired
    private InterviewService interviewService;

    @Autowired
    private InterviewPanelService interviewPanelService;

    @Autowired
    private InterviewScoringService interviewScoringService;

    @Autowired
    private com.arthmatic.shumelahire.service.ReportingService reportingService;

    @Autowired
    private com.arthmatic.shumelahire.security.ActorResolver actorResolver;

    // Create interview
    @PostMapping
    public ResponseEntity<Interview> createInterview(@RequestBody Interview interview,
                                                   @RequestParam String createdBy) {
        try {
            // Resolve applicationId to Application entity when sent as a flat ID from the frontend
            if (interview.getApplication() == null && interview.getApplicationId() != null) {
                Application application = new Application();
                application.setId(interview.getApplicationId());
                interview.setApplication(application);
            }
            Interview createdInterview = interviewService.createInterview(interview, createdBy);
            return ResponseEntity.status(HttpStatus.CREATED).body(createdInterview);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // Schedule interview (convenience method)
    @PostMapping("/schedule")
    public ResponseEntity<Interview> scheduleInterview(@RequestParam String applicationId,
                                                     @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime scheduledAt,
                                                     @RequestParam String interviewerId,
                                                     @RequestParam InterviewType type,
                                                     @RequestParam InterviewRound round,
                                                     @RequestParam String scheduledBy,
                                                     @RequestParam(required = false) Integer durationMinutes,
                                                     @RequestParam(required = false) String location,
                                                     @RequestParam(required = false) String meetingLink,
                                                     @RequestParam(required = false) String meetingRoom,
                                                     @RequestParam(required = false) String instructions) {
        try {
            Interview interview = interviewService.scheduleInterview(applicationId, scheduledAt,
                                                                   interviewerId, type, round, scheduledBy);
            
            // Set optional parameters if provided
            if (durationMinutes != null) interview.setDurationMinutes(durationMinutes);
            if (location != null) interview.setLocation(location);
            if (meetingLink != null) interview.setMeetingLink(meetingLink);
            if (meetingRoom != null) interview.setMeetingRoom(meetingRoom);
            if (instructions != null) interview.setInstructions(instructions);
            
            if (durationMinutes != null || location != null || meetingLink != null || 
                meetingRoom != null || instructions != null) {
                interview = interviewService.updateInterview(interview.getId(), interview, scheduledBy);
            }
            
            return ResponseEntity.status(HttpStatus.CREATED).body(interview);
        } catch (IllegalArgumentException | IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // Get interview by ID
    @GetMapping("/{id}")
    public ResponseEntity<Interview> getInterview(@PathVariable String id) {
        try {
            Interview interview = interviewService.getInterviewById(id);
            return ResponseEntity.ok(interview);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    // Register #104: a single-interview download of the same branded PDF the bulk Interviews
    // report (register #103) already produces — right from the Application page where its scores
    // are already shown, rather than only the whole-date-range report on the Reports page.
    @GetMapping("/{id}/report/pdf")
    public ResponseEntity<byte[]> downloadInterviewReportPdf(@PathVariable String id) {
        try {
            byte[] pdf = reportingService.generateSingleInterviewReportPdf(id);
            org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
            headers.add("Content-Disposition", "attachment; filename=interview-" + id + ".pdf");
            headers.add("Content-Type", "application/pdf");
            return new ResponseEntity<>(pdf, headers, HttpStatus.OK);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (java.io.IOException e) {
            return ResponseEntity.internalServerError().build();
        }
    }

    // Update interview
    @PutMapping("/{id}")
    public ResponseEntity<Interview> updateInterview(@PathVariable String id,
                                                   @RequestBody Interview interview,
                                                   @RequestParam String updatedBy) {
        try {
            Interview updatedInterview = interviewService.updateInterview(id, interview, updatedBy);
            return ResponseEntity.ok(updatedInterview);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // Delete interview
    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER')")
    public ResponseEntity<Void> deleteInterview(@PathVariable String id,
                                              @RequestParam String deletedBy) {
        try {
            interviewService.deleteInterview(id, deletedBy);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // Search interviews
    @GetMapping
    public ResponseEntity<Page<Interview>> searchInterviews(
            @RequestParam(required = false) String searchTerm,
            @RequestParam(required = false) InterviewStatus status,
            @RequestParam(required = false) InterviewType type,
            @RequestParam(required = false) InterviewRound round,
            @RequestParam(required = false) String interviewerId,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "scheduledAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDirection,
            @RequestParam(defaultValue = "false") boolean mine,
            Authentication authentication) {

        Sort sort = Sort.by(Sort.Direction.fromString(sortDirection), sortBy);
        Pageable pageable = PageRequest.of(page, size, sort);

        Page<Interview> interviews = interviewService.searchInterviews(
                searchTerm, status, type, round, interviewerId, startDate, endDate, pageable,
                actorResolver.ownerFilter(mine, authentication));

        return ResponseEntity.ok(interviews);
    }

    // Get interviews by application (also accessible by applicants/employees for their own applications)
    @GetMapping("/application/{applicationId}")
    // The comment above said candidates may read their own; nothing implemented it.
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER', 'HR_ADMINISTRATOR') "
            + "or @applicantAccess.ownsApplication(authentication, #applicationId)")
    public ResponseEntity<List<Interview>> getInterviewsByApplication(@PathVariable String applicationId) {
        List<Interview> interviews = interviewService.getInterviewsByApplication(applicationId);
        return ResponseEntity.ok(interviews);
    }

    // Get interviewer schedule
    @GetMapping("/interviewer/{interviewerId}/schedule")
    public ResponseEntity<List<Interview>> getInterviewerSchedule(
            @PathVariable String interviewerId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {
        
        List<Interview> schedule = interviewService.getInterviewerSchedule(interviewerId, startDate, endDate);
        return ResponseEntity.ok(schedule);
    }

    // Reschedule interview
    /**
     * Moving a booked interview emails the candidate in IDC's name. An interviewer raises a
     * reschedule request instead (register #118) rather than moving it themselves.
     *
     * <p>Everyone but INTERVIEWER; HR_ADMINISTRATOR keeps it, since scheduling is its job.
     */
    @PostMapping("/{id}/reschedule")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<Interview> rescheduleInterview(@PathVariable String id,
                                                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime newScheduledAt,
                                                       @RequestParam String reason,
                                                       @RequestParam String rescheduledBy) {
        try {
            Interview rescheduledInterview = interviewService.rescheduleInterview(id, newScheduledAt, reason, rescheduledBy);
            return ResponseEntity.ok(rescheduledInterview);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // Cancel interview
    /**
     * Cancelling emails the candidate. Same reasoning as reschedule above: an interviewer who
     * cannot move an interview but can cancel it outright is a halfway house.
     *
     * <p>Everyone but INTERVIEWER; HR_ADMINISTRATOR keeps it, since scheduling is its job.
     */
    /**
     * Record that the candidate did not attend.
     *
     * <p>Register #131. <b>INTERVIEWER is admitted here, unlike reschedule, cancel and postpone.</b>
     * Register #118 took those three away from interviewers because each of them changes the booking
     * the candidate was given and writes to them in IDC's name. This is a different kind of act: the
     * interviewer is the person who sat in the empty room, and recording what they observed is the
     * same sort of thing as filing feedback, which interviewers already do. Interviewers report;
     * coordinators decide — and the deciding half, ending the candidacy, stays on the rejection route
     * where it has always been.
     *
     * <p>No reason parameter: see {@code InterviewService.markNoShow}.
     */
    @PostMapping("/{id}/no-show")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<Interview> markNoShow(@PathVariable String id,
                                                @RequestParam String markedBy) {
        try {
            return ResponseEntity.ok(interviewService.markNoShow(id, markedBy));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<Interview> cancelInterview(@PathVariable String id,
                                                   @RequestParam String reason,
                                                   @RequestParam String cancelledBy) {
        try {
            Interview cancelledInterview = interviewService.cancelInterview(id, reason, cancelledBy);
            return ResponseEntity.ok(cancelledInterview);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // Postpone interview
    /**
     * Postponing changes the booking the candidate was given. Grouped with reschedule and cancel
     * rather than left behind as the one way an interviewer could still unbook an interview.
     *
     * <p>Everyone but INTERVIEWER; HR_ADMINISTRATOR keeps it, since scheduling is its job.
     */
    @PostMapping("/{id}/postpone")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<Interview> postponeInterview(@PathVariable String id,
                                                      @RequestParam String reason,
                                                      @RequestParam String postponedBy) {
        try {
            Interview postponedInterview = interviewService.postponeInterview(id, reason, postponedBy);
            return ResponseEntity.ok(postponedInterview);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // Start interview
    @PostMapping("/{id}/start")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER')")
    public ResponseEntity<Interview> startInterview(@PathVariable String id,
                                                  @RequestParam String startedBy) {
        try {
            Interview startedInterview = interviewService.startInterview(id, startedBy);
            return ResponseEntity.ok(startedInterview);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // Complete interview
    @PostMapping("/{id}/complete")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER')")
    public ResponseEntity<Interview> completeInterview(@PathVariable String id,
                                                     @RequestParam String completedBy) {
        try {
            Interview completedInterview = interviewService.completeInterview(id, completedBy);
            return ResponseEntity.ok(completedInterview);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // Submit feedback (multi-feedback: one per interviewer)
    @PostMapping("/{id}/feedback")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER')")
    public ResponseEntity<InterviewFeedback> submitFeedback(@PathVariable String id,
                                                   @RequestParam @NotBlank(message = "Feedback text is required") String feedback,
                                                   @RequestParam(required = false) Integer rating,
                                                   @RequestParam(required = false) Integer communicationSkills,
                                                   @RequestParam(required = false) Integer technicalSkills,
                                                   @RequestParam(required = false) Integer culturalFit,
                                                   @RequestParam(required = false) String overallImpression,
                                                   @RequestParam InterviewRecommendation recommendation,
                                                   @RequestParam(required = false) String nextSteps,
                                                   @RequestParam(required = false) String technicalAssessment,
                                                   @RequestParam(required = false) String candidateQuestions,
                                                   @RequestParam(required = false) String interviewerNotes,
                                                   @RequestParam String submittedBy,
                                                   @RequestParam(required = false) String interviewerName,
                                                   @RequestParam(required = false) String declarationNote) {
        try {
            InterviewFeedback savedFeedback = interviewService.submitFeedback(
                    id, feedback, rating, communicationSkills, technicalSkills,
                    culturalFit, overallImpression, recommendation, nextSteps,
                    technicalAssessment, candidateQuestions, interviewerNotes,
                    submittedBy, interviewerName, declarationNote);
            return ResponseEntity.ok(savedFeedback);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().build();
        }
    }

    // Get all feedbacks for an interview
    @GetMapping("/{id}/feedbacks")
    public ResponseEntity<List<InterviewFeedback>> getFeedbacks(@PathVariable String id) {
        List<InterviewFeedback> feedbacks = interviewService.getFeedbacksForInterview(id);
        return ResponseEntity.ok(feedbacks);
    }

    // Get feedback for a specific user on an interview
    @GetMapping("/{id}/feedback/user/{userId}")
    public ResponseEntity<InterviewFeedback> getUserFeedback(@PathVariable String id,
                                                             @PathVariable String userId) {
        return interviewService.getFeedbackByInterviewAndUser(id, userId)
            .map(ResponseEntity::ok)
            .orElse(ResponseEntity.notFound().build());
    }

    // Delete own feedback
    @DeleteMapping("/feedback/{feedbackId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER')")
    public ResponseEntity<Void> deleteFeedback(@PathVariable String feedbackId,
                                               @RequestParam String deletedBy) {
        try {
            interviewService.deleteFeedback(feedbackId, deletedBy);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
    }

    // Assign (or update the role of) a panel member — register #90
    @PostMapping("/{id}/panel")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public ResponseEntity<?> assignPanelMember(@PathVariable String id,
                                               @RequestParam String userId,
                                               @RequestParam(defaultValue = "MEMBER") InterviewPanelRole role) {
        try {
            InterviewPanelMember member = interviewPanelService.assignPanelMember(id, userId, role);
            return ResponseEntity.ok(member);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    // Remove a panel member — register #90
    @DeleteMapping("/{id}/panel/{userId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER')")
    public ResponseEntity<Void> removePanelMember(@PathVariable String id, @PathVariable String userId) {
        try {
            interviewPanelService.removePanelMember(id, userId);
            return ResponseEntity.noContent().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    // The roster, each row paired with its resolved account's safe fields — register #90. Never
    // returns a raw User (it carries a password field with no @JsonIgnore — see UserInfoController
    // .getInterviewers()'s own map-based shape, the precedent followed here).
    @GetMapping("/{id}/panel")
    public ResponseEntity<List<Map<String, Object>>> getPanel(@PathVariable String id) {
        List<Map<String, Object>> result = interviewPanelService.getPanelWithUsers(id).stream()
                .map(pair -> {
                    Map<String, Object> m = new java.util.HashMap<>();
                    m.put("id", pair.member().getId());
                    m.put("userId", pair.member().getUserId());
                    m.put("role", pair.member().getRole());
                    m.put("invitedAt", pair.member().getInvitedAt());
                    m.put("confirmedAt", pair.member().getConfirmedAt());
                    if (pair.user() != null) {
                        m.put("name", (pair.user().getFirstName() != null ? pair.user().getFirstName() : "")
                                + " " + (pair.user().getLastName() != null ? pair.user().getLastName() : ""));
                        m.put("email", pair.user().getEmail());
                    }
                    return m;
                })
                .toList();
        return ResponseEntity.ok(result);
    }

    // Assign the structured question set this interview will be scored against — register #90.
    // Register #99 retired InterviewFeedbackForm, the only fallback an INTERVIEWER/HIRING_MANAGER
    // had when this was ADMIN/HR_MANAGER/RECRUITER-only: whoever opens an unassigned interview
    // first now needs to be able to assign a set themselves, or they're simply stuck.
    @PostMapping("/{id}/question-set")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER')")
    public ResponseEntity<Interview> assignQuestionSet(@PathVariable String id,
                                                       @RequestParam String questionSetId,
                                                       Authentication authentication) {
        try {
            Interview interview = interviewService.getInterviewById(id);
            interview.setQuestionSetId(questionSetId);
            String actorId = actorResolver.userId(authentication).orElse(null);
            return ResponseEntity.ok(interviewService.updateInterview(id, interview, actorId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    // Submit per-question scores for one panelist — register #90
    @PostMapping("/{id}/question-scores")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER')")
    public ResponseEntity<?> submitQuestionScores(@PathVariable String id,
                                                  @RequestParam String panelistUserId,
                                                  @RequestBody List<QuestionScoreInput> scores) {
        try {
            return ResponseEntity.ok(interviewScoringService.submitQuestionScores(id, panelistUserId, scores));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        } catch (IllegalStateException e) {
            return ResponseEntity.badRequest().body(Map.of("message", e.getMessage()));
        }
    }

    // Every score recorded for this interview, across every panelist — register #90
    @GetMapping("/{id}/question-scores")
    public ResponseEntity<?> getQuestionScores(@PathVariable String id) {
        return ResponseEntity.ok(interviewScoringService.getScoresForInterview(id));
    }

    // Section averages (one per category with at least one score) — register #90
    @GetMapping("/{id}/question-scores/averages")
    public ResponseEntity<?> getSectionAverages(@PathVariable String id) {
        return ResponseEntity.ok(interviewScoringService.computeSectionAverages(id));
    }

    // Check interviewer availability
    @GetMapping("/availability/interviewer/{interviewerId}")
    public ResponseEntity<Map<String, Boolean>> checkInterviewerAvailability(
            @PathVariable String interviewerId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startTime,
            @RequestParam(defaultValue = "60") int durationMinutes) {
        
        boolean available = interviewService.isInterviewerAvailable(interviewerId, startTime, durationMinutes);
        return ResponseEntity.ok(Map.of("available", available));
    }

    // Check meeting room availability
    @GetMapping("/availability/room/{meetingRoom}")
    public ResponseEntity<Map<String, Boolean>> checkMeetingRoomAvailability(
            @PathVariable String meetingRoom,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startTime,
            @RequestParam(defaultValue = "60") int durationMinutes) {
        
        boolean available = interviewService.isMeetingRoomAvailable(meetingRoom, startTime, durationMinutes);
        return ResponseEntity.ok(Map.of("available", available));
    }

    // Get suggested time slots
    @GetMapping("/suggestions/interviewer/{interviewerId}")
    public ResponseEntity<List<LocalDateTime>> getSuggestedTimeSlots(
            @PathVariable String interviewerId,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime preferredDate,
            @RequestParam(defaultValue = "60") int durationMinutes,
            @RequestParam(defaultValue = "5") int numberOfSuggestions) {
        
        List<LocalDateTime> suggestions = interviewService.getSuggestedTimeSlots(
                interviewerId, preferredDate, durationMinutes, numberOfSuggestions);
        return ResponseEntity.ok(suggestions);
    }

    // Get upcoming interviews
    @GetMapping("/upcoming")
    public ResponseEntity<List<Interview>> getUpcomingInterviews(@RequestParam(defaultValue = "7") int days) {
        List<Interview> upcomingInterviews = interviewService.getUpcomingInterviews(days);
        return ResponseEntity.ok(upcomingInterviews);
    }

    /**
     * Upcoming interviews for candidates under a requisition the calling Hiring Manager is
     * assigned to — additive alongside {@link #getUpcomingInterviews}, which stays tenant-wide
     * for every role.
     */
    @GetMapping("/mine")
    @PreAuthorize("hasAnyRole('HIRING_MANAGER', 'ADMIN')")
    public ResponseEntity<List<Interview>> getMyUpcomingInterviews(
            @RequestParam(defaultValue = "7") int days,
            Authentication authentication) {
        String hiringManagerId = actorResolver.userId(authentication).orElse(null);
        if (hiringManagerId == null) {
            return ResponseEntity.ok(List.of());
        }
        return ResponseEntity.ok(interviewService.getMyUpcomingInterviews(hiringManagerId, days));
    }

    /**
     * The interviews the signed-in person conducts, as lead or on the panel, and whether they still
     * owe feedback. The caller is read from the token, so it cannot be pointed at anyone else. The
     * URL rule for this path leaves out HR Administrators, who do not conduct interviews.
     */
    @GetMapping("/assigned")
    public ResponseEntity<List<AssignedInterviewResponse>> getAssignedInterviews(Authentication authentication) {
        return ResponseEntity.ok(actorResolver.user(authentication)
                .map(user -> interviewService.getAssignedInterviews(user.getId(),
                        (Objects.toString(user.getFirstName(), "") + " "
                                + Objects.toString(user.getLastName(), "")).trim()))
                .orElse(List.of()));
    }

    // Get overdue interviews
    @GetMapping("/overdue")
    public ResponseEntity<List<Interview>> getOverdueInterviews() {
        List<Interview> overdueInterviews = interviewService.getOverdueInterviews();
        return ResponseEntity.ok(overdueInterviews);
    }

    /**
     * Counts for the whole interview set.
     * GET /api/interviews/summary
     *
     * <p>Separate from the list: not paginated, returns no records, every figure describes the
     * entire set. The page derived its figures from one unparameterised fetch of the list.
     */
    @GetMapping("/summary")
    public ResponseEntity<InterviewSummaryResponse> summary(
            @RequestParam(defaultValue = "false") boolean mine, Authentication authentication) {
        return ResponseEntity.ok(interviewService.summary(actorResolver.ownerFilter(mine, authentication)));
    }

    // Get interviews requiring feedback
    @GetMapping("/pending-feedback")
    public ResponseEntity<List<Interview>> getInterviewsRequiringFeedback() {
        List<Interview> interviews = interviewService.getInterviewsRequiringFeedback();
        return ResponseEntity.ok(interviews);
    }

    // Get interviews needing reminders
    @GetMapping("/reminders")
    public ResponseEntity<List<Interview>> getInterviewsNeedingReminders(@RequestParam(defaultValue = "24") int hoursAhead) {
        List<Interview> interviews = interviewService.getInterviewsNeedingReminders(hoursAhead);
        return ResponseEntity.ok(interviews);
    }

    // Mark reminder sent
    @PostMapping("/{id}/reminder-sent")
    public ResponseEntity<Void> markReminderSent(@PathVariable String id) {
        try {
            interviewService.markReminderSent(id);
            return ResponseEntity.ok().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    /**
     * Chase the panel for an outstanding write-up.
     *
     * <p>Everyone but INTERVIEWER. Chasing is a coordination action: it asks the panel to file
     * what they owe, and an interviewer is the person being asked, not the one doing the asking.
     * The class rule admitted them, so the Chase write-ups banner appeared on an interviewer's own
     * screen offering to chase them for their own write-ups.
     */
    @PostMapping("/{id}/request-feedback")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<Void> requestFeedback(@PathVariable String id) {
        try {
            interviewService.requestFeedback(id);
            return ResponseEntity.ok().build();
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    // Get analytics
    @GetMapping("/analytics")
    public ResponseEntity<Map<String, Object>> getInterviewAnalytics(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) LocalDateTime endDate) {
        
        // Default to last 30 days if no dates provided
        if (startDate == null) {
            startDate = LocalDateTime.now().minusDays(30);
        }
        if (endDate == null) {
            endDate = LocalDateTime.now();
        }
        
        Map<String, Object> analytics = interviewService.getInterviewAnalytics(startDate, endDate);
        return ResponseEntity.ok(analytics);
    }

    // Calendar endpoints
    @GetMapping("/calendar/{interviewerId}")
    public ResponseEntity<List<Interview>> getInterviewerCalendar(
            @PathVariable String interviewerId,
            @RequestParam int year,
            @RequestParam int month) {
        
        List<Interview> calendar = interviewService.getInterviewerSchedule(
                interviewerId, 
                LocalDateTime.of(year, month, 1, 0, 0),
                LocalDateTime.of(year, month, 1, 0, 0).plusMonths(1)
        );
        return ResponseEntity.ok(calendar);
    }

    // Get interview types enum
    @GetMapping("/types")
    public ResponseEntity<InterviewType[]> getInterviewTypes() {
        return ResponseEntity.ok(InterviewType.values());
    }

    // Get interview rounds enum
    @GetMapping("/rounds")
    public ResponseEntity<InterviewRound[]> getInterviewRounds() {
        return ResponseEntity.ok(InterviewRound.values());
    }

    // Get interview statuses enum
    @GetMapping("/statuses")
    public ResponseEntity<InterviewStatus[]> getInterviewStatuses() {
        return ResponseEntity.ok(InterviewStatus.values());
    }

    // Get interview recommendations enum
    @GetMapping("/recommendations")
    public ResponseEntity<InterviewRecommendation[]> getInterviewRecommendations() {
        return ResponseEntity.ok(InterviewRecommendation.values());
    }

    // No controller-local catch-all here on purpose.
    //
    // There was one — @ExceptionHandler(Exception.class) answering 500 Map.of("error",
    // e.getMessage()) — and a controller-local handler beats @ControllerAdvice. So every
    // AccessDeniedException on this controller came back as 500 "Access Denied" instead of 403,
    // defeating the handler GlobalExceptionHandler added for exactly that symptom, and flattening
    // every business rule and genuine fault into the same indistinguishable 500. It would also
    // NPE on any exception with a null message, since Map.of rejects null values.
    //
    // GlobalExceptionHandler maps each case: AccessDenied -> 403, IllegalArgument/IllegalState ->
    // 400, everything else -> 500 with a body that does not leak the exception message.
}