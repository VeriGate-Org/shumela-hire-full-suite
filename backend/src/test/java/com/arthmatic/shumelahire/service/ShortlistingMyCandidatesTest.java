package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.ShortlistScore;
import com.arthmatic.shumelahire.repository.ApplicationDataRepository;
import com.arthmatic.shumelahire.repository.ApplicantDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.ShortlistScoreDataRepository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * {@code getMyShortlistedCandidates} — the cross-requisition view the Hiring Manager dashboard
 * shows, joining Requisition (by {@code hiringManagerId}) → JobPosting (by {@code requisitionId})
 * → ShortlistScore (shortlisted only), none of which share a direct index.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ShortlistingMyCandidatesTest {

    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private ShortlistScoreDataRepository shortlistScoreRepository;
    @Mock private ApplicantDataRepository applicantRepository;
    @Mock private ApplicationDataRepository applicationRepository;

    private ShortlistingService service;

    @BeforeEach
    void setUp() {
        service = new ShortlistingService();
        ReflectionTestUtils.setField(service, "requisitionRepository", requisitionRepository);
        ReflectionTestUtils.setField(service, "jobPostingRepository", jobPostingRepository);
        ReflectionTestUtils.setField(service, "shortlistScoreRepository", shortlistScoreRepository);
        ReflectionTestUtils.setField(service, "applicantRepository", applicantRepository);
        ReflectionTestUtils.setField(service, "applicationRepository", applicationRepository);
    }

    private Requisition requisition(String id) {
        Requisition r = new Requisition();
        r.setId(id);
        r.setHiringManagerId("hm-1");
        return r;
    }

    private JobPosting posting(String id, String requisitionId) {
        JobPosting p = new JobPosting();
        p.setId(id);
        p.setRequisitionId(requisitionId);
        return p;
    }

    private ShortlistScore score(String id, boolean shortlisted) {
        ShortlistScore s = new ShortlistScore();
        s.setId(id);
        s.setIsShortlisted(shortlisted);
        s.setTotalScore(80.0);
        Application app = new Application();
        app.setId("app-" + id);
        s.setApplication(app);
        return s;
    }

    @Test
    @DisplayName("No requisitions owned by this Hiring Manager means no scan of job postings at all")
    void noRequisitionsSkipsJobPostingLookup() {
        when(requisitionRepository.findByHiringManagerId("hm-1")).thenReturn(List.of());

        List<ShortlistScore> result = service.getMyShortlistedCandidates("hm-1");

        assertThat(result).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(jobPostingRepository);
    }

    @Test
    @DisplayName("Returns only the shortlisted candidates, across every job posting under every owned requisition")
    void returnsShortlistedCandidatesAcrossRequisitions() {
        when(requisitionRepository.findByHiringManagerId("hm-1"))
                .thenReturn(List.of(requisition("req-1"), requisition("req-2")));
        when(jobPostingRepository.findByRequisitionIdIn(List.of("req-1", "req-2")))
                .thenReturn(List.of(posting("job-1", "req-1"), posting("job-2", "req-2")));
        when(shortlistScoreRepository.findByJobPostingIdOrderByScore("job-1"))
                .thenReturn(List.of(score("s1", true), score("s2", false)));
        when(shortlistScoreRepository.findByJobPostingIdOrderByScore("job-2"))
                .thenReturn(List.of(score("s3", true)));

        List<ShortlistScore> result = service.getMyShortlistedCandidates("hm-1");

        assertThat(result).extracting(ShortlistScore::getId).containsExactlyInAnyOrder("s1", "s3");
    }

    @Test
    @DisplayName("A requisition with no job postings yet contributes nothing, without erroring")
    void requisitionWithNoPostingsIsEmpty() {
        when(requisitionRepository.findByHiringManagerId("hm-1")).thenReturn(List.of(requisition("req-1")));
        when(jobPostingRepository.findByRequisitionIdIn(List.of("req-1"))).thenReturn(List.of());

        List<ShortlistScore> result = service.getMyShortlistedCandidates("hm-1");

        assertThat(result).isEmpty();
        org.mockito.Mockito.verifyNoInteractions(shortlistScoreRepository);
    }
}
