package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ApplicationStatus;
import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Offer;
import com.arthmatic.shumelahire.entity.OfferStatus;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.OfferDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import com.arthmatic.shumelahire.security.ActorResolver;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * The "Your vacancies" filter on Applications, Interviews and Offers: the list is filtered before
 * it is paged, and the counts above it cover the same records.
 */
class OwnWorkListsTest {

    private static final String ME = "me";
    private static final Pageable FIRST_ONE = PageRequest.of(0, 1);

    private final ApplicationDataRepository applications = mock(ApplicationDataRepository.class);
    private final InterviewDataRepository interviews = mock(InterviewDataRepository.class);
    private final OfferDataRepository offers = mock(OfferDataRepository.class);
    private final OwnWork ownWork = ownWork();

    private final Application theirs = application("a-theirs", "theirs");
    private final Application mine1 = application("a-1", "mine");
    private final Application mine2 = application("a-2", "mine");

    private OwnWork ownWork() {
        JobPostingDataRepository postings = mock(JobPostingDataRepository.class);
        JobPosting mine = new JobPosting();
        mine.setId("mine");
        mine.setCreatedBy(ME);
        JobPosting other = new JobPosting();
        other.setId("theirs");
        other.setCreatedBy("colleague");
        when(postings.findAll()).thenReturn(List.of(other, mine));
        return new OwnWork(postings, mock(RequisitionDataRepository.class), applications);
    }

    @BeforeEach
    void setUp() {
        when(applications.findByJobPostingIdOrderBySubmittedAtDesc("mine")).thenReturn(List.of(mine1, mine2));
        when(applications.findByJobPostingIdOrderBySubmittedAtDesc("theirs")).thenReturn(List.of(theirs));
    }

    @Test
    @DisplayName("Applications: someone else's at the top does not use up the first page")
    void applicationsAreFilteredBeforePaging() {
        // Pages the way the real repository does, so filtering after the cut would return nothing.
        when(applications.findAll(any(Pageable.class))).thenAnswer(call ->
                cut(List.of(theirs, mine1, mine2), call.getArgument(0)));
        when(applications.findByStatusOrderBySubmittedAtDesc(any())).thenReturn(List.of());
        when(applications.findByStatusOrderBySubmittedAtDesc(ApplicationStatus.SUBMITTED))
                .thenReturn(List.of(theirs, mine1, mine2));
        ApplicationService service = new ApplicationService(applications, null, null, null);
        ReflectionTestUtils.setField(service, "ownWork", ownWork);
        ReflectionTestUtils.setField(service, "applicationLifecycleGuard", mock(ApplicationLifecycleGuard.class));

        var own = service.searchApplications(null, null, null, FIRST_ONE, ME);
        assertEquals("a-1", own.getContent().get(0).getId());
        assertEquals(2, own.getTotalElements());
        assertEquals(2, service.summary(ME).getTotal());

        assertEquals(3, service.searchApplications(null, null, null, FIRST_ONE).getTotalElements());
        assertEquals(3, service.summary().getTotal());
    }

    @Test
    @DisplayName("Interviews: my vacancies', and any I lead")
    void interviews() {
        List<Interview> all = List.of(interview("a-theirs", null), interview("a-1", null), interview("a-theirs", ME));
        when(interviews.findAll()).thenReturn(all);
        when(interviews.searchInterviews(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(call -> cut(all, call.getArgument(7)));
        InterviewService service = new InterviewService();
        ReflectionTestUtils.setField(service, "interviewRepository", interviews);
        ReflectionTestUtils.setField(service, "applicationRepository", applications);
        ReflectionTestUtils.setField(service, "ownWork", ownWork);

        assertEquals(2, service.searchInterviews(null, null, null, null, null, null, null, FIRST_ONE, ME).getTotalElements());
        assertEquals(2, service.summary(ME).getTotal());
        assertEquals(3, service.summary().getTotal());
    }

    @Test
    @DisplayName("Offers: my vacancies', and any I prepared")
    void offers() {
        List<Offer> all = List.of(offer("a-theirs", "colleague"), offer("a-2", "colleague"), offer("a-theirs", ME));
        when(offers.findAll()).thenReturn(all);
        when(offers.searchOffers(any(), any(), any(), any(), any(), any(), any(), any(), any(), any()))
                .thenAnswer(call -> cut(all, call.getArgument(9)));
        OfferService service = new OfferService();
        ReflectionTestUtils.setField(service, "offerRepository", offers);
        ReflectionTestUtils.setField(service, "applicationRepository", applications);
        ReflectionTestUtils.setField(service, "ownWork", ownWork);

        assertEquals(2, service.searchOffers(null, null, null, null, null, null, null, null, null, FIRST_ONE, ME)
                .getTotalElements());
        assertEquals(2, service.summary(ME).getTotal());
        assertEquals(3, service.summary().getTotal());
    }

    @Test
    @DisplayName("Someone who cannot be matched to a user is refused, not shown everyone's")
    void unknownCallerIsRefused() {
        ActorResolver resolver = new ActorResolver(mock(UserDataRepository.class));
        assertNull(resolver.ownerFilter(false, null));
        assertThrows(AccessDeniedException.class, () -> resolver.ownerFilter(true, null));
    }

    private static <T> PageImpl<T> cut(List<T> all, Pageable page) {
        int start = (int) Math.min(page.getOffset(), all.size());
        int end = Math.min(start + page.getPageSize(), all.size());
        return new PageImpl<>(new ArrayList<>(all.subList(start, end)), page, all.size());
    }

    private static Application application(String id, String postingId) {
        Application application = new Application();
        application.setId(id);
        application.setJobPostingId(postingId);
        application.setStatus(ApplicationStatus.SUBMITTED);
        return application;
    }

    private static Interview interview(String applicationId, String lead) {
        Interview interview = new Interview();
        interview.setApplicationId(applicationId);
        interview.setInterviewerId(lead);
        interview.setStatus(InterviewStatus.CANCELLED);
        return interview;
    }

    private static Offer offer(String applicationId, String createdBy) {
        Offer offer = new Offer();
        offer.setStatus(OfferStatus.DRAFT);
        offer.setCreatedBy(createdBy);
        offer.setApplication(application(applicationId, null));
        return offer;
    }
}
