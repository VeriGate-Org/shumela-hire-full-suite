package com.arthmatic.shumelahire.entity;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
public class Interview extends TenantAwareEntity {

    private String id;

    private Long version;

    @JsonIgnoreProperties({"hibernateLazyInitializer", "handler"})
    private Application application;

    private String applicationId;

    private String title;

    private InterviewType type = InterviewType.PHONE;

    private InterviewRound round = InterviewRound.SCREENING;

    private InterviewStatus status = InterviewStatus.SCHEDULED;

    @NotNull(message = "Interview date/time is required")
    private LocalDateTime scheduledAt;

    private Integer durationMinutes = 60;

    private String location;

    private String meetingLink;

    private String meetingUrl;

    private String phoneNumber;

    private String meetingRoom;

    private String instructions;

    private String agenda;

    private String interviewerId;

    private String interviewerName;

    private String interviewerEmail;

    private String additionalInterviewers;

    /** Pointer into the document library (register #56) — always-latest, not pinned: a new
     *  version uploaded against this id is picked up on next view. Copied unconditionally in
     *  InterviewService.updateInterview, so the picker can both swap and clear it. */
    private String interviewGuideDocumentId;

    /** The structured question set (register #90) panelists score this interview against — null
     *  means no question set is assigned, and scoring falls back to InterviewFeedback's generic
     *  numeric fields. Copied in InterviewService.updateInterview's field-by-field update, but
     *  only when non-null: unlike interviewGuideDocumentId above, nothing in the UI clears this
     *  field deliberately, so a null here means "not supplied by this caller" rather than
     *  "detach it". */
    private String questionSetId;

    private String feedback;

    private Integer rating;

    private String technicalAssessment;

    private Integer communicationSkills;

    private Integer technicalSkills;

    private Integer culturalFit;

    private Integer technicalScore;

    private Integer communicationScore;

    private Integer culturalFitScore;

    private String overallImpression;

    private InterviewRecommendation recommendation;

    private String nextSteps;

    private String candidateQuestions;

    private String interviewerNotes;

    private String questions;

    private String answers;

    private String notes;

    private String preparationNotes;

    private LocalDateTime rescheduledFrom;

    private String rescheduleReason;

    private Integer rescheduleCount = 0;

    private Boolean reminderSent = false;

    private Boolean confirmationReceived = false;

    private LocalDateTime reminderSentAt;

    private LocalDateTime feedbackRequestedAt;

    private LocalDateTime feedbackSubmittedAt;

    private String createdBy;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    private LocalDateTime startedAt;

    private LocalDateTime completedAt;

    private LocalDateTime cancelledAt;

    /**
     * When this interview was recorded as one the candidate did not attend.
     *
     * <p>Register #131. Deliberately a timestamp and not a reason: Arthur's call, and the right one
     * — marking a no-show records an observation of fact, so there is nothing to explain. Ending the
     * candidacy because of it is a separate decision, and that one is a rejection, which has
     * required a reason since register #126.
     */
    private LocalDateTime noShowRecordedAt;

    private String cancellationReason;

    /**
     * Why this interview was postponed.
     *
     * <p>Register #126. {@code postponeInterview} has always taken a <em>required</em> reason and
     * put it only into the audit-log string and the notification body — never onto the interview.
     * So the record itself showed a postponed interview with no reason anywhere a user could read
     * it, while the API had insisted on one. Sits beside {@code cancellationReason} because it is
     * the same kind of fact about the same booking.
     */
    private String postponementReason;

    @JsonIgnoreProperties({"interview"})
    private List<InterviewFeedback> feedbacks = new ArrayList<>();

    /**
     * Who was expected to write this interview up — the primary interviewer plus the real panel
     * roster (register #90) — populated alongside {@code feedbacks} wherever an interview is
     * hydrated for a response. Not persisted: it's a point-in-time view of the panel, not a stored
     * fact about the interview. Empty until hydration runs, which {@link #requiresFeedback()}
     * treats as "no known panel" rather than "panel of zero" — see there.
     *
     * <p>Serialized. It was {@code @JsonIgnore} while only {@code requiresFeedback()} read it, and
     * the Chase write-ups confirmation later built its "Chasing: …" line on this field — getting
     * {@code undefined} every time, so every interview claimed "No panelist found" however full its
     * panel was. Exposing it carries nothing new: these are user ids the same payload already
     * publishes as {@code interviewerId}, and the screen resolves them against
     * {@code /api/auth/interviewers} anyway.
     */
    private List<String> expectedPanelistUserIds = new ArrayList<>();

    // Constructors
    public Interview() {
        this.createdAt = LocalDateTime.now();
    }

    public Interview(Application application, LocalDateTime scheduledAt, String interviewerId, InterviewType type) {
        this();
        this.application = application;
        this.scheduledAt = scheduledAt;
        this.interviewerId = interviewerId;
        this.type = type;
        this.title = generateDefaultTitle();
    }

    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    // Business methods
    /**
     * Can this interview be given a new time?
     *
     * <p>Postponing exists to take an interview off the calendar when the replacement date is not
     * known yet, and rescheduling is how it comes back. This required {@code SCHEDULED}, so it
     * never did: {@code InterviewStatus.canBeRescheduled()} has always said
     * {@code SCHEDULED || POSTPONED}, and the two disagreed. Postponing was a dead end, and the
     * calendar's Reschedule button — which reads this flag — stayed hidden on exactly the
     * interviews that needed it.
     *
     * <p>The two-hours-notice rule is deliberately not applied to a postponed interview. It exists
     * to stop someone moving an interview that is about to start; a postponed one is not about to
     * start, and its {@code scheduledAt} is a stale date left over from before it was pulled,
     * usually in the past. Applying the rule there would block every postponed interview forever.
     */
    @JsonProperty("canBeRescheduled")
    public boolean canBeRescheduled() {
        if (status == InterviewStatus.POSTPONED) {
            return true;
        }
        return status == InterviewStatus.SCHEDULED
               && scheduledAt != null
               && scheduledAt.isAfter(LocalDateTime.now().plusHours(2));
    }

    @JsonProperty("canBeCancelled")
    public boolean canBeCancelled() {
        // Register #131, defect B: this admitted SCHEDULED and RESCHEDULED while
        // InterviewStatus.canBeCancelled() also admits POSTPONED, so a postponed interview could not
        // be cancelled from the UI although the enum said it could. The enum is the better answer —
        // a postponement with no new date is exactly the thing somebody may want to call off.
        return status != null && status.canBeCancelled();
    }

    @JsonProperty("canBeStarted")
    public boolean canBeStarted() {
        // Register #131: was `status == SCHEDULED`, so a rescheduled interview could never be
        // started — and therefore never completed, scored or written up. See isAwaitingAttendance().
        return status != null && status.isAwaitingAttendance() &&
               LocalDateTime.now().isAfter(scheduledAt.minusMinutes(15)) &&
               LocalDateTime.now().isBefore(getEndTime().plusMinutes(30));
    }

    /**
     * Whether this interview can be recorded as one the candidate did not attend.
     *
     * <p>Register #131. Two halves: the status must still be awaiting attendance, and the slot must
     * at least have been due to start — a no-show cannot be declared in advance.
     *
     * <p>No grace period beyond that. A fifteen-minute rule would be invented precision; the panel
     * sitting in the room is better placed than the clock to judge whether someone is late or
     * absent, and unlike {@code canBeStarted()} there is no upper bound, because the fact that
     * somebody did not attend stays true however long it takes to get round to recording it.
     */
    @JsonProperty("canBeMarkedNoShow")
    public boolean canBeMarkedNoShow() {
        return status != null && status.canBeMarkedNoShow()
               && scheduledAt != null
               && LocalDateTime.now().isAfter(scheduledAt);
    }

    @JsonProperty("canBeCompleted")
    public boolean canBeCompleted() {
        return status == InterviewStatus.IN_PROGRESS;
    }

    /**
     * Completed, and not everyone expected to write it up has.
     *
     * <p>Used to read {@code feedbacks.isEmpty()} — "has anyone submitted at all" — which was
     * already wrong two ways: {@code feedbacks} is never populated from storage by anything (see
     * {@code InterviewService.hydrateInterviews}, the only place that now does), and even hydrated,
     * "anyone" marks a three-panelist interview done the moment the first of them writes theirs up.
     * This compares the real submitted set against {@link #expectedPanelistUserIds} instead. An
     * empty expected list means hydration hasn't run (or there truly is no known panel) rather than
     * a panel of zero, so it falls back to the old "has anyone submitted" reading rather than
     * claiming nobody need write anything up.
     */
    @JsonProperty("requiresFeedback")
    public boolean requiresFeedback() {
        if (status != InterviewStatus.COMPLETED) {
            return false;
        }
        if (expectedPanelistUserIds == null || expectedPanelistUserIds.isEmpty()) {
            return feedbacks == null || feedbacks.isEmpty();
        }
        Set<String> submitted = submittedByUserIds();
        return !submitted.containsAll(expectedPanelistUserIds);
    }

    private Set<String> submittedByUserIds() {
        if (feedbacks == null) {
            return Collections.emptySet();
        }
        return feedbacks.stream().map(InterviewFeedback::getSubmittedBy).collect(Collectors.toSet());
    }

    @JsonProperty("feedbackCount")
    public int getFeedbackCount() {
        return feedbacks != null ? feedbacks.size() : 0;
    }

    @JsonProperty("isOverdue")
    public boolean isOverdue() {
        // Register #131: was `status == SCHEDULED`, so a missed *rescheduled* interview appeared in
        // no stall count at all — unrecordable and invisible at the same time.
        return status != null && status.isAwaitingAttendance() &&
               LocalDateTime.now().isAfter(getEndTime().plusMinutes(15));
    }

    @JsonProperty("isUpcoming")
    public boolean isUpcoming() {
        // Register #131: the third instance of the same `== SCHEDULED` blind spot, and the most
        // costly — needsReminder() is built on this, so a rescheduled interview was never eligible
        // for a reminder. Moving somebody's interview meant never telling them about the new time.
        return status != null && status.isAwaitingAttendance() &&
               scheduledAt.isAfter(LocalDateTime.now()) &&
               scheduledAt.isBefore(LocalDateTime.now().plusDays(7));
    }

    public boolean needsReminder() {
        return isUpcoming() &&
               (reminderSent == null || !reminderSent) &&
               scheduledAt.minusHours(24).isBefore(LocalDateTime.now());
    }

    public LocalDateTime getEndTime() {
        return scheduledAt.plusMinutes(durationMinutes);
    }

    public long getMinutesUntilInterview() {
        return ChronoUnit.MINUTES.between(LocalDateTime.now(), scheduledAt);
    }

    public String getStatusDisplayName() {
        return status.getDisplayName();
    }

    public String getTypeDisplayName() {
        return type.getDisplayName();
    }

    public String getRoundDisplayName() {
        return round.getDisplayName();
    }

    public Double getAverageSkillRating() {
        if (communicationSkills == null || technicalSkills == null || culturalFit == null) {
            return null;
        }
        return (communicationSkills + technicalSkills + culturalFit) / 3.0;
    }

    public Double getOverallScore() {
        if (technicalScore == null || communicationScore == null || culturalFitScore == null) {
            return null;
        }
        return (technicalScore + communicationScore + culturalFitScore) / 3.0;
    }

    public boolean hasConflictWith(LocalDateTime otherStart, LocalDateTime otherEnd) {
        LocalDateTime thisEnd = getEndTime();
        return !(thisEnd.isBefore(otherStart) || scheduledAt.isAfter(otherEnd));
    }

    private String generateDefaultTitle() {
        if (application != null && application.getJobPosting() != null) {
            return round.getDisplayName() + " Interview - " + application.getJobPosting().getTitle();
        }
        return round.getDisplayName() + " Interview";
    }

    // Getters and Setters
    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public Long getVersion() { return version; }
    public void setVersion(Long version) { this.version = version; }

    public Application getApplication() { return application; }
    public void setApplication(Application application) {
        this.application = application;
        if (application != null && title == null) {
            this.title = generateDefaultTitle();
        }
    }

    public String getApplicationId() {
        if (applicationId != null) return applicationId;
        return application != null ? application.getId() : null;
    }
    public void setApplicationId(String applicationId) { this.applicationId = applicationId; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public InterviewType getType() { return type; }
    public void setType(InterviewType type) { this.type = type; }

    public InterviewType getInterviewType() { return type; }
    public void setInterviewType(String interviewType) {
        if (interviewType != null) {
            this.type = InterviewType.valueOf(interviewType);
        }
    }

    public InterviewRound getRound() { return round; }
    public void setRound(InterviewRound round) { this.round = round; }

    public InterviewStatus getStatus() { return status; }
    public void setStatus(InterviewStatus status) { this.status = status; }

    public LocalDateTime getScheduledAt() { return scheduledAt; }
    public void setScheduledAt(LocalDateTime scheduledAt) { this.scheduledAt = scheduledAt; }

    public LocalDateTime getScheduledDate() { return scheduledAt; }
    public void setScheduledDate(LocalDateTime scheduledDate) { this.scheduledAt = scheduledDate; }

    public Integer getDurationMinutes() { return durationMinutes; }
    public void setDurationMinutes(Integer durationMinutes) { this.durationMinutes = durationMinutes; }

    public String getLocation() { return location; }
    public void setLocation(String location) { this.location = location; }

    public String getMeetingLink() { return meetingLink; }
    public void setMeetingLink(String meetingLink) { this.meetingLink = meetingLink; }

    public String getMeetingUrl() { return meetingUrl; }
    public void setMeetingUrl(String meetingUrl) { this.meetingUrl = meetingUrl; }

    public String getPhoneNumber() { return phoneNumber; }
    public void setPhoneNumber(String phoneNumber) { this.phoneNumber = phoneNumber; }

    public String getMeetingRoom() { return meetingRoom; }
    public void setMeetingRoom(String meetingRoom) { this.meetingRoom = meetingRoom; }

    public String getInstructions() { return instructions; }
    public void setInstructions(String instructions) { this.instructions = instructions; }

    public String getAgenda() { return agenda; }
    public void setAgenda(String agenda) { this.agenda = agenda; }

    public String getInterviewerId() { return interviewerId; }
    public void setInterviewerId(String interviewerId) { this.interviewerId = interviewerId; }

    public String getInterviewerName() { return interviewerName; }
    public void setInterviewerName(String interviewerName) { this.interviewerName = interviewerName; }

    public String getInterviewerEmail() { return interviewerEmail; }
    public void setInterviewerEmail(String interviewerEmail) { this.interviewerEmail = interviewerEmail; }

    public String getAdditionalInterviewers() { return additionalInterviewers; }
    public void setAdditionalInterviewers(String additionalInterviewers) { this.additionalInterviewers = additionalInterviewers; }

    public String getInterviewGuideDocumentId() { return interviewGuideDocumentId; }
    public void setInterviewGuideDocumentId(String interviewGuideDocumentId) { this.interviewGuideDocumentId = interviewGuideDocumentId; }

    public String getQuestionSetId() { return questionSetId; }
    public void setQuestionSetId(String questionSetId) { this.questionSetId = questionSetId; }

    public String getFeedback() { return feedback; }
    public void setFeedback(String feedback) { this.feedback = feedback; }

    public Integer getRating() { return rating; }
    public void setRating(Integer rating) { this.rating = rating; }

    public String getTechnicalAssessment() { return technicalAssessment; }
    public void setTechnicalAssessment(String technicalAssessment) { this.technicalAssessment = technicalAssessment; }

    public Integer getCommunicationSkills() { return communicationSkills; }
    public void setCommunicationSkills(Integer communicationSkills) { this.communicationSkills = communicationSkills; }

    public Integer getTechnicalSkills() { return technicalSkills; }
    public void setTechnicalSkills(Integer technicalSkills) { this.technicalSkills = technicalSkills; }

    public Integer getCulturalFit() { return culturalFit; }
    public void setCulturalFit(Integer culturalFit) { this.culturalFit = culturalFit; }

    public Integer getTechnicalScore() { return technicalScore; }
    public void setTechnicalScore(Integer technicalScore) { this.technicalScore = technicalScore; }

    public Integer getCommunicationScore() { return communicationScore; }
    public void setCommunicationScore(Integer communicationScore) { this.communicationScore = communicationScore; }

    public Integer getCulturalFitScore() { return culturalFitScore; }
    public void setCulturalFitScore(Integer culturalFitScore) { this.culturalFitScore = culturalFitScore; }

    public String getOverallImpression() { return overallImpression; }
    public void setOverallImpression(String overallImpression) { this.overallImpression = overallImpression; }

    public InterviewRecommendation getRecommendation() { return recommendation; }
    public void setRecommendation(InterviewRecommendation recommendation) { this.recommendation = recommendation; }

    public void setRecommendation(String recommendation) {
        if (recommendation != null) {
            try {
                this.recommendation = InterviewRecommendation.valueOf(recommendation);
            } catch (IllegalArgumentException e) {
                // Ignore invalid values
            }
        }
    }

    public String getNextSteps() { return nextSteps; }
    public void setNextSteps(String nextSteps) { this.nextSteps = nextSteps; }

    public String getCandidateQuestions() { return candidateQuestions; }
    public void setCandidateQuestions(String candidateQuestions) { this.candidateQuestions = candidateQuestions; }

    public String getInterviewerNotes() { return interviewerNotes; }
    public void setInterviewerNotes(String interviewerNotes) { this.interviewerNotes = interviewerNotes; }

    public String getQuestions() { return questions; }
    public void setQuestions(String questions) { this.questions = questions; }

    public String getAnswers() { return answers; }
    public void setAnswers(String answers) { this.answers = answers; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    public String getPreparationNotes() { return preparationNotes; }
    public void setPreparationNotes(String preparationNotes) { this.preparationNotes = preparationNotes; }

    public LocalDateTime getRescheduledFrom() { return rescheduledFrom; }
    public void setRescheduledFrom(LocalDateTime rescheduledFrom) { this.rescheduledFrom = rescheduledFrom; }

    public String getRescheduleReason() { return rescheduleReason; }
    public void setRescheduleReason(String rescheduleReason) { this.rescheduleReason = rescheduleReason; }

    public Integer getRescheduleCount() { return rescheduleCount; }
    public void setRescheduleCount(Integer rescheduleCount) { this.rescheduleCount = rescheduleCount; }

    public Boolean getReminderSent() { return reminderSent; }
    public void setReminderSent(Boolean reminderSent) { this.reminderSent = reminderSent; }

    public Boolean getConfirmationReceived() { return confirmationReceived; }
    public void setConfirmationReceived(Boolean confirmationReceived) { this.confirmationReceived = confirmationReceived; }

    public LocalDateTime getReminderSentAt() { return reminderSentAt; }
    public void setReminderSentAt(LocalDateTime reminderSentAt) { this.reminderSentAt = reminderSentAt; }

    public LocalDateTime getFeedbackRequestedAt() { return feedbackRequestedAt; }
    public void setFeedbackRequestedAt(LocalDateTime feedbackRequestedAt) { this.feedbackRequestedAt = feedbackRequestedAt; }

    public LocalDateTime getFeedbackSubmittedAt() { return feedbackSubmittedAt; }
    public void setFeedbackSubmittedAt(LocalDateTime feedbackSubmittedAt) { this.feedbackSubmittedAt = feedbackSubmittedAt; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }

    public LocalDateTime getStartedAt() { return startedAt; }
    public void setStartedAt(LocalDateTime startedAt) { this.startedAt = startedAt; }

    public LocalDateTime getCompletedAt() { return completedAt; }
    public void setCompletedAt(LocalDateTime completedAt) { this.completedAt = completedAt; }

    public LocalDateTime getCancelledAt() { return cancelledAt; }
    public void setCancelledAt(LocalDateTime cancelledAt) { this.cancelledAt = cancelledAt; }

    public String getCancellationReason() { return cancellationReason; }
    public void setCancellationReason(String cancellationReason) { this.cancellationReason = cancellationReason; }

    public String getPostponementReason() { return postponementReason; }
    public void setPostponementReason(String postponementReason) { this.postponementReason = postponementReason; }

    public LocalDateTime getNoShowRecordedAt() { return noShowRecordedAt; }
    public void setNoShowRecordedAt(LocalDateTime noShowRecordedAt) { this.noShowRecordedAt = noShowRecordedAt; }

    public List<InterviewFeedback> getFeedbacks() { return feedbacks; }
    public void setFeedbacks(List<InterviewFeedback> feedbacks) { this.feedbacks = feedbacks; }

    public List<String> getExpectedPanelistUserIds() { return expectedPanelistUserIds; }
    public void setExpectedPanelistUserIds(List<String> expectedPanelistUserIds) {
        this.expectedPanelistUserIds = expectedPanelistUserIds;
    }

    public static final String TYPE_PHONE = "PHONE";
    public static final String TYPE_VIDEO = "VIDEO";
    public static final String TYPE_ON_SITE = "ON_SITE";
    public static final String TYPE_TECHNICAL = "TECHNICAL";
    public static final String TYPE_HR = "HR";
    public static final String TYPE_FINAL = "FINAL";

    public static final String STATUS_SCHEDULED = "SCHEDULED";
    public static final String STATUS_CONFIRMED = "CONFIRMED";
    public static final String STATUS_IN_PROGRESS = "IN_PROGRESS";
    public static final String STATUS_COMPLETED = "COMPLETED";
    public static final String STATUS_CANCELLED = "CANCELLED";
    public static final String STATUS_RESCHEDULED = "RESCHEDULED";

    @Override
    public String toString() {
        return "Interview{" +
                "id=" + id +
                ", type=" + type +
                ", scheduledAt=" + scheduledAt +
                ", status=" + status +
                ", rating=" + rating +
                '}';
    }
}
