package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.InterviewPanelMember;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewPanelMemberDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * What counts as one person's own work, for the "Your vacancies" filter on the recruiter dashboard
 * and the Requisitions, Job Postings, Applications, Pipeline, Interviews and Offers pages. One
 * definition, so the dashboard and the pages it links to cannot disagree.
 *
 * <p>A vacancy is theirs when they posted or submitted it, or when it is advertised from a
 * requisition they raised or are assigned to (as a recruiter or on its team), whoever then posted
 * it. Applications, interviews and offers follow the vacancy; an interview or offer they created,
 * or an interview they lead, is theirs on any vacancy.
 *
 * <p>This narrows a view. It is not an access rule.
 */
@Component
public class OwnWork {

    /** Reads everything a paged query matches, so ownership is applied before the page is cut. */
    static final Pageable EVERYTHING = PageRequest.of(0, Integer.MAX_VALUE);

    private final JobPostingDataRepository jobPostings;
    private final RequisitionDataRepository requisitions;
    private final ApplicationDataRepository applications;
    private final InterviewPanelMemberDataRepository panelMembers;

    public OwnWork(JobPostingDataRepository jobPostings, RequisitionDataRepository requisitions,
                   ApplicationDataRepository applications,
                   InterviewPanelMemberDataRepository panelMembers) {
        this.jobPostings = jobPostings;
        this.requisitions = requisitions;
        this.applications = applications;
        this.panelMembers = panelMembers;
    }

    /** Requisitions they raised, or are assigned to as a recruiter or on the team. */
    public static Predicate<Requisition> requisitionsOf(String userId) {
        return requisition -> userId.equals(requisition.getCreatedBy())
                || contains(requisition.getAssignedRecruiterIds(), userId)
                || contains(requisition.getTeamMemberIds(), userId);
    }

    public Predicate<JobPosting> postingFilter(String userId) {
        Set<String> requisitionIds = requisitions.findAll().stream()
                .filter(requisitionsOf(userId))
                .map(Requisition::getId)
                .collect(Collectors.toSet());
        return posting -> posting.isRaisedBy(userId)
                || (posting.getRequisitionId() != null && requisitionIds.contains(posting.getRequisitionId()));
    }

    public List<JobPosting> postingsOf(String userId) {
        return jobPostings.findAll().stream().filter(postingFilter(userId)).toList();
    }

    public Set<String> applicationIdsOf(String userId) {
        return postingsOf(userId).stream()
                .flatMap(posting -> applications.findByJobPostingIdOrderBySubmittedAtDesc(posting.getId()).stream())
                .map(Application::getId)
                .collect(Collectors.toSet());
    }

    public Predicate<Application> applicationsOf(String userId) {
        Set<String> postingIds = postingsOf(userId).stream().map(JobPosting::getId).collect(Collectors.toSet());
        return application -> {
            String postingId = postingIdOf(application);
            return postingId != null && postingIds.contains(postingId);
        };
    }

    static String postingIdOf(Application application) {
        return application.getJobPostingId() != null ? application.getJobPostingId()
                : application.getJobPosting() != null ? application.getJobPosting().getId() : null;
    }

    public Predicate<Interview> interviewsOf(String userId) {
        return interviewsOf(userId, applicationIdsOf(userId), panelInterviewIdsOf(userId));
    }

    /** The interviews this person holds a panel seat on (register #90). */
    private Set<String> panelInterviewIdsOf(String userId) {
        return panelMembers.findByUserId(userId).stream()
                .map(InterviewPanelMember::getInterviewId)
                .collect(Collectors.toSet());
    }

    public Predicate<Offer> offersOf(String userId) {
        return offersOf(userId, applicationIdsOf(userId));
    }

    /**
     * Theirs if they booked it, lead it, own the application, <em>or sit on the panel</em>.
     *
     * <p>Panel membership was missing, so "mine" dropped interviews a person was genuinely on
     * whenever somebody else was named lead — which is the normal shape of a panel. Scoping an
     * interviewer to their own work without this would have hidden their own interviews from them.
     */
    static Predicate<Interview> interviewsOf(String userId, Set<String> applicationIds,
                                             Set<String> panelInterviewIds) {
        return interview -> userId.equals(interview.getCreatedBy())
                || userId.equals(interview.getInterviewerId())
                || (interview.getId() != null && panelInterviewIds.contains(interview.getId()))
                || (interview.getApplicationId() != null && applicationIds.contains(interview.getApplicationId()));
    }

    static Predicate<Offer> offersOf(String userId, Set<String> applicationIds) {
        return offer -> userId.equals(offer.getCreatedBy())
                || (offer.getApplication() != null && offer.getApplication().getId() != null
                        && applicationIds.contains(offer.getApplication().getId()));
    }

    /** One page of the records that pass, with the total counted over all of them. */
    static <T> Page<T> page(List<T> all, Predicate<T> own, Pageable pageable) {
        List<T> kept = all.stream().filter(own).toList();
        int start = (int) Math.min(pageable.getOffset(), kept.size());
        int end = Math.min(start + pageable.getPageSize(), kept.size());
        return new PageImpl<>(new java.util.ArrayList<>(kept.subList(start, end)), pageable, kept.size());
    }

    private static boolean contains(List<String> ids, String userId) {
        return ids != null && ids.contains(userId);
    }
}
