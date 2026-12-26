package com.arthmatic.shumelahire.service;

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
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewPanelMemberDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.service.common.WorkingDayCalculator;
import com.arthmatic.shumelahire.service.kpi.TimeToHireKpiService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The recruiter dashboard's job list. */
class RecruiterJobsServiceTest {

    private static final String ME = "me";
    private static final LocalDateTime NOW = LocalDateTime.now();

    private final RequisitionDataRepository requisitions = mock(RequisitionDataRepository.class);
    private final JobPostingDataRepository postings = mock(JobPostingDataRepository.class);
    private final ApplicationDataRepository applications = mock(ApplicationDataRepository.class);
    private RecruiterJobsService service;

    @BeforeEach
    void setUp() {
        // Every day counts as a working day, so the figures below can be read off the dates.
        WorkingDayCalculator calendar = mock(WorkingDayCalculator.class);
        when(calendar.workingDaysBetween(any(), any())).thenAnswer(call ->
                (int) ChronoUnit.DAYS.between(call.<LocalDate>getArgument(0), call.<LocalDate>getArgument(1)));
        TimeToHireKpiService kpi = new TimeToHireKpiService();
        ReflectionTestUtils.setField(kpi, "workingDayCalculator", calendar);
        service = new RecruiterJobsService(requisitions, postings, applications, kpi,
                new OwnWork(postings, requisitions, applications, noPanels()));
    }

    @Test
    @DisplayName("Open jobs only, the furthest past target first, and those without a target last")
    void openJobsMostOverdueFirst() {
        Requisition filled = requisition("filled", ME, 10, 45);
        filled.setFilledAt(NOW);
        Requisition draft = requisition("draft", ME, 0, 45);
        draft.setStatus(RequisitionStatus.DRAFT);
        draft.setApprovedAt(null);
        when(requisitions.findAll()).thenReturn(List.of(requisition("none", ME, 90, null), requisition("early", ME, 5, 45),
                requisition("late", ME, 50, 45), requisition("later", ME, 60, 45), filled, draft));
        when(postings.findAll()).thenReturn(List.of());

        var response = service.jobs(null);

        assertEquals(List.of("later", "late", "early", "none"),
                response.jobs().stream().map(Job::requisitionId).toList());
        assertEquals(TimeToHire.OVERDUE, response.jobs().get(0).timeToHire());
        assertEquals(60, response.jobs().get(0).workingDaysElapsed());
        assertEquals(Advert.NOT_ADVERTISED, response.jobs().get(0).advert());
        assertEquals(Map.of(TimeToHire.ON_TARGET, 1, TimeToHire.TARGET_MET, 1, TimeToHire.OVERDUE, 2,
                TimeToHire.CLOSED_LATE, 0, TimeToHire.NO_TARGET, 1), response.timeToHire());
    }

    @Test
    @DisplayName("A job adds up every advert raised from its requisition, by stage")
    void candidatesAcrossAdverts() {
        when(requisitions.findAll()).thenReturn(List.of(requisition("r", ME, 5, 45)));
        JobPosting closed = posting("old", ME, "r", JobPostingStatus.CLOSED, -20);
        JobPosting open = posting("new", ME, "r", JobPostingStatus.PUBLISHED, 3);
        when(postings.findAll()).thenReturn(List.of(closed, open));
        List<Application> onOld = List.of(application("old", ApplicationStatus.REJECTED),
                application("old", ApplicationStatus.INTERVIEW_COMPLETED), application("old", ApplicationStatus.REFERENCE_CHECK));
        List<Application> onNew = List.of(application("new", ApplicationStatus.SUBMITTED),
                application("new", ApplicationStatus.OFFER_ACCEPTED));
        when(applications.findByJobPostingIdOrderBySubmittedAtDesc("old")).thenReturn(onOld);
        when(applications.findByJobPostingIdOrderBySubmittedAtDesc("new")).thenReturn(onNew);
        for (Application each : java.util.stream.Stream.concat(onOld.stream(), onNew.stream()).toList()) {
            when(applications.findByStatusOrderBySubmittedAtDesc(each.getStatus())).thenReturn(List.of(each));
        }

        Job mine = service.jobs(ME).jobs().get(0);
        assertEquals(new Candidates(1, 0, 2, 1, 0, 1), mine.candidates());
        assertEquals("new", mine.postingId());
        assertEquals(Advert.OPEN, mine.advert());
        assertEquals(open.getApplicationDeadline(), mine.closesAt());
        // Read a different way for everyone, with the same answer.
        assertEquals(mine, service.jobs(null).jobs().get(0));
    }

    @Test
    @DisplayName("Mine: my requisitions, and jobs I only posted the advert for")
    void onlyMine() {
        when(requisitions.findAll()).thenReturn(List.of(requisition("mine", ME, 5, 45),
                requisition("posted-by-me", "colleague", 5, 45), requisition("theirs", "colleague", 5, 45)));
        when(postings.findAll()).thenReturn(List.of(
                posting("p1", ME, "posted-by-me", JobPostingStatus.PUBLISHED, 3),
                posting("p2", "colleague", "theirs", JobPostingStatus.PUBLISHED, 3),
                posting("alone", ME, null, JobPostingStatus.PUBLISHED, -1),
                posting("alone-closed", ME, null, JobPostingStatus.CLOSED, -1)));

        var response = service.jobs(ME);

        assertEquals(List.of("mine", "posted-by-me", "alone"), response.jobs().stream().map(Job::jobTitle).toList());
        Job alone = response.jobs().get(2);
        assertNull(alone.requisitionId());
        assertNull(alone.timeToHire());
        assertEquals(Advert.CLOSED, alone.advert());
        // Time to hire counts requisitions, the same ones the Requisitions page counts.
        assertEquals(1, response.timeToHire().get(TimeToHire.ON_TARGET));
        assertEquals(4, service.jobs(null).jobs().size());
    }

    private static Requisition requisition(String id, String createdBy, int approvedDaysAgo, Integer target) {
        Requisition requisition = new Requisition();
        requisition.setId(id);
        requisition.setJobTitle(id);
        requisition.setCreatedBy(createdBy);
        requisition.setStatus(RequisitionStatus.APPROVED);
        requisition.setApprovedAt(NOW.minusDays(approvedDaysAgo));
        requisition.setTimeToHireTargetWorkingDays(target);
        return requisition;
    }

    private static JobPosting posting(String id, String createdBy, String requisitionId, JobPostingStatus status,
                                      int closesInDays) {
        JobPosting posting = new JobPosting();
        posting.setId(id);
        posting.setTitle(id);
        posting.setCreatedBy(createdBy);
        posting.setRequisitionId(requisitionId);
        posting.setStatus(status);
        posting.setCreatedAt(NOW.plusDays(closesInDays).minusDays(30));
        posting.setPublishedAt(NOW.plusDays(closesInDays).minusDays(30));
        posting.setApplicationDeadline(NOW.plusDays(closesInDays).plusHours(1));
        return posting;
    }

    private static Application application(String postingId, ApplicationStatus status) {
        Application application = new Application();
        application.setJobPostingId(postingId);
        application.setStatus(status);
        return application;
    }

    /** No panel seats: these cases are about postings and applications, not interview panels. */
    private static InterviewPanelMemberDataRepository noPanels() {
        InterviewPanelMemberDataRepository repo = mock(InterviewPanelMemberDataRepository.class);
        when(repo.findByUserId(org.mockito.ArgumentMatchers.anyString())).thenReturn(java.util.List.of());
        return repo;
    }
}
