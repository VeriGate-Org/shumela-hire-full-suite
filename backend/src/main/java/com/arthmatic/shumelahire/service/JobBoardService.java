package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.config.tenant.TenantContext;
import com.arthmatic.shumelahire.entity.JobBoardPosting;
import com.arthmatic.shumelahire.entity.JobBoardType;
import com.arthmatic.shumelahire.entity.JobPostingStatus;
import com.arthmatic.shumelahire.entity.Tenant;
import com.arthmatic.shumelahire.repository.JobBoardPostingDataRepository;
import com.arthmatic.shumelahire.repository.JobPostingDataRepository;
import com.arthmatic.shumelahire.repository.TenantDataRepository;
import com.arthmatic.shumelahire.service.jobboard.JobBoardConnector;
import com.arthmatic.shumelahire.service.jobboard.JobBoardConnectorRegistry;
import com.arthmatic.shumelahire.service.jobboard.ManualJobBoardConnector;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.arthmatic.shumelahire.dto.BatchPostRequest;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Service
@Transactional
public class JobBoardService {

    private static final Logger logger = LoggerFactory.getLogger(JobBoardService.class);

    @Autowired
    private JobBoardConnectorRegistry connectorRegistry;

    @Autowired
    private ManualJobBoardConnector manualConnector;

    @Autowired
    private JobBoardPostingDataRepository repository;

    @Autowired
    private TenantDataRepository tenantRepository;

    @Autowired
    private JobPostingDataRepository jobPostingRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    public JobBoardPosting postToBoard(String jobPostingId, JobBoardType boardType, String boardConfig) {
        assertPublished(jobPostingId);
        logger.info("Posting job {} to {}", jobPostingId, boardType.getDisplayName());
        JobBoardConnector connector = connectorRegistry.getConnector(boardType);
        if (connector != null) {
            return connector.post(jobPostingId, boardConfig);
        }
        logger.info("No API connector for {}; creating manual posting", boardType.getDisplayName());
        return manualConnector.post(jobPostingId, boardType, boardConfig);
    }

    /** A board only ever carries a posting that is live, which means one that has been approved. */
    private void assertPublished(String jobPostingId) {
        boolean published = jobPostingRepository.findById(jobPostingId)
                .map(posting -> posting.getStatus() == JobPostingStatus.PUBLISHED)
                .orElse(false);
        if (!published) {
            throw new IllegalStateException("Only an approved and published job posting can go to a job board.");
        }
    }

    public JobBoardPosting removePosting(String postingId) {
        JobBoardPosting posting = repository.findById(postingId)
                .orElseThrow(() -> new RuntimeException("Posting not found: " + postingId));
        JobBoardConnector connector = connectorRegistry.getConnector(posting.getBoardType());
        if (connector != null) {
            return connector.remove(postingId);
        }
        return manualConnector.remove(postingId);
    }

    public JobBoardPosting syncPosting(String postingId) {
        JobBoardPosting posting = repository.findById(postingId)
                .orElseThrow(() -> new RuntimeException("Posting not found: " + postingId));
        JobBoardConnector connector = connectorRegistry.getConnector(posting.getBoardType());
        if (connector != null) {
            return connector.sync(postingId);
        }
        return manualConnector.sync(postingId);
    }

    public List<Map<String, Object>> postToMultipleBoards(String jobPostingId, List<BatchPostRequest.BoardSelection> boards) {
        assertPublished(jobPostingId);
        logger.info("Batch posting job {} to {} boards", jobPostingId, boards.size());
        List<Map<String, Object>> results = new ArrayList<>();

        for (BatchPostRequest.BoardSelection board : boards) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("boardType", board.getBoardType().name());
            result.put("boardDisplayName", board.getBoardType().getDisplayName());
            try {
                JobBoardPosting posting = postToBoard(jobPostingId, board.getBoardType(), board.getBoardConfig());
                result.put("success", true);
                result.put("posting", posting);
            } catch (Exception e) {
                logger.error("Failed to post to {}: {}", board.getBoardType().getDisplayName(), e.getMessage());
                result.put("success", false);
                result.put("error", e.getMessage());
            }
            results.add(result);
        }

        return results;
    }

    public List<JobBoardPosting> getPostingsByJob(String jobPostingId) {
        return repository.findByJobPostingId(jobPostingId);
    }

    /**
     * Every board annotated with whether it's in the current tenant's default-approved set
     * (register #42). A tenant that has never configured one gets {@code isDefaultApproved: false}
     * on everything — the frontend falls back to "select all available" in that case, so this
     * can never make an un-configured tenant's publish flow narrower than it is today.
     */
    public List<Map<String, Object>> getAvailableBoards() {
        List<Map<String, Object>> boards = connectorRegistry.getAvailableBoards();
        Set<String> approved = getDefaultApprovedBoardTypes();
        for (Map<String, Object> board : boards) {
            board.put("isDefaultApproved", approved.contains(board.get("type")));
        }
        return boards;
    }

    /** Board type codes in the current tenant's default-approved set — empty if never configured. */
    public Set<String> getDefaultApprovedBoardTypes() {
        Tenant tenant = tenantRepository.findById(TenantContext.requireCurrentTenant()).orElse(null);
        if (tenant == null) return Set.of();

        JsonNode settings = readSettings(tenant);
        JsonNode boardsNode = settings.path("jobBoards").path("defaultApprovedBoards");
        if (!boardsNode.isArray()) return Set.of();

        Set<String> result = new HashSet<>();
        for (JsonNode node : boardsNode) {
            result.add(node.asText());
        }
        return result;
    }

    /** Replaces the current tenant's default-approved board set — merges into existing settings,
     *  never overwriting unrelated keys (e.g. branding) the same way the logo settings do. */
    public void setDefaultApprovedBoardTypes(List<JobBoardType> boardTypes) {
        Tenant tenant = tenantRepository.findById(TenantContext.requireCurrentTenant())
                .orElseThrow(() -> new RuntimeException("Tenant not found: " + TenantContext.requireCurrentTenant()));

        JsonNode settings = readSettings(tenant);
        ObjectNode settingsNode = settings.isObject() ? (ObjectNode) settings : objectMapper.createObjectNode();
        ObjectNode jobBoardsNode = settingsNode.has("jobBoards") && settingsNode.get("jobBoards").isObject()
                ? (ObjectNode) settingsNode.get("jobBoards")
                : objectMapper.createObjectNode();

        ArrayNode boardsArray = objectMapper.createArrayNode();
        boardTypes.forEach(type -> boardsArray.add(type.name()));
        jobBoardsNode.set("defaultApprovedBoards", boardsArray);
        settingsNode.set("jobBoards", jobBoardsNode);

        try {
            tenant.setSettings(objectMapper.writeValueAsString(settingsNode));
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize tenant settings", e);
        }
        tenantRepository.save(tenant);
    }

    private JsonNode readSettings(Tenant tenant) {
        try {
            return objectMapper.readTree(tenant.getSettings() != null ? tenant.getSettings() : "{}");
        } catch (IOException e) {
            return objectMapper.createObjectNode();
        }
    }
}
