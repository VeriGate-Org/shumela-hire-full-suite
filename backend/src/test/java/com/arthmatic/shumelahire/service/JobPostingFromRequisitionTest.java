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
import com.arthmatic.shumelahire.entity.User;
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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A job posting is raised from an approved requisition: every field comes from the requisition, a
 * second person approves the posting, and approving it publishes it to the channels chosen when it
 * was raised.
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
        requisition.setContractType("Fixed Term Contract");
        requisition.setContractDuration("24 months");
        requisition.setOccupationalLevel("Professionally Qualified");
        requisition.setDescription("Analyse investment proposals.");
        requisition.setSalaryMin(new BigDecimal("700000"));
        requisition.setSalaryMax(new BigDecimal("900000"));
        requisition.setRequiredCheckTypes("[\"CRIMINAL_CHECK\"]");
        requisition.setEnforceCheckCompletion(true);
        requisition.setStatus(RequisitionStatus.APPROVED);
        requisition.setApprovedAt(LocalDateTime.of(2026, 12, 1, 9, 0));
        when(requisitionRepository.findById("req-1")).thenReturn(Optional.of(requisition));
        when(userRepository.findByRole(User.Role.HR_MANAGER)).thenReturn(List.of(user("hr-1"), user("hr-2")));
        when(userRepository.findByRole(User.Role.ADMIN)).thenReturn(List.of(user("admin-1")));
    }

    private static User user(String id) {
        User user = new User();
        user.setId(id);
        return user;
    }

    /** Raised by one person, approved by another. */
    private JobPostingResponse raiseAndApprove(List<JobBoardType> channels) {
        publishing.submit("req-1", channels, "recruiter-1");
        return publishing.approve("posting-1", "hr-1", "Thandi Molefe", null);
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
        // Hours and tenure both carry, and they disagree on purpose: this post is full-time AND
        // fixed-term for 24 months. A single field could not say that, which is why register #144
        // split them — and why this assertion is the one that would catch the copy being dropped.
        assertEquals("Fixed Term Contract", draft.getContractType());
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
    @DisplayName("raising a posting sends it for approval and advertises nothing")
    void raisingSubmitsForApproval() {
        Map<String, Object> result = publishing.submit("req-1",
                List.of(JobBoardType.INTERNAL_PORTAL, JobBoardType.LINKEDIN), "recruiter-1");

        assertEquals("posting-1", ((JobPostingResponse) result.get("posting")).getId());
        assertEquals(JobPostingStatus.PENDING_APPROVAL, stored.getStatus());
        assertEquals("recruiter-1", stored.getSubmittedBy());
        assertEquals("INTERNAL_PORTAL,LINKEDIN", stored.getRequestedChannels());
        assertNull(stored.getApprovedBy());
        assertNull(stored.getPublishedAt());
        verify(jobAdSyncService, never()).onJobPostingPublished(any(), anyBoolean(), anyBoolean());
        verify(jobBoardService, never()).postToMultipleBoards(anyString(), anyList());
        verify(notificationService).notifyApprovalRequired("hr-1", "Job Posting", "Senior Investment Analyst");
        verify(notificationService).notifyApprovalRequired("hr-2", "Job Posting", "Senior Investment Analyst");
        verify(notificationService, never()).notifyApprovalRequired(eq("recruiter-1"), anyString(), anyString());
    }

    @Test
    @DisplayName("approving publishes at once; the publish is recorded against the raiser")
    void approvalPublishesAsTheRaiser() {
        raiseAndApprove(List.of(JobBoardType.INTERNAL_PORTAL, JobBoardType.PUBLIC_WEBSITE));

        assertEquals(JobPostingStatus.PUBLISHED, stored.getStatus());
        assertEquals("hr-1", stored.getApprovedBy());
        assertEquals("recruiter-1", stored.getPublishedBy());
        verify(auditLogService).logUserAction(eq("hr-1"), eq("JOB_POSTING_APPROVED"), eq("JOB_POSTING"),
                eq("posting-1"), anyString());
        verify(auditLogService).logUserAction(eq("recruiter-1"), eq("JOB_POSTING_PUBLISHED"), eq("JOB_POSTING"),
                eq("posting-1"), contains("Published automatically on approval by Thandi Molefe"));
        verify(jobAdSyncService).onJobPostingPublished(any(JobPosting.class), eq(true), eq(true));
        verify(jobBoardService, never()).postToMultipleBoards(anyString(), anyList());
    }

    @Test
    @DisplayName("nobody approves or rejects their own posting, whatever their role")
    void raiserCannotDecide() {
        publishing.submit("req-1", List.of(JobBoardType.INTERNAL_PORTAL), "hr-1");

        assertThrows(IllegalStateException.class, () -> publishing.approve("posting-1", "hr-1", "Thandi", null));
        assertThrows(IllegalStateException.class, () -> service.rejectJobPosting("posting-1", "hr-1", "No"));
        assertThrows(IllegalStateException.class, () -> publishing.approve("posting-1", null, null, null));
        assertEquals(JobPostingStatus.PENDING_APPROVAL, stored.getStatus());
        verify(notificationService, never()).notifyApprovalRequired(eq("hr-1"), anyString(), anyString());

        publishing.approve("posting-1", "hr-2", "Sipho", null);
        assertEquals(JobPostingStatus.PUBLISHED, stored.getStatus());
    }

    @Test
    @DisplayName("whoever resubmits a rejected posting cannot approve it either, and its channels are kept")
    void resubmitterCannotApprove() {
        publishing.submit("req-1", List.of(JobBoardType.INTERNAL_PORTAL), "recruiter-1");
        service.rejectJobPosting("posting-1", "hr-1", "Wrong channel");
        service.submitForApproval("posting-1", "hr-1");

        assertEquals(JobPostingStatus.PENDING_APPROVAL, stored.getStatus());
        assertThrows(IllegalStateException.class, () -> publishing.approve("posting-1", "hr-1", "Thandi", null));
        publishing.approve("posting-1", "hr-2", "Sipho", null);
        verify(jobAdSyncService).onJobPostingPublished(any(JobPosting.class), eq(true), eq(false));
    }

    @Test
    @DisplayName("Administrators are told when the only HR Manager raised the posting")
    void notifiesAdminsWhenNoOtherHrManager() {
        when(userRepository.findByRole(User.Role.HR_MANAGER)).thenReturn(List.of(user("hr-1")));

        publishing.submit("req-1", List.of(JobBoardType.INTERNAL_PORTAL), "hr-1");

        verify(notificationService).notifyApprovalRequired("admin-1", "Job Posting", "Senior Investment Analyst");
    }

    @Test
    @DisplayName("a requisition that lost its approval blocks the posting's approval, and nothing is recorded")
    void requisitionMustStillBeApproved() {
        publishing.submit("req-1", List.of(JobBoardType.INTERNAL_PORTAL), "recruiter-1");
        requisition.setStatus(RequisitionStatus.PENDING_HR_APPROVAL);

        assertThrows(IllegalStateException.class, () -> publishing.approve("posting-1", "hr-1", "Thandi", null));
        assertEquals(JobPostingStatus.PENDING_APPROVAL, stored.getStatus());
    }

    @Test
    @DisplayName("a posting with no chosen channels is only approved; it is published by hand")
    void approvalWithoutChannels() {
        publishing.submit("req-1", List.of(JobBoardType.INTERNAL_PORTAL), "recruiter-1");
        stored.setRequestedChannels(null);

        publishing.approve("posting-1", "hr-1", "Thandi", null);

        assertEquals(JobPostingStatus.APPROVED, stored.getStatus());
        verify(jobAdSyncService, never()).onJobPostingPublished(any(), anyBoolean(), anyBoolean());
    }

    @Test
    @DisplayName("a board that refuses is named, and the posting stays published")
    void failedBoardIsReported() {
        when(jobBoardService.postToMultipleBoards(anyString(), anyList())).thenReturn(List.of(
                Map.of("boardDisplayName", "LinkedIn", "success", true),
                Map.of("boardDisplayName", "PNet", "success", false)));

        JobPostingResponse response = raiseAndApprove(List.of(JobBoardType.LINKEDIN, JobBoardType.PNET));

        assertEquals(List.of("PNet"), response.getFailedChannels());
        assertEquals(JobPostingStatus.PUBLISHED, stored.getStatus());
    }

    @Test
    @DisplayName("if publishing fails the approval stands, and publishing by hand uses the same channels")
    void retryAfterFailedPublish() {
        doThrow(new RuntimeException("table unavailable")).doNothing()
                .when(jobAdSyncService).onJobPostingPublished(any(), anyBoolean(), anyBoolean());
        publishing.submit("req-1", List.of(JobBoardType.INTERNAL_PORTAL), "recruiter-1");

        assertThrows(IllegalStateException.class, () -> publishing.approve("posting-1", "hr-1", "Thandi", null));
        assertEquals("hr-1", stored.getApprovedBy());

        stored.setStatus(JobPostingStatus.APPROVED);
        publishing.publish("posting-1", "recruiter-1", null, null);
        verify(jobAdSyncService, org.mockito.Mockito.times(2))
                .onJobPostingPublished(any(JobPosting.class), eq(true), eq(false));
    }

    @Test
    @DisplayName("our own two channels set the audience; other boards are posted through their connectors")
    void channelsSplitIntoAudienceAndBoards() {
        when(jobBoardService.postToMultipleBoards(anyString(), anyList())).thenReturn(List.of());

        raiseAndApprove(List.of(JobBoardType.INTERNAL_PORTAL, JobBoardType.LINKEDIN));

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
        raiseAndApprove(List.of(JobBoardType.INTERNAL_PORTAL));

        verify(jobAdSyncService).onJobPostingPublished(any(JobPosting.class), eq(true), eq(false));
    }

    @Test
    @DisplayName("publishing needs at least one channel")
    void refusesNoChannels() {
        assertThrows(IllegalArgumentException.class, () -> publishing.submit("req-1", List.of(), "recruiter-1"));
        verify(jobPostingRepository, never()).save(any(JobPosting.class));
    }

    @Test
    @DisplayName("a requisition that is not approved cannot be published from")
    void refusesUnapprovedRequisition() {
        requisition.setStatus(RequisitionStatus.PENDING_HR_APPROVAL);

        assertThrows(IllegalStateException.class,
                () -> publishing.submit("req-1", List.of(JobBoardType.INTERNAL_PORTAL), "recruiter-1"));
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
