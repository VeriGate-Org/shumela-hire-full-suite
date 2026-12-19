package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.EmploymentType;
import com.arthmatic.shumelahire.entity.JobAd;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.repository.JobAdDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApplicationJobDetailsResolverTest {

    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private JobAdDataRepository jobAdRepository;
    @InjectMocks private ApplicationJobDetailsResolver resolver;

    @Test
    void postingSuppliesTheJobAndTheAdvertTheClosingDate() {
        JobPosting posting = new JobPosting();
        posting.setTitle("Communications Specialist");
        posting.setDepartment("Marketing");
        posting.setLocation("Sandton");
        posting.setEmploymentType(EmploymentType.FULL_TIME);
        posting.setDescription("Lead our communications.");
        JobAd ad = new JobAd();
        ad.setClosingDate(LocalDate.of(2027, 1, 31));
        when(jobPostingRepository.findById("p1")).thenReturn(Optional.of(posting));
        when(jobAdRepository.findByJobPostingId("p1")).thenReturn(Optional.of(ad));

        ApplicationJobDetailsResolver.JobDetails job = resolver.resolve("p1");

        assertThat(job.title()).isEqualTo("Communications Specialist");
        assertThat(job.department()).isEqualTo("Marketing");
        assertThat(job.location()).isEqualTo("Sandton");
        assertThat(job.employmentType()).isEqualTo("FULL_TIME");
        assertThat(job.description()).isEqualTo("Lead our communications.");
        assertThat(job.closingDate()).isEqualTo(LocalDate.of(2027, 1, 31));
    }

    @Test
    void advertAloneStillNamesTheJobWithItsBodyAsPlainText() {
        JobAd ad = new JobAd();
        ad.setTitle("Financial Controller");
        ad.setLocation("Johannesburg");
        ad.setHtmlBody("<p>Own the <b>month-end</b> close.</p><ul><li>CA(SA)</li></ul>");
        when(jobPostingRepository.findById("ad-1")).thenReturn(Optional.empty());
        when(jobAdRepository.findByJobPostingId("ad-1")).thenReturn(Optional.empty());
        when(jobAdRepository.findById("ad-1")).thenReturn(Optional.of(ad));

        ApplicationJobDetailsResolver.JobDetails job = resolver.resolve("ad-1");

        assertThat(job.title()).isEqualTo("Financial Controller");
        assertThat(job.location()).isEqualTo("Johannesburg");
        assertThat(job.description()).isEqualTo("Own the month-end close.\nCA(SA)");
    }

    @Test
    void unknownJobOrFailingLookupGivesEmptyDetailsRatherThanAnError() {
        when(jobPostingRepository.findById("x")).thenThrow(new RuntimeException("dynamo down"));
        assertThat(resolver.resolve("x").title()).isNull();
        assertThat(resolver.resolve(null).title()).isNull();
    }
}
