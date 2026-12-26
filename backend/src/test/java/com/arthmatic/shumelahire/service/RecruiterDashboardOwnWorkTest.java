package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.PipelineAnalyticsResponse;
import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.JobPostingStatus;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferStatus;
import com.arthmatic.shumelahire.entity.PipelineStage;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewPanelMemberDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The recruiter dashboard limited to one recruiter's own work. */
class RecruiterDashboardOwnWorkTest {

    private static final String ME = "me";

    private final JobPostingDataRepository postings = mock(JobPostingDataRepository.class);
    private final RequisitionDataRepository requisitions = mock(RequisitionDataRepository.class);
    private final ApplicationDataRepository applications = mock(ApplicationDataRepository.class);
    private final InterviewDataRepository interviews = mock(InterviewDataRepository.class);
    private final OfferDataRepository offers = mock(OfferDataRepository.class);
    private final PipelineService pipeline = mock(PipelineService.class);
    private final OwnWork ownWork = new OwnWork(postings, requisitions, applications, noPanels());
    private final RecruiterDashboardService service = new RecruiterDashboardService(null, null, null, null,
            pipeline, offers, applications, interviews, ownWork);

    private final Application onMine = application("a-mine", "posted-by-me");
    private final Application onMyRequisition = application("a-req", "from-my-requisition");
    private final Application onTheirs = application("a-theirs", "someone-elses");

    @BeforeEach
    void setUp() {
        Requisition requisition = new Requisition();
        requisition.setId("my-req");
        requisition.setCreatedBy(ME);
        Requisition theirs = new Requisition();
        theirs.setId("their-req");
        theirs.setCreatedBy("colleague");
        theirs.setAssignedRecruiterIds(List.of("someone"));
        theirs.setTeamMemberIds(List.of("someone"));
        when(requisitions.findAll()).thenReturn(List.of(requisition, theirs));
        when(postings.findAll()).thenReturn(List.of(
                posting("posted-by-me", ME, null),
                posting("from-my-requisition", "colleague", "my-req"),
                posting("someone-elses", "colleague", "their-req"),
                posting("no-requisition", "colleague", null)));
        when(applications.findByJobPostingIdOrderBySubmittedAtDesc("posted-by-me")).thenReturn(List.of(onMine));
        when(applications.findByJobPostingIdOrderBySubmittedAtDesc("from-my-requisition")).thenReturn(List.of(onMyRequisition));
        when(applications.findByJobPostingIdOrderBySubmittedAtDesc("someone-elses")).thenReturn(List.of(onTheirs));
        when(interviews.findAll()).thenReturn(List.of());
        when(offers.findAll()).thenReturn(List.of());
    }

    @Test
    @DisplayName("Counts vacancies I posted or whose requisition I raised, and their applications")
    void countsOnlyWhatIRaised() {
        var overview = service.overviewFor(ME);

        assertEquals(2, overview.getOpenAdverts());
        assertEquals(2, overview.getApplications());
        assertEquals(2, overview.getUnscreened());
        assertEquals(1, overview.getApplicationsLast7Days());
    }

    @Test
    @DisplayName("In process, at offer and hired this year, by when the Hired stage was entered")
    void countsWhereCandidatesAre() {
        LocalDateTime now = LocalDateTime.now();
        Application thisYear = at(ApplicationStatus.HIRED);
        thisYear.setPipelineStage(PipelineStage.HIRED);
        thisYear.setPipelineStageEnteredAt(now);
        Application lastYear = at(ApplicationStatus.HIRED);
        lastYear.setPipelineStage(PipelineStage.HIRED);
        lastYear.setPipelineStageEnteredAt(now.minusYears(1));
        lastYear.setUpdatedAt(now);
        // A bulk status change leaves the stage behind.
        Application bulk = at(ApplicationStatus.HIRED);
        bulk.setPipelineStage(PipelineStage.OFFER_ACCEPTED);
        bulk.setPipelineStageEnteredAt(now.minusYears(1));
        bulk.setUpdatedAt(now);
        when(applications.findByJobPostingIdOrderBySubmittedAtDesc("posted-by-me")).thenReturn(List.of(
                at(ApplicationStatus.SCREENING), at(ApplicationStatus.REFERENCE_CHECK), at(ApplicationStatus.OFFERED),
                at(ApplicationStatus.REJECTED), thisYear, lastYear, bulk));

        var overview = service.overviewFor(ME);

        assertEquals(2, overview.getInProcess());
        assertEquals(1, overview.getAtOffer());
        assertEquals(3, overview.getHired());
        assertEquals(2, overview.getHiredThisYear());
    }

    private static Application at(ApplicationStatus status) {
        Application application = application("a-" + status, "posted-by-me");
        application.setStatus(status);
        return application;
    }

    @Test
    @DisplayName("Being an assigned recruiter, or on the team, makes a colleague's vacancy mine too")
    void countsWhatIAmAssignedTo() {
        Requisition assigned = new Requisition();
        assigned.setId("their-req");
        assigned.setCreatedBy("colleague");
        when(requisitions.findAll()).thenReturn(List.of(assigned));
        assertEquals(Set.of("a-mine"), ownWork.applicationIdsOf(ME));

        assigned.setAssignedRecruiterIds(List.of("someone", ME));
        assertEquals(Set.of("a-mine", "a-theirs"), ownWork.applicationIdsOf(ME));

        assigned.setAssignedRecruiterIds(null);
        assigned.setTeamMemberIds(List.of(ME));
        assertEquals(Set.of("a-mine", "a-theirs"), ownWork.applicationIdsOf(ME));
    }

    @Test
    @DisplayName("Offers and interviews follow the vacancy, or whoever created them")
    void offersAndInterviewsFollowTheVacancy() {
        when(offers.findAll()).thenReturn(List.of(
                offer("a-mine", "colleague"), offer("a-theirs", "colleague"), offer("a-theirs", ME)));
        List<Interview> all = List.of(
                interview("a-req", "colleague"), interview("a-theirs", "colleague"), interview("a-theirs", ME));
        when(interviews.findAll()).thenReturn(all);

        var overview = service.overviewFor(ME);

        assertEquals(2, overview.getOffersLapsed());
        assertEquals(2, overview.getInterviewsAwaitingFeedback());
    }

    @Test
    @DisplayName("The funnel is limited to the same applications, and failing does not lose the counts")
    void funnelIsLimitedToo() {
        when(pipeline.getPipelineAnalytics(any(), any(), eq(Set.of("a-mine", "a-req"))))
                .thenReturn(new PipelineAnalyticsResponse());
        assertTrue(service.overviewFor(ME).isPipelineAvailable());

        when(pipeline.getPipelineAnalytics(any(), any(), any())).thenThrow(new IllegalStateException("index"));
        var overview = service.overviewFor(ME);
        assertEquals(false, overview.isPipelineAvailable());
        assertEquals(2, overview.getApplications());
    }

    @Test
    @DisplayName("The application search keeps, pages and totals only my vacancies' applications")
    void searchIsLimited() {
        ApplicationManagementService search = new ApplicationManagementService(applications, null, null, requisitions, postings);
        ReflectionTestUtils.setField(search, "ownWork", ownWork);
        when(applications.searchApplicationsFiltered(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(List.of(onTheirs, onMine, onMyRequisition, application("a-unlinked", null)));

        var mine = search.searchApplications(null, null, null, null, null, null, null, null,
                "submittedAt", "desc", PageRequest.of(0, 1), ME);
        assertEquals(2, mine.getTotalElements());
        assertEquals("a-mine", mine.getContent().get(0).getId());

        var everyone = search.searchApplications(null, null, null, null, null, null, null, null,
                "submittedAt", "desc", PageRequest.of(0, 5));
        assertEquals(4, everyone.getTotalElements());
    }

    private static JobPosting posting(String id, String createdBy, String requisitionId) {
        JobPosting posting = new JobPosting();
        posting.setId(id);
        posting.setCreatedBy(createdBy);
        posting.setRequisitionId(requisitionId);
        posting.setStatus(JobPostingStatus.PUBLISHED);
        return posting;
    }

    private static Application application(String id, String postingId) {
        Application application = new Application();
        application.setId(id);
        application.setJobPostingId(postingId);
        application.setStatus(ApplicationStatus.SUBMITTED);
        application.setSubmittedAt(LocalDateTime.now().minusDays("a-mine".equals(id) ? 2 : 30));
        return application;
    }

    private static Offer offer(String applicationId, String createdBy) {
        Offer offer = new Offer();
        offer.setStatus(OfferStatus.EXPIRED);
        offer.setCreatedBy(createdBy);
        offer.setApplication(application(applicationId, null));
        return offer;
    }

    private static Interview interview(String applicationId, String createdBy) {
        Interview interview = mock(Interview.class);
        when(interview.getApplicationId()).thenReturn(applicationId);
        when(interview.getCreatedBy()).thenReturn(createdBy);
        when(interview.requiresFeedback()).thenReturn(true);
        return interview;
    }

    /** No panel seats: these cases are about postings and applications, not interview panels. */
    private static InterviewPanelMemberDataRepository noPanels() {
        InterviewPanelMemberDataRepository repo = mock(InterviewPanelMemberDataRepository.class);
        when(repo.findByUserId(org.mockito.ArgumentMatchers.anyString())).thenReturn(java.util.List.of());
        return repo;
    }
}
