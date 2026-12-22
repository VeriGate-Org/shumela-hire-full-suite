package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.InterviewQuestionCategory;
import com.arthmatic.shumelahire.entity.InterviewQuestionScore;
import com.arthmatic.shumelahire.repository.InterviewQuestionScoreDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.InterviewQuestionScoreItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the InterviewQuestionScore entity.
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     INTERVIEW_QUESTION_SCORE#{id}
 *   GSI2PK: IQSCORE_INTERVIEW#{interviewId}    GSI2SK: INTERVIEW_QUESTION_SCORE#{submittedAt}
 *   GSI4PK: IQSCORE_UNIQUE#{interviewId}#{questionId}#{panelistUserId}
 *   GSI4SK: INTERVIEW_QUESTION_SCORE#{id}
 * </pre>
 */
@Repository
public class DynamoInterviewQuestionScoreRepository
        extends DynamoRepository<InterviewQuestionScoreItem, InterviewQuestionScore>
        implements InterviewQuestionScoreDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoInterviewQuestionScoreRepository(DynamoDbClient dynamoDbClient,
                                                  DynamoDbEnhancedClient enhancedClient,
                                                  String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, InterviewQuestionScoreItem.class);
    }

    @Override
    protected String entityType() {
        return "INTERVIEW_QUESTION_SCORE";
    }

    // ── InterviewQuestionScoreDataRepository implementation ──────────────────

    @Override
    public List<InterviewQuestionScore> findByInterviewId(String interviewId) {
        return queryGsiAll("GSI2", "IQSCORE_INTERVIEW#" + interviewId);
    }

    @Override
    public List<InterviewQuestionScore> findByInterviewIdAndPanelistUserId(String interviewId, String panelistUserId) {
        return findByInterviewId(interviewId).stream()
                .filter(s -> panelistUserId.equals(s.getPanelistUserId()))
                .collect(Collectors.toList());
    }

    @Override
    public Optional<InterviewQuestionScore> findByInterviewIdAndQuestionIdAndPanelistUserId(
            String interviewId, String questionId, String panelistUserId) {
        return findByGsiUnique("GSI4", "IQSCORE_UNIQUE#" + interviewId + "#" + questionId + "#" + panelistUserId);
    }

    // ── Conversion: InterviewQuestionScoreItem <-> InterviewQuestionScore ────

    @Override
    protected InterviewQuestionScore toEntity(InterviewQuestionScoreItem item) {
        var entity = new InterviewQuestionScore();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        entity.setInterviewId(item.getInterviewId());
        entity.setQuestionId(item.getQuestionId());
        entity.setQuestionTextSnapshot(item.getQuestionTextSnapshot());
        if (item.getCategory() != null) {
            try {
                entity.setCategory(InterviewQuestionCategory.valueOf(item.getCategory()));
            } catch (IllegalArgumentException ignored) {
                // Stale/unrecognised value on an older record; leave it unset rather than fail the read.
            }
        }
        entity.setPanelistUserId(item.getPanelistUserId());
        entity.setScore(item.getScore());
        entity.setNote(item.getNote());
        if (item.getSubmittedAt() != null) {
            entity.setSubmittedAt(TimestampUtils.parseTimestamp(item.getSubmittedAt()));
        }
        return entity;
    }

    @Override
    protected InterviewQuestionScoreItem toItem(InterviewQuestionScore entity) {
        var item = new InterviewQuestionScoreItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();
        String submittedAtStr = entity.getSubmittedAt() != null ? entity.getSubmittedAt().format(ISO_FMT) : "";

        item.setPk("TENANT#" + tenantId);
        item.setSk("INTERVIEW_QUESTION_SCORE#" + id);

        item.setGsi2pk("IQSCORE_INTERVIEW#" + entity.getInterviewId());
        item.setGsi2sk("INTERVIEW_QUESTION_SCORE#" + submittedAtStr);

        item.setGsi4pk("IQSCORE_UNIQUE#" + entity.getInterviewId() + "#" + entity.getQuestionId()
                + "#" + entity.getPanelistUserId());
        item.setGsi4sk("INTERVIEW_QUESTION_SCORE#" + id);

        item.setId(id);
        item.setTenantId(tenantId);
        item.setInterviewId(entity.getInterviewId());
        item.setQuestionId(entity.getQuestionId());
        item.setQuestionTextSnapshot(entity.getQuestionTextSnapshot());
        if (entity.getCategory() != null) {
            item.setCategory(entity.getCategory().name());
        }
        item.setPanelistUserId(entity.getPanelistUserId());
        item.setScore(entity.getScore());
        item.setNote(entity.getNote());
        if (entity.getSubmittedAt() != null) {
            item.setSubmittedAt(submittedAtStr);
        }
        return item;
    }
}
