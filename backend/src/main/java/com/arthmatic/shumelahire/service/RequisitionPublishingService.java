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
 * Raising a job posting from an approved requisition and advertising it, in one step.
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

    public Map<String, Object> publish(String requisitionId, List<JobBoardType> boardTypes, String actorUserId) {
        Set<JobBoardType> boards = boardTypes == null ? Set.of() : new LinkedHashSet<>(boardTypes);
        if (boards.isEmpty()) {
            throw new IllegalArgumentException("Select at least one channel to publish to.");
        }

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

        JobPostingResponse posting = jobPostingService.publishFromRequisition(
                requisitionId, internal, publicSite, actorUserId);

        // The posting is live on our own surfaces at this point. A board that refuses is reported
        // per board rather than undoing a publish that already succeeded.
        List<Map<String, Object>> boardResults = external.isEmpty()
                ? List.of()
                : jobBoardService.postToMultipleBoards(posting.getId(), external);

        logger.info("Published posting {} from requisition {} to {}", posting.getId(), requisitionId, boards);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("posting", posting);
        out.put("channels", boards.stream().map(Enum::name).toList());
        out.put("boardResults", boardResults);
        return out;
    }
}
