package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.JobPostingResponse;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@code getMyJobPostings} — the additive "mine" view alongside {@link JobPostingService#getPublishedJobs},
 * which stays tenant-wide for every role. Same join {@code ShortlistingService.getMyShortlistedCandidates}
 * already uses.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JobPostingMyPostingsTest {

    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private RequisitionDataRepository requisitionRepository;

    @InjectMocks
    private JobPostingService service;

    private Requisition requisition(String id) {
        Requisition r = new Requisition();
        r.setId(id);
        r.setHiringManagerId("hm-1");
        return r;
    }

    private JobPosting posting(String id, String requisitionId, String title) {
        JobPosting p = new JobPosting();
        p.setId(id);
        p.setRequisitionId(requisitionId);
        p.setTitle(title);
        return p;
    }

    @Test
    @DisplayName("No requisitions owned by this Hiring Manager skips the job postings lookup entirely")
    void noRequisitionsSkipsJobPostingLookup() {
        when(requisitionRepository.findByHiringManagerId("hm-1")).thenReturn(List.of());

        List<JobPostingResponse> result = service.getMyJobPostings("hm-1");

        assertThat(result).isEmpty();
        verifyNoInteractions(jobPostingRepository);
    }

    @Test
    @DisplayName("Returns every job posting linked to a requisition this Hiring Manager owns")
    void returnsPostingsAcrossOwnedRequisitions() {
        when(requisitionRepository.findByHiringManagerId("hm-1"))
                .thenReturn(List.of(requisition("req-1"), requisition("req-2")));
        when(jobPostingRepository.findByRequisitionIdIn(List.of("req-1", "req-2")))
                .thenReturn(List.of(
                        posting("job-1", "req-1", "Investment Analyst"),
                        posting("job-2", "req-2", "Credit Risk Manager")));

        List<JobPostingResponse> result = service.getMyJobPostings("hm-1");

        assertThat(result).extracting(JobPostingResponse::getId).containsExactlyInAnyOrder("job-1", "job-2");
    }
}
