package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.BatchPostRequest;
import com.arthmatic.shumelahire.dto.JobAdCreateRequest;
import com.arthmatic.shumelahire.dto.JobAdPublishRequest;
import com.arthmatic.shumelahire.entity.JobAd;
import com.arthmatic.shumelahire.entity.JobAdStatus;
import com.arthmatic.shumelahire.entity.JobBoardType;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.JobPostingStatus;
import com.arthmatic.shumelahire.repository.JobAdDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.service.jobboard.JobBoardConnectorRegistry;
import com.arthmatic.shumelahire.service.jobboard.ManualJobBoardConnector;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The routes to an advert other than approving its posting: job boards, and job ads directly. */
class AdvertisingNeedsApprovalTest {

    private final JobPostingDataRepository postings = mock(JobPostingDataRepository.class);
    private final ManualJobBoardConnector manual = mock(ManualJobBoardConnector.class);
    private final JobAdDataRepository ads = mock(JobAdDataRepository.class);
    private final JobBoardService boards = new JobBoardService();
    private final JobAdService jobAds = new JobAdService();
    private final JobPosting posting = new JobPosting();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(boards, "jobPostingRepository", postings);
        ReflectionTestUtils.setField(boards, "manualConnector", manual);
        ReflectionTestUtils.setField(boards, "connectorRegistry", mock(JobBoardConnectorRegistry.class));
        ReflectionTestUtils.setField(jobAds, "jobPostingRepository", postings);
        ReflectionTestUtils.setField(jobAds, "jobAdRepository", ads);
        posting.setId("p1");
        when(postings.findById("p1")).thenReturn(Optional.of(posting));
    }

    @Test
    @DisplayName("a posting that is not published cannot go to a job board, singly or in a batch")
    void boardsRefuseUnapproved() {
        BatchPostRequest.BoardSelection pnet = new BatchPostRequest.BoardSelection();
        pnet.setBoardType(JobBoardType.PNET);
        for (JobPostingStatus status : JobPostingStatus.values()) {
            if (status == JobPostingStatus.PUBLISHED) continue;
            posting.setStatus(status);
            assertThrows(IllegalStateException.class, () -> boards.postToBoard("p1", JobBoardType.PNET, null));
            assertThrows(IllegalStateException.class, () -> boards.postToMultipleBoards("p1", List.of(pnet)));
        }
        verify(manual, never()).post(any(), any(), any());

        posting.setStatus(JobPostingStatus.PUBLISHED);
        boards.postToBoard("p1", JobBoardType.PNET, null);
        verify(manual).post("p1", JobBoardType.PNET, null);
    }

    @Test
    @DisplayName("a job ad cannot be put live without a published posting behind it")
    void adsRefuseUnapproved() {
        JobAdCreateRequest create = new JobAdCreateRequest();
        create.setTitle("Analyst");
        create.setChannelInternal(true);
        create.setPublishImmediately(true);
        assertThrows(IllegalArgumentException.class, () -> jobAds.createJobAd(create));

        JobAd ad = new JobAd();
        ad.setId("a1");
        ad.setStatus(JobAdStatus.DRAFT);
        ad.setJobPostingId("p1");
        posting.setStatus(JobPostingStatus.PENDING_APPROVAL);
        when(ads.findById("a1")).thenReturn(Optional.of(ad));
        assertThrows(IllegalArgumentException.class, () -> jobAds.publishJobAd("a1", new JobAdPublishRequest()));
        verify(ads, never()).save(any());
    }
}
