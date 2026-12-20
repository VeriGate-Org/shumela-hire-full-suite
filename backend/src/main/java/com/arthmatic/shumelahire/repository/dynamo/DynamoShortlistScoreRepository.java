package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.ShortlistApprovalStatus;
import com.arthmatic.shumelahire.entity.ShortlistScore;
import com.arthmatic.shumelahire.repository.ShortlistScoreDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.ShortlistScoreItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the ShortlistScore entity.
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     SHORTLIST#{id}
 *   GSI2PK: SHORTLIST_APP#{applicationId}         GSI2SK: SHORTLIST#{id}
 *   GSI5PK: SHORTLIST_JOB#{jobPostingId}          GSI5SK: SHORTLIST#SCORE#{paddedScore}
 * </pre>
 * <p>
 * GSI5 sort key uses a zero-padded score format so DynamoDB string sorting
 * produces descending-compatible ordering when reversed in-memory.
 */
@Repository
public class DynamoShortlistScoreRepository extends DynamoRepository<ShortlistScoreItem, ShortlistScore>
        implements ShortlistScoreDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoShortlistScoreRepository(DynamoDbClient dynamoDbClient,
                                           DynamoDbEnhancedClient enhancedClient,
                                           String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, ShortlistScoreItem.class);
    }

    @Override
    protected String entityType() {
        return "SHORTLIST";
    }

    /**
     * toItem() generates a fresh id for a brand-new score but only sets it on the item that gets
     * persisted, never back on the entity — so shortlisting a candidate with no prior score saved
     * correctly under a real generated id, then called overrideShortlistDecision(null, ...) against
     * it and failed with "Score not found: null". Same root cause as #142/#173/#175
     * (DynamoApplicationRepository / DynamoAgencyProfileRepository / DynamoRequisitionRepository);
     * this is the same fix applied here.
     */
    @Override
    protected ShortlistScore afterSave(ShortlistScoreItem item, ShortlistScore entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }

    // -- ShortlistScoreDataRepository implementation --------------------------

    @Override
    public Optional<ShortlistScore> findByApplicationId(String applicationId) {
        return findByGsiUnique("GSI2", "SHORTLIST_APP#" + applicationId);
    }

    @Override
    public List<ShortlistScore> findByJobPostingIdOrderByScore(String jobPostingId) {
        return queryGsiAll("GSI5", "SHORTLIST_JOB#" + jobPostingId).stream()
                .sorted(Comparator.comparing(ShortlistScore::getTotalScore,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    @Override
    public List<ShortlistScore> findShortlistableByThreshold(String jobPostingId, Double threshold) {
        return queryGsiAll("GSI5", "SHORTLIST_JOB#" + jobPostingId).stream()
                .filter(s -> s.getTotalScore() != null && s.getTotalScore() >= threshold)
                .sorted(Comparator.comparing(ShortlistScore::getTotalScore,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    // -- Conversion: ShortlistScoreItem <-> ShortlistScore --------------------

    @Override
    protected ShortlistScore toEntity(ShortlistScoreItem item) {
        var entity = new ShortlistScore();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        entity.setTotalScore(item.getTotalScore());
        entity.setSkillsMatchScore(item.getSkillsMatchScore());
        entity.setExperienceScore(item.getExperienceScore());
        entity.setEducationScore(item.getEducationScore());
        entity.setScreeningScore(item.getScreeningScore());
        entity.setKeywordMatchScore(item.getKeywordMatchScore());
        entity.setScoreBreakdown(item.getScoreBreakdown());
        entity.setAiSummary(item.getAiSummary());
        entity.setAiMatchedSkills(item.getAiMatchedSkills());
        entity.setAiMissingSkills(item.getAiMissingSkills());
        entity.setIsShortlisted(item.getIsShortlisted());
        entity.setManuallyOverridden(item.getManuallyOverridden());
        entity.setOverrideReason(item.getOverrideReason());
        if (item.getApprovalStatus() != null) {
            entity.setApprovalStatus(ShortlistApprovalStatus.valueOf(item.getApprovalStatus()));
        }
        entity.setApprovedBy(item.getApprovedBy());
        if (item.getApprovedAt() != null) {
            entity.setApprovedAt(TimestampUtils.parseTimestamp(item.getApprovedAt()));
        }
        entity.setRequestedBy(item.getRequestedBy());

        // Rebuild the association. Leaving it null is not merely incomplete — it is destructive:
        // toItem() derives applicationId and jobPostingId FROM this object, so loading a score and
        // saving it back wrote both away. Six rows on the IDC tenant lost their applicationId that
        // way during a single auto-shortlist run, because autoShortlist saves every score it
        // examines, not only the ones it selects.
        //
        // It also made autoShortlist throw the moment anything actually qualified: it reads
        // score.getApplication().getStatus() to decide whether to advance a candidate, which is a
        // straight NPE against null. That stayed hidden for as long as scoring was broken enough
        // that nobody ever crossed the threshold.
        //
        // A stub carrying the ids is enough for round-tripping. Callers that need the full
        // application load it themselves.
        if (item.getApplicationId() != null) {
            var application = new com.arthmatic.shumelahire.entity.Application();
            application.setId(item.getApplicationId());
            application.setJobPostingId(item.getJobPostingId());
            entity.setApplication(application);
        }
        if (item.getCreatedAt() != null) {
            entity.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        if (item.getUpdatedAt() != null) {
            entity.setUpdatedAt(TimestampUtils.parseTimestamp(item.getUpdatedAt()));
        }
        return entity;
    }

    @Override
    protected ShortlistScoreItem toItem(ShortlistScore entity) {
        var item = new ShortlistScoreItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();

        // Table keys
        item.setPk("TENANT#" + tenantId);
        item.setSk("SHORTLIST#" + id);

        // GSI2: Application FK lookup (unique per application)
        String appId = "";
        if (entity.getApplication() != null && entity.getApplication().getId() != null) {
            appId = entity.getApplication().getId();
        }
        item.setGsi2pk("SHORTLIST_APP#" + appId);
        item.setGsi2sk("SHORTLIST#" + id);

        // GSI5: Job posting lookup, sorted by score
        String jobPostingId = "";
        if (entity.getApplication() != null && entity.getApplication().getJobPostingId() != null) {
            jobPostingId = entity.getApplication().getJobPostingId();
        }
        // Zero-pad score to 10 digits for string-based sort ordering
        String paddedScore = entity.getTotalScore() != null
                ? String.format("%010.4f", entity.getTotalScore()) : "0000000.0000";
        item.setGsi5pk("SHORTLIST_JOB#" + jobPostingId);
        item.setGsi5sk("SHORTLIST#SCORE#" + paddedScore);

        // Entity fields
        item.setId(id);
        item.setTenantId(tenantId);
        item.setApplicationId(appId.isEmpty() ? null : appId);
        item.setJobPostingId(jobPostingId.isEmpty() ? null : jobPostingId);
        item.setTotalScore(entity.getTotalScore());
        item.setSkillsMatchScore(entity.getSkillsMatchScore());
        item.setExperienceScore(entity.getExperienceScore());
        item.setEducationScore(entity.getEducationScore());
        item.setScreeningScore(entity.getScreeningScore());
        item.setKeywordMatchScore(entity.getKeywordMatchScore());
        item.setScoreBreakdown(entity.getScoreBreakdown());
        item.setAiSummary(entity.getAiSummary());
        item.setAiMatchedSkills(entity.getAiMatchedSkills());
        item.setAiMissingSkills(entity.getAiMissingSkills());
        item.setIsShortlisted(entity.getIsShortlisted());
        item.setManuallyOverridden(entity.getManuallyOverridden());
        item.setOverrideReason(entity.getOverrideReason());
        item.setApprovalStatus(entity.getApprovalStatus() != null ? entity.getApprovalStatus().name() : null);
        item.setApprovedBy(entity.getApprovedBy());
        if (entity.getApprovedAt() != null) {
            item.setApprovedAt(entity.getApprovedAt().format(ISO_FMT));
        }
        item.setRequestedBy(entity.getRequestedBy());
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(entity.getCreatedAt().format(ISO_FMT));
        }
        if (entity.getUpdatedAt() != null) {
            item.setUpdatedAt(entity.getUpdatedAt().format(ISO_FMT));
        }

        return item;
    }
}
