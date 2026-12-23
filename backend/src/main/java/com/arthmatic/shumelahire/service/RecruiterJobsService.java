package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.RecruiterJobsResponse;
import com.arthmatic.shumelahire.dto.RecruiterJobsResponse.Advert;
import com.arthmatic.shumelahire.dto.RecruiterJobsResponse.Candidates;
import com.arthmatic.shumelahire.dto.RecruiterJobsResponse.Job;
import com.arthmatic.shumelahire.dto.RecruiterJobsResponse.TimeToHire;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.JobPostingStatus;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.RequisitionKpiBucket;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.service.kpi.TimeToHireKpiService;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** The recruiter dashboard's job list: each open vacancy, who is in it, and whether it is late. */
@Service
public class RecruiterJobsService {

    /** An advert without a requisition is an open job while it is in one of these. */
    private static final Set<JobPostingStatus> LIVE_ADVERT = EnumSet.of(JobPostingStatus.PENDING_APPROVAL,
            JobPostingStatus.APPROVED, JobPostingStatus.PUBLISHED, JobPostingStatus.UNPUBLISHED);

    private final RequisitionDataRepository requisitionRepository;
    private final JobPostingDataRepository jobPostingRepository;
    private final ApplicationDataRepository applicationRepository;
    private final TimeToHireKpiService timeToHireKpiService;
    private final OwnWork ownWork;

    public RecruiterJobsService(RequisitionDataRepository requisitionRepository,
                                JobPostingDataRepository jobPostingRepository,
                                ApplicationDataRepository applicationRepository,
                                TimeToHireKpiService timeToHireKpiService,
                                OwnWork ownWork) {
        this.requisitionRepository = requisitionRepository;
        this.jobPostingRepository = jobPostingRepository;
        this.applicationRepository = applicationRepository;
        this.timeToHireKpiService = timeToHireKpiService;
        this.ownWork = ownWork;
    }

    /** When {@code ownerId} is given, only that person's own (see {@link OwnWork}). */
    public RecruiterJobsResponse jobs(String ownerId) {
        LocalDateTime now = LocalDateTime.now();
        List<Requisition> requisitions = requisitionRepository.findAll();
        List<JobPosting> postings = ownerId == null ? jobPostingRepository.findAll() : ownWork.postingsOf(ownerId);
        List<Requisition> counted = ownerId == null ? requisitions
                : requisitions.stream().filter(OwnWork.requisitionsOf(ownerId)).toList();

        Map<String, List<JobPosting>> postingsByRequisition = postings.stream()
                .filter(posting -> posting.getRequisitionId() != null)
                .collect(Collectors.groupingBy(JobPosting::getRequisitionId));
        Set<String> known = requisitions.stream().map(Requisition::getId).collect(Collectors.toSet());
        // Someone who only posted the advert still has the job, though the requisition is a colleague's.
        Set<String> listed = counted.stream().map(Requisition::getId).collect(Collectors.toCollection(HashSet::new));
        listed.addAll(postingsByRequisition.keySet());

        List<Requisition> openRequisitions = requisitions.stream()
                .filter(requisition -> listed.contains(requisition.getId()))
                .filter(requisition -> requisition.getStatus() == RequisitionStatus.APPROVED
                        && requisition.getFilledAt() == null)
                .toList();
        List<JobPosting> standalone = postings.stream()
                .filter(posting -> posting.getRequisitionId() == null || !known.contains(posting.getRequisitionId()))
                .filter(posting -> LIVE_ADVERT.contains(posting.getStatus()))
                .toList();

        List<JobPosting> shown = new ArrayList<>(standalone);
        openRequisitions.forEach(r -> shown.addAll(postingsByRequisition.getOrDefault(r.getId(), List.of())));
        Map<String, List<Application>> applications = applicationsByPosting(shown, ownerId == null);

        List<Job> jobs = new ArrayList<>();
        for (Requisition requisition : openRequisitions) {
            jobs.add(job(requisition, postingsByRequisition.getOrDefault(requisition.getId(), List.of()),
                    applications, now));
        }
        for (JobPosting posting : standalone) {
            jobs.add(job(null, List.of(posting), applications, now));
        }
        jobs.sort(Comparator.comparingInt(RecruiterJobsService::daysPastTarget).reversed()
                .thenComparing(Job::jobTitle, Comparator.nullsLast(String.CASE_INSENSITIVE_ORDER)));
        return new RecruiterJobsResponse(jobs, countTimeToHire(counted));
    }

    /** Negative while there is time left. A job with no target is after every job that has one. */
    private static int daysPastTarget(Job job) {
        return job.targetWorkingDays() == null || job.workingDaysElapsed() == null
                ? Integer.MIN_VALUE + 1 : job.workingDaysElapsed() - job.targetWorkingDays();
    }

    private Map<TimeToHire, Integer> countTimeToHire(List<Requisition> requisitions) {
        Map<TimeToHire, Integer> counts = new EnumMap<>(TimeToHire.class);
        for (TimeToHire state : TimeToHire.values()) {
            counts.put(state, 0);
        }
        requisitions.stream().map(this::timeToHire).filter(Objects::nonNull)
                .forEach(state -> counts.merge(state, 1, Integer::sum));
        return counts;
    }

    /** Null before approval and after rejection, when no clock is running. */
    private TimeToHire timeToHire(Requisition requisition) {
        RequisitionKpiBucket bucket = timeToHireKpiService.classify(requisition);
        if (bucket == null) {
            boolean filled = requisition.getStatus() == RequisitionStatus.APPROVED && requisition.getApprovedAt() != null
                    && requisition.getFilledAt() != null;
            return filled ? TimeToHire.TARGET_MET : null;
        }
        return switch (bucket) {
            case ON_TRACK -> TimeToHire.ON_TARGET;
            case ACTIVE_AND_MISSED -> TimeToHire.OVERDUE;
            case CLOSED_AFTER_MISSING -> TimeToHire.CLOSED_LATE;
            case NO_KPI_APPLIED -> TimeToHire.NO_TARGET;
        };
    }

    /** For everyone's jobs, one read per status costs less than one per advert. */
    private Map<String, List<Application>> applicationsByPosting(List<JobPosting> postings, boolean everyone) {
        Map<String, List<Application>> found = new HashMap<>();
        if (everyone) {
            for (ApplicationStatus status : ApplicationStatus.values()) {
                for (Application application : applicationRepository.findByStatusOrderBySubmittedAtDesc(status)) {
                    found.computeIfAbsent(OwnWork.postingIdOf(application), id -> new ArrayList<>()).add(application);
                }
            }
            return found;
        }
        for (JobPosting posting : postings) {
            found.put(posting.getId(),
                    applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc(posting.getId()));
        }
        return found;
    }

    private Job job(Requisition requisition, List<JobPosting> postings, Map<String, List<Application>> applications,
                    LocalDateTime now) {
        JobPosting newest = postings.stream()
                .max(Comparator.comparing(JobPosting::getCreatedAt, Comparator.nullsFirst(Comparator.naturalOrder())))
                .orElse(null);
        List<JobPosting> open = postings.stream().filter(posting -> posting.getStatus() == JobPostingStatus.PUBLISHED
                && (posting.getApplicationDeadline() == null || !posting.getApplicationDeadline().isBefore(now))).toList();
        boolean advertised = postings.stream().anyMatch(posting -> posting.getPublishedAt() != null
                || posting.getStatus() == JobPostingStatus.PUBLISHED);
        // One open advert without a date means the job has no closing date, whatever the others say.
        LocalDateTime closesAt = open.stream().anyMatch(posting -> posting.getApplicationDeadline() == null) ? null
                : open.stream().map(JobPosting::getApplicationDeadline).max(Comparator.naturalOrder()).orElse(null);
        LocalDateTime openedAt = requisition != null ? requisition.getApprovedAt() : newest.getPublishedAt();
        List<Application> candidates = postings.stream()
                .flatMap(posting -> applications.getOrDefault(posting.getId(), List.of()).stream()).toList();

        return new Job(
                requisition != null ? requisition.getId() : null,
                newest != null ? newest.getId() : null,
                requisition != null ? requisition.getJobTitle() : newest.getTitle(),
                requisition != null ? requisition.getDepartment() : newest.getDepartment(),
                requisition != null ? requisition.getJobGrade() : null,
                !open.isEmpty() ? Advert.OPEN : advertised ? Advert.CLOSED : Advert.NOT_ADVERTISED,
                closesAt,
                openedAt != null ? Math.max(0, ChronoUnit.DAYS.between(openedAt, now)) : null,
                requisition != null ? timeToHireKpiService.workingDaysElapsed(requisition) : null,
                requisition != null ? requisition.getTimeToHireTargetWorkingDays() : null,
                requisition != null ? timeToHire(requisition) : null,
                count(candidates));
    }

    /** Grouped as the Applications page groups its statuses, so a figure here matches the list there. */
    private static Candidates count(List<Application> applications) {
        Map<ApplicationStatus, Long> by = applications.stream()
                .filter(application -> application.getStatus() != null)
                .collect(Collectors.groupingBy(Application::getStatus, Collectors.counting()));
        return new Candidates(
                sum(by, ApplicationStatus.SUBMITTED),
                sum(by, ApplicationStatus.SCREENING),
                sum(by, ApplicationStatus.INTERVIEW_SCHEDULED, ApplicationStatus.INTERVIEW_COMPLETED,
                        ApplicationStatus.REFERENCE_CHECK),
                sum(by, ApplicationStatus.OFFER_PENDING, ApplicationStatus.OFFERED, ApplicationStatus.OFFER_ACCEPTED),
                sum(by, ApplicationStatus.HIRED),
                sum(by, ApplicationStatus.REJECTED, ApplicationStatus.WITHDRAWN, ApplicationStatus.OFFER_DECLINED));
    }

    private static long sum(Map<ApplicationStatus, Long> counts, ApplicationStatus... statuses) {
        long total = 0;
        for (ApplicationStatus status : statuses) {
            total += counts.getOrDefault(status, 0L);
        }
        return total;
    }
}
