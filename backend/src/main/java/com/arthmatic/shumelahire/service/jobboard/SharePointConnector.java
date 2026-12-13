package com.arthmatic.shumelahire.service.jobboard;

import com.arthmatic.shumelahire.entity.JobBoardPosting;
import com.arthmatic.shumelahire.entity.JobBoardType;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.entity.PostingStatus;
import com.arthmatic.shumelahire.repository.JobBoardPostingDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.service.AuditLogService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * Auto-publishes a job posting to IDC's SharePoint-hosted internal vacancy board — scaffold only.
 * No real site/list exists yet, and no "auto-publish when marked internal" trigger exists either
 * (there is no such flag or status-change hook anywhere today); wiring one against a placeholder
 * destination risks shipping behaviour nobody asked for, so this is connector + registration only.
 *
 * <p>Plain, unconditional {@code @Component} — always visible in {@code
 * JobBoardConnectorRegistry.getAvailableBoards()}, same as {@code CUSTOM}, even when disabled.
 * Depends on {@link SharePointGateway} via {@link ObjectProvider} rather than {@code
 * GraphServiceClient} directly, so the app still starts when {@code microsoft.enabled=false}
 * (today's default) — {@link GraphSharePointGateway}, the only real implementation, simply won't
 * exist as a bean in that case.
 */
@Component
public class SharePointConnector implements JobBoardConnector {

    private static final Logger logger = LoggerFactory.getLogger(SharePointConnector.class);

    @Value("${job-boards.sharepoint.site-id:}")
    private String siteId;

    @Value("${job-boards.sharepoint.list-id:}")
    private String listId;

    @Autowired
    private ObjectProvider<SharePointGateway> gatewayProvider;

    @Autowired
    private JobBoardPostingDataRepository repository;

    @Autowired
    private JobPostingDataRepository jobPostingRepository;

    @Autowired
    private AuditLogService auditLogService;

    @Override
    public JobBoardType getSupportedType() {
        return JobBoardType.SHAREPOINT;
    }

    @Override
    public boolean isEnabled() {
        return gatewayProvider.getIfAvailable() != null
                && siteId != null && !siteId.isBlank()
                && listId != null && !listId.isBlank();
    }

    @Override
    public JobBoardPosting post(String jobPostingId, String boardConfig) {
        JobBoardPosting posting = new JobBoardPosting();
        posting.setJobPostingId(jobPostingId);
        posting.setBoardType(JobBoardType.SHAREPOINT);
        posting.setBoardConfig(boardConfig);
        posting.setStatus(PostingStatus.PENDING);

        try {
            JobPosting jp = jobPostingRepository.findById(jobPostingId)
                    .orElseThrow(() -> new RuntimeException("Job posting not found: " + jobPostingId));

            Map<String, Object> fields = new HashMap<>();
            fields.put("Title", jp.getTitle());
            fields.put("Department", jp.getDepartment());
            fields.put("Location", jp.getLocation());

            String itemId = requireGateway().createListItem(siteId, listId, fields);

            posting.setExternalPostId(itemId);
            posting.setStatus(PostingStatus.POSTED);
            posting.setPostedAt(LocalDateTime.now());

            logger.info("Posted job {} to SharePoint list item {} — title: '{}'", jobPostingId, itemId, jp.getTitle());
        } catch (Exception e) {
            posting.setStatus(PostingStatus.FAILED);
            posting.setErrorMessage(e.getMessage());
            logger.error("Failed to post job {} to SharePoint: {}", jobPostingId, e.getMessage());
        }

        JobBoardPosting saved = repository.save(posting);
        auditLogService.saveLog("SYSTEM", "POST_TO_BOARD", "JOB_BOARD_POSTING", saved.getId().toString(),
                "Posted job " + jobPostingId + " to SharePoint");
        return saved;
    }

    @Override
    public JobBoardPosting remove(String postingId) {
        JobBoardPosting posting = repository.findById(postingId)
                .orElseThrow(() -> new RuntimeException("Posting not found: " + postingId));

        try {
            requireGateway().deleteListItem(siteId, listId, posting.getExternalPostId());
            logger.info("Removed SharePoint posting {} (external: {})", postingId, posting.getExternalPostId());
        } catch (Exception e) {
            logger.warn("Failed to remove SharePoint posting {}: {}", postingId, e.getMessage());
        }

        posting.setStatus(PostingStatus.REMOVED);
        JobBoardPosting saved = repository.save(posting);
        auditLogService.saveLog("SYSTEM", "REMOVE_POSTING", "JOB_BOARD_POSTING", postingId,
                "Removed SharePoint posting " + posting.getExternalPostId());
        return saved;
    }

    @Override
    public JobBoardPosting sync(String postingId) {
        JobBoardPosting posting = repository.findById(postingId)
                .orElseThrow(() -> new RuntimeException("Posting not found: " + postingId));

        try {
            // A SharePoint list item carries no view/click/application-count concept of its own —
            // its continued existence is the only signal available to sync.
            requireGateway().getListItem(siteId, listId, posting.getExternalPostId());
        } catch (Exception e) {
            logger.warn("Failed to sync SharePoint posting {}: {}", postingId, e.getMessage());
            posting.setStatus(PostingStatus.EXPIRED);
        }

        return repository.save(posting);
    }

    private SharePointGateway requireGateway() {
        SharePointGateway gateway = gatewayProvider.getIfAvailable();
        if (gateway == null) {
            throw new IllegalStateException("SharePoint is not enabled (microsoft.enabled=false)");
        }
        return gateway;
    }
}
