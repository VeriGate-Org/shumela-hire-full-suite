package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.BatchPostRequest;
import com.arthmatic.shumelahire.dto.JobPostingResponse;
import com.arthmatic.shumelahire.entity.JobBoardType;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.Requisition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Raising a job posting from an approved requisition, and advertising it once it is approved.
 *
 * <p>The channels are chosen when the posting is raised. Approving it publishes to them at once,
 * and the publish is recorded against the person who raised the posting.</p>
 *
 * <p>Kept apart from {@link JobPostingService} and {@link JobBoardService} so that neither has to
 * depend on the other: this service depends on both.</p>
 *
 * <p>Channels are the tenant's job boards. Two of them are this product's own surfaces rather than
 * external boards: {@link JobBoardType#INTERNAL_PORTAL} (the internal job board) and
 * {@link JobBoardType#PUBLIC_WEBSITE} (the public careers site). Those two set the posting's
 * internal/external audience. Every other selected board is posted to through its connector. A
 * third-party board links candidates to the public application page, so selecting one also makes
 * the posting external.</p>
 */
@Service
public class RequisitionPublishingService {

    private static final Logger logger = LoggerFactory.getLogger(RequisitionPublishingService.class);

    private final JobPostingService jobPostingService;
    private final JobBoardService jobBoardService;

    public RequisitionPublishingService(JobPostingService jobPostingService, JobBoardService jobBoardService) {
        this.jobPostingService = jobPostingService;
        this.jobBoardService = jobBoardService;
    }

    /** What publishing this requisition would produce, plus any postings already raised from it. */
    public Map<String, Object> preview(String requisitionId) {
        Requisition requisition = jobPostingService.approvedRequisition(requisitionId);
        JobPosting draft = jobPostingService.draftFromRequisition(requisition);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("posting", JobPostingResponse.fromEntity(draft));
        out.put("existingPostings", jobPostingService.postingsForRequisition(requisitionId));
        return out;
    }

    /** Raise a posting from the requisition and send it for approval. Nothing is advertised yet. */
    public Map<String, Object> submit(String requisitionId, List<JobBoardType> boardTypes, String actorUserId) {
        Set<JobBoardType> boards = boardTypes == null ? Set.of() : new LinkedHashSet<>(boardTypes);
        if (boards.isEmpty()) {
            throw new IllegalArgumentException("Select at least one channel to publish to.");
        }
        JobPostingResponse posting = jobPostingService.submitFromRequisition(requisitionId, boards, actorUserId);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("posting", posting);
        out.put("channels", boards.stream().map(Enum::name).toList());
        // Nothing has gone to a board yet. Kept so that a page loaded before this change still
        // reads a list here.
        out.put("boardResults", List.of());
        return out;
    }

    /**
     * Approve a posting and, when its channels were chosen up front, publish it to them.
     *
     * <p>The approval is the approver's. The publish is recorded against whoever raised the
     * posting, since the channels were their choice; the audit entry says it happened on approval
     * and names the approver.</p>
     */
    public JobPostingResponse approve(String postingId, String approverId, String approverName, String notes) {
        JobPostingResponse approved = jobPostingService.approveJobPosting(postingId, approverId, notes);
        JobPosting posting = jobPostingService.findJobPostingById(postingId);
        if (posting.requestedChannelTypes().isEmpty()) {
            return approved;
        }
        String raiser = posting.getCreatedBy() != null ? posting.getCreatedBy() : approverId;
        String note = "Published automatically on approval"
                + (approverName == null || approverName.isBlank() ? "" : " by " + approverName);
        try {
            return publishToRequestedChannels(posting, raiser, note);
        } catch (RuntimeException e) {
            // The approval stands; the posting is APPROVED and can be published from its page.
            logger.error("Posting {} was approved but could not be published", postingId, e);
            throw new IllegalStateException("The posting was approved but could not be published: " + e.getMessage(), e);
        }
    }

    /**
     * Publish an approved posting by hand. With no audience given, a posting whose channels were
     * chosen up front goes to those; this is also the way to retry after a failed automatic publish.
     */
    public JobPostingResponse publish(String postingId, String actorUserId, Boolean internal, Boolean external) {
        if (internal == null && external == null) {
            JobPosting posting = jobPostingService.findJobPostingById(postingId);
            if (!posting.requestedChannelTypes().isEmpty()) {
                return publishToRequestedChannels(posting, actorUserId, null);
            }
        }
        return jobPostingService.publishJobPosting(postingId, actorUserId, internal, external);
    }

    private JobPostingResponse publishToRequestedChannels(JobPosting posting, String publishedBy, String auditNote) {
        Set<JobBoardType> boards = posting.requestedChannelTypes();
        List<BatchPostRequest.BoardSelection> external = new ArrayList<>();
        for (JobBoardType board : boards) {
            if (board != JobBoardType.INTERNAL_PORTAL && board != JobBoardType.PUBLIC_WEBSITE) {
                BatchPostRequest.BoardSelection selection = new BatchPostRequest.BoardSelection();
                selection.setBoardType(board);
                external.add(selection);
            }
        }
        boolean internal = boards.contains(JobBoardType.INTERNAL_PORTAL);
        boolean publicSite = boards.contains(JobBoardType.PUBLIC_WEBSITE) || !external.isEmpty();

        JobPostingResponse published = jobPostingService.publishJobPosting(
                posting.getId(), publishedBy, internal, publicSite, auditNote);

        // The posting is live on our own surfaces at this point. A board that refuses is reported
        // rather than undoing a publish that already succeeded.
        if (!external.isEmpty()) {
            published.setFailedChannels(jobBoardService.postToMultipleBoards(posting.getId(), external).stream()
                    .filter(result -> !Boolean.TRUE.equals(result.get("success")))
                    .map(result -> String.valueOf(result.get("boardDisplayName")))
                    .toList());
        }
        logger.info("Published posting {} to {}", posting.getId(), boards);
        return published;
    }
}
