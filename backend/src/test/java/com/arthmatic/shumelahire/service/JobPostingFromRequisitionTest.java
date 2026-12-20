package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.BatchPostRequest;
import com.arthmatic.shumelahire.dto.JobPostingResponse;
import com.arthmatic.shumelahire.entity.EmploymentType;
import com.arthmatic.shumelahire.entity.ExperienceLevel;
import com.arthmatic.shumelahire.entity.JobBoardType;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.JobPostingStatus;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.UserDataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A job posting is raised from an approved requisition and published in one step: every field comes
 * from the requisition, the requisition's approval stands in for the posting's own, and the chosen
 * channels decide where it is advertised.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class JobPostingFromRequisitionTest {

    @Mock private JobPostingDataRepository jobPostingRepository;
    @Mock private AuditLogService auditLogService;
    @Mock private JobViewLedger jobViewLedger;
    @Mock private JobAdSyncService jobAdSyncService;
    @Mock private NotificationService notificationService;
    @Mock private RequisitionDataRepository requisitionRepository;
    @Mock private UserDataRepository userRepository;
    @Mock private JobBoardService jobBoardService;

    private JobPostingService service;
    private RequisitionPublishingService publishing;
    private Requisition requisition;
    private JobPosting stored;

    @BeforeEach
    void setUp() {
        service = new JobPostingService(jobPostingRepository, auditLogService, jobViewLedger, jobAdSyncService,
                notificationService, requisitionRepository, userRepository, new HtmlSanitizerService());
        publishing = new RequisitionPublishingService(service, jobBoardService);

        when(jobPostingRepository.save(any(JobPosting.class))).thenAnswer(inv -> {
            JobPosting p = inv.getArgument(0);
            if (p.getId() == null) {
                p.setId("posting-1");
            }
            stored = p;
            return p;
        });
        when(jobPostingRepository.findById("posting-1")).thenAnswer(inv -> Optional.ofNullable(stored));

        requisition = new Requisition();
        requisition.setId("req-1");
        requisition.setJobTitle("Senior Investment Analyst");
        requisition.setDepartment("Finance");
        requisition.setLocation("Sandton");
        requisition.setEmploymentType(EmploymentType.FULL_TIME);
        requisition.setOccupationalLevel("Professionally Qualified");
        requisition.setDescription("Analyse investment proposals.");
        requisition.setSalaryMin(new BigDecimal("700000"));
        requisition.setSalaryMax(new BigDecimal("900000"));
        requisition.setRequiredCheckTypes("[\"CRIMINAL_CHECK\"]");
        requisition.setEnforceCheckCompletion(true);
        requisition.setStatus(RequisitionStatus.APPROVED);
        requisition.setApprovedAt(LocalDateTime.of(2026, 12, 1, 9, 0));
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));
    }

    @Test
    @DisplayName("every posting field is taken from the requisition")
    void draftCopiesTheRequisition() {
        JobPosting draft = service.draftFromRequisition(requisition);

        assertEquals("req-1", draft.getRequisitionId());
        assertEquals("Senior Investment Analyst", draft.getTitle());
        assertEquals("Finance", draft.getDepartment());
        assertEquals("Sandton", draft.getLocation());
        assertEquals(EmploymentType.FULL_TIME, draft.getEmploymentType());
        assertEquals(ExperienceLevel.SENIOR, draft.getExperienceLevel());
        assertEquals("Analyse investment proposals.", draft.getDescription());
        assertEquals(new BigDecimal("900000"), draft.getSalaryMax());
        assertEquals(1, draft.getPositionsAvailable());
        assertEquals("[\"CRIMINAL_CHECK\"]", draft.getRequiredCheckTypes());
    }

    @Test
    @DisplayName("experience level follows the occupational level, Mid-Level when unknown")
    void experienceLevelMapping() {
        assertEquals(ExperienceLevel.EXECUTIVE, JobPostingService.experienceLevelFor("Top Management"));
        assertEquals(ExperienceLevel.LEAD, JobPostingService.experienceLevelFor("Senior Management"));
        assertEquals(ExperienceLevel.JUNIOR, JobPostingService.experienceLevelFor("Semi-skilled"));
        assertEquals(ExperienceLevel.ENTRY_LEVEL, JobPostingService.experienceLevelFor("Unskilled"));
        assertEquals(ExperienceLevel.MID_LEVEL, JobPostingService.experienceLevelFor(null));
        assertEquals(ExperienceLevel.MID_LEVEL, JobPostingService.experienceLevelFor("Something else"));
    }

    @Test
    @DisplayName("publishing goes live at once, with the approval attributed to the requisition")
    void publishGoesLiveWithInheritedApproval() {
        Map<String, Object> result = publishing.publish("req-1",
                List.of(JobBoardType.INTERNAL_PORTAL, JobBoardType.PUBLIC_WEBSITE), "recruiter-1");

        JobPostingResponse posting = (JobPostingResponse) result.get("posting");
        assertEquals(JobPostingStatus.PUBLISHED, stored.getStatus());
        assertEquals("posting-1", posting.getId());
        assertEquals("recruiter-1", stored.getCreatedBy());
        assertEquals("recruiter-1", stored.getApprovedBy());
        assertEquals("recruiter-1", stored.getPublishedBy());
        assertTrue(stored.getApprovalNotes().contains("requisition 'Senior Investment Analyst' (req-1)"),
                stored.getApprovalNotes());
        verify(auditLogService).logUserAction(eq("recruiter-1"), eq("JOB_POSTING_APPROVED"), eq("JOB_POSTING"),
                eq("posting-1"), org.mockito.ArgumentMatchers.contains("Approved through requisition"));
        verify(jobAdSyncService).onJobPostingPublished(any(JobPosting.class), eq(true), eq(true));
        verify(jobBoardService, never()).postToMultipleBoards(anyString(), anyList());
    }

    @Test
    @DisplayName("our own two channels set the audience; other boards are posted through their connectors")
    void channelsSplitIntoAudienceAndBoards() {
        when(jobBoardService.postToMultipleBoards(anyString(), anyList())).thenReturn(List.of());

        publishing.publish("req-1", List.of(JobBoardType.INTERNAL_PORTAL, JobBoardType.LINKEDIN), "recruiter-1");

        // LinkedIn links back to the public application page, so the posting is also external.
        verify(jobAdSyncService).onJobPostingPublished(any(JobPosting.class), eq(true), eq(true));
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<BatchPostRequest.BoardSelection>> boards = ArgumentCaptor.forClass(List.class);
        verify(jobBoardService).postToMultipleBoards(eq("posting-1"), boards.capture());
        assertEquals(List.of(JobBoardType.LINKEDIN),
                boards.getValue().stream().map(BatchPostRequest.BoardSelection::getBoardType).toList());
    }

    @Test
    @DisplayName("internal-only keeps the posting off the public site")
    void internalOnly() {
        publishing.publish("req-1", List.of(JobBoardType.INTERNAL_PORTAL), "recruiter-1");

        verify(jobAdSyncService).onJobPostingPublished(any(JobPosting.class), eq(true), eq(false));
    }

    @Test
    @DisplayName("publishing needs at least one channel")
    void refusesNoChannels() {
        assertThrows(IllegalArgumentException.class, () -> publishing.publish("req-1", List.of(), "recruiter-1"));
        verify(jobPostingRepository, never()).save(any(JobPosting.class));
    }

    @Test
    @DisplayName("a requisition that is not approved cannot be published from")
    void refusesUnapprovedRequisition() {
        requisition.setStatus(RequisitionStatus.PENDING_HR_APPROVAL);

        assertThrows(IllegalStateException.class,
                () -> publishing.publish("req-1", List.of(JobBoardType.INTERNAL_PORTAL), "recruiter-1"));
        assertThrows(IllegalStateException.class, () -> publishing.preview("req-1"));
        verify(jobPostingRepository, never()).save(any(JobPosting.class));
        verify(jobAdSyncService, never()).onJobPostingPublished(any(), anyBoolean(), anyBoolean());
    }

    @Test
    @DisplayName("the preview shows the posting without saving it, and lists postings already raised")
    void previewDoesNotSave() {
        JobPosting earlier = service.draftFromRequisition(requisition);
        earlier.setId("earlier-1");
        when(jobPostingRepository.findByRequisitionIdIn(List.of("req-1"))).thenReturn(List.of(earlier));

        Map<String, Object> preview = publishing.preview("req-1");

        assertEquals("Senior Investment Analyst", ((JobPostingResponse) preview.get("posting")).getTitle());
        assertEquals(1, ((List<?>) preview.get("existingPostings")).size());
        verify(jobPostingRepository, never()).save(any(JobPosting.class));
    }
}
