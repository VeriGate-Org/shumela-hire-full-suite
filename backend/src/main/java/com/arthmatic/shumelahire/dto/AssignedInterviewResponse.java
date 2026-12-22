package com.arthmatic.shumelahire.dto;

import com.arthmatic.shumelahire.entity.Applicant;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewStatus;

import java.time.LocalDateTime;

/**
 * One interview the signed-in person conducts, with only what they need to turn up and write it up.
 *
 * <p>Not the {@link Interview} entity: that carries every panel member's scores and notes, which an
 * interviewer should not read before giving their own.
 *
 * @param lead          true when they are the main interviewer, false when they are on the panel
 * @param feedbackOwed  the interview is completed and <em>this person</em> has not given feedback;
 *                      another panel member's feedback does not settle it
 */
public record AssignedInterviewResponse(
        String id,
        String applicationId,
        String candidateName,
        String jobTitle,
        String type,
        String round,
        InterviewStatus status,
        LocalDateTime scheduledAt,
        Integer durationMinutes,
        String location,
        String meetingRoom,
        String meetingLink,
        boolean lead,
        boolean feedbackOwed) {

    public static AssignedInterviewResponse from(Interview interview, boolean lead, boolean feedbackGiven) {
        Application application = interview.getApplication();
        Applicant applicant = application != null ? application.getApplicant() : null;
        String candidate = applicant != null && applicant.getName() != null
                ? applicant.getFullName()
                : application != null ? application.getCandidateName() : null;
        return new AssignedInterviewResponse(
                interview.getId(),
                interview.getApplicationId(),
                candidate,
                jobTitle(application),
                interview.getType() != null ? interview.getType().name() : null,
                interview.getRound() != null ? interview.getRound().name() : null,
                interview.getStatus(),
                interview.getScheduledAt(),
                interview.getDurationMinutes(),
                interview.getLocation(),
                interview.getMeetingRoom(),
                interview.getMeetingLink(),
                lead,
                interview.getStatus() == InterviewStatus.COMPLETED && !feedbackGiven);
    }

    private static String jobTitle(Application application) {
        if (application == null) {
            return null;
        }
        if (application.getJobTitle() != null) {
            return application.getJobTitle();
        }
        return application.getJobPosting() != null ? application.getJobPosting().getTitle() : null;
    }
}
