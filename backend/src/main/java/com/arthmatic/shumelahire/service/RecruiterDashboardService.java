package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.PipelineAnalyticsResponse;
import com.arthmatic.shumelahire.dto.RecruiterDashboardResponse;
import com.arthmatic.shumelahire.dto.ApplicationSummaryResponse;
import com.arthmatic.shumelahire.dto.InterviewSummaryResponse;
import com.arthmatic.shumelahire.dto.JobPostingSummaryResponse;
import com.arthmatic.shumelahire.dto.OfferSummaryResponse;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * The recruitment overview, composed from the summaries each page already uses.
 *
 * <p><b>Composed, not recomputed.</b> Every count here comes from the same {@code summary()} method
 * the corresponding page calls, so the dashboard cannot quote a different number from the screen it
 * links to. A dashboard that disagrees with the pages beneath it is worse than one that shows
 * nothing.
 *
 * <p><b>Pipeline analytics are allowed to fail without taking the page with them.</b> They read a
 * date-ranged index and are the one part of this response that can be slow or unavailable; the rest
 * are counts. A failure there sets {@code pipelineAvailable = false} so the client can say the
 * funnel is unavailable while still showing the figures it does have — rather than the page
 * rendering zeros for everything, which is what it did before.
 */
@Service
public class RecruiterDashboardService {

    private static final Logger logger = LoggerFactory.getLogger(RecruiterDashboardService.class);

    /** The window the pipeline funnel describes. A quarter is what the page's heading claims. */
    private static final int PIPELINE_WINDOW_DAYS = 90;

    private final JobPostingService jobPostingService;
    private final ApplicationService applicationService;
    private final InterviewService interviewService;
    private final OfferService offerService;
    private final PipelineService pipelineService;
    private final OfferDataRepository offerRepository;
    private final ApplicationDataRepository applicationRepository;
    private final InterviewDataRepository interviewRepository;
    private final OwnWork ownWork;

    public RecruiterDashboardService(JobPostingService jobPostingService,
                                     ApplicationService applicationService,
                                     InterviewService interviewService,
                                     OfferService offerService,
                                     PipelineService pipelineService,
                                     OfferDataRepository offerRepository,
                                     ApplicationDataRepository applicationRepository,
                                     InterviewDataRepository interviewRepository,
                                     OwnWork ownWork) {
        this.jobPostingService = jobPostingService;
        this.applicationService = applicationService;
        this.interviewService = interviewService;
        this.offerService = offerService;
        this.pipelineService = pipelineService;
        this.offerRepository = offerRepository;
        this.applicationRepository = applicationRepository;
        this.interviewRepository = interviewRepository;
        this.ownWork = ownWork;
    }

    public RecruiterDashboardResponse overview() {
        LocalDateTime now = LocalDateTime.now();

        PipelineAnalyticsResponse pipeline = pipelineOrNull(
                () -> pipelineService.getPipelineAnalytics(now.minusDays(PIPELINE_WINDOW_DAYS), now));

        RecruiterDashboardResponse overview = RecruiterDashboardResponse.from(
                jobPostingService.summary(),
                applicationService.summary(),
                interviewService.summary(),
                offerService.summary(),
                offerRepository.findAll(),
                pipeline,
                applicationRepository.countBySubmittedAtBetween(now.minusDays(7), now));
        overview.setHiredThisYear(RecruiterDashboardResponse.hiredInYearOf(now,
                applicationRepository.findByStatusOrderBySubmittedAtDesc(ApplicationStatus.HIRED)));
        return overview;
    }

    /**
     * The same overview, limited to the vacancies this person raised or is assigned to and what followed from them,
     * plus any interview or offer they created on someone else's vacancy.
     *
     * <p>Counted by the same {@code from} methods as {@link #overview()}, so an advert or an offer
     * means the same thing whether or not the filter is on.
     */
    public RecruiterDashboardResponse overviewFor(String userId) {
        LocalDateTime now = LocalDateTime.now();
        List<JobPosting> postings = ownWork.postingsOf(userId);

        Map<ApplicationStatus, List<Application>> byStatus = new EnumMap<>(ApplicationStatus.class);
        for (ApplicationStatus status : ApplicationStatus.values()) {
            byStatus.put(status, new ArrayList<>());
        }
        for (JobPosting posting : postings) {
            for (Application application : applicationRepository.findByJobPostingIdOrderBySubmittedAtDesc(posting.getId())) {
                if (application.getStatus() != null) {
                    byStatus.get(application.getStatus()).add(application);
                }
            }
        }
        List<Application> applications = byStatus.values().stream().flatMap(List::stream).toList();
        Set<String> applicationIds = applications.stream().map(Application::getId).collect(Collectors.toSet());

        // Through the instance, not the static two-arg form: that one cannot see panel seats, and a
        // recruiter sitting on a panel owns that interview the same as one they booked.
        List<Interview> interviews = interviewRepository.findAll().stream()
                .filter(ownWork.interviewsOf(userId))
                .toList();
        List<Offer> offers = offerRepository.findAll().stream()
                .filter(OwnWork.offersOf(userId, applicationIds))
                .toList();
        long lastSevenDays = applications.stream()
                .filter(a -> a.getSubmittedAt() != null
                        && !a.getSubmittedAt().isBefore(now.minusDays(7)) && !a.getSubmittedAt().isAfter(now))
                .count();

        RecruiterDashboardResponse overview = RecruiterDashboardResponse.from(
                JobPostingSummaryResponse.from(postings, now),
                ApplicationSummaryResponse.from(byStatus, now),
                InterviewSummaryResponse.from(interviews, now),
                OfferSummaryResponse.from(offers, now),
                offers,
                pipelineOrNull(() -> pipelineService.getPipelineAnalytics(
                        now.minusDays(PIPELINE_WINDOW_DAYS), now, applicationIds)),
                lastSevenDays);
        overview.setHiredThisYear(
                RecruiterDashboardResponse.hiredInYearOf(now, byStatus.get(ApplicationStatus.HIRED)));
        return overview;
    }

    private static PipelineAnalyticsResponse pipelineOrNull(Supplier<PipelineAnalyticsResponse> read) {
        try {
            return read.get();
        } catch (RuntimeException e) {
            // Logged rather than swallowed. The page reports the funnel as unavailable; everything
            // else on the response is still true.
            logger.warn("Pipeline analytics unavailable for the dashboard: {}", e.getMessage());
            return null;
        }
    }
}
