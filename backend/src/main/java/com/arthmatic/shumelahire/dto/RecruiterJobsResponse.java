package com.arthmatic.shumelahire.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * The recruiter dashboard's open jobs, and how every requisition stands against its time-to-hire
 * target.
 *
 * @param jobs       open jobs, the furthest past target first
 * @param timeToHire how many requisitions are in each {@link TimeToHire} state
 */
public record RecruiterJobsResponse(List<Job> jobs, Map<TimeToHire, Integer> timeToHire) {

    /**
     * The four {@code RequisitionKpiBucket}s under the names this screen uses, plus the one that enum
     * leaves out on purpose: filled within target.
     */
    public enum TimeToHire { ON_TARGET, TARGET_MET, OVERDUE, CLOSED_LATE, NO_TARGET }

    public enum Advert { OPEN, CLOSED, NOT_ADVERTISED }

    /**
     * One vacancy: an approved, unfilled requisition with whatever was advertised from it, or an
     * advert that has no requisition.
     *
     * @param requisitionId      null when the advert has no requisition
     * @param postingId          the newest advert, null when there is none
     * @param closesAt           when the last open advert closes, null when none is open or it has no date
     * @param daysOpen           calendar days since approval, or since publication without a requisition
     * @param workingDaysElapsed working days since approval, null without a requisition
     * @param targetWorkingDays  null when no target was set
     * @param timeToHire         null without a requisition
     */
    public record Job(String requisitionId, String postingId, String jobTitle, String department, String grade,
                      Advert advert, LocalDateTime closesAt, Long daysOpen, Integer workingDaysElapsed,
                      Integer targetWorkingDays, TimeToHire timeToHire, Candidates candidates) {
    }

    /** Candidates by where they are now. {@code ended} is rejected, withdrawn or declined the offer. */
    public record Candidates(long toScreen, long screening, long interview, long offer, long hired, long ended) {
    }
}
