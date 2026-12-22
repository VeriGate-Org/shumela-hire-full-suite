package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.InterviewQuestion;
import com.arthmatic.shumelahire.entity.InterviewQuestionSet;
import com.arthmatic.shumelahire.repository.InterviewQuestionSetDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.InterviewQuestionSetItem;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the InterviewQuestionSet entity.
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     INTERVIEW_QUESTION_SET#{id}
 *   GSI2PK: IQUESTIONSET_REQUISITION#{requisitionId}   GSI2SK: INTERVIEW_QUESTION_SET#{createdAt}
 * </pre>
 */
@Repository
public class DynamoInterviewQuestionSetRepository
        extends DynamoRepository<InterviewQuestionSetItem, InterviewQuestionSet>
        implements InterviewQuestionSetDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    public DynamoInterviewQuestionSetRepository(DynamoDbClient dynamoDbClient,
                                                DynamoDbEnhancedClient enhancedClient,
                                                String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, InterviewQuestionSetItem.class);
    }

    @Override
    protected String entityType() {
        return "INTERVIEW_QUESTION_SET";
    }

    // ── InterviewQuestionSetDataRepository implementation ────────────────────

    @Override
    public List<InterviewQuestionSet> findByRequisitionId(String requisitionId) {
        return queryGsiAll("GSI2", "IQUESTIONSET_REQUISITION#" + requisitionId);
    }

    @Override
    public List<InterviewQuestionSet> findActiveGeneric() {
        // Generic (non-requisition-specific) sets are rare per tenant; a full scan with an
        // in-memory filter is acceptable here, the same precedent
        // InterviewFeedbackDataRepository.findByApplicationId already uses for a similarly small,
        // infrequently-queried shape.
        return findAll().stream()
                .filter(s -> s.getRequisitionId() == null && Boolean.TRUE.equals(s.getIsActive()))
                .collect(Collectors.toList());
    }

    // ── Conversion: InterviewQuestionSetItem <-> InterviewQuestionSet ────────

    @Override
    protected InterviewQuestionSet toEntity(InterviewQuestionSetItem item) {
        var entity = new InterviewQuestionSet();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        entity.setTitle(item.getTitle());
        entity.setRequisitionId(item.getRequisitionId());
        entity.setIsActive(item.getIsActive());
        entity.setCreatedBy(item.getCreatedBy());
        if (item.getCreatedAt() != null) {
            entity.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        if (item.getUpdatedAt() != null) {
            entity.setUpdatedAt(TimestampUtils.parseTimestamp(item.getUpdatedAt()));
        }
        if (item.getQuestionsJson() != null) {
            try {
                entity.setQuestions(MAPPER.readValue(item.getQuestionsJson(),
                        new TypeReference<List<InterviewQuestion>>() {}));
            } catch (JsonProcessingException e) {
                // A malformed list must not make the set unreadable.
                entity.setQuestions(new ArrayList<>());
            }
        }
        return entity;
    }

    @Override
    protected InterviewQuestionSetItem toItem(InterviewQuestionSet entity) {
        var item = new InterviewQuestionSetItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();
        String createdAtStr = entity.getCreatedAt() != null ? entity.getCreatedAt().format(ISO_FMT) : "";

        item.setPk("TENANT#" + tenantId);
        item.setSk("INTERVIEW_QUESTION_SET#" + id);

        item.setGsi2pk("IQUESTIONSET_REQUISITION#" + (entity.getRequisitionId() != null ? entity.getRequisitionId() : ""));
        item.setGsi2sk("INTERVIEW_QUESTION_SET#" + createdAtStr);

        item.setId(id);
        item.setTenantId(tenantId);
        item.setTitle(entity.getTitle());
        item.setRequisitionId(entity.getRequisitionId());
        item.setIsActive(entity.getIsActive());
        item.setCreatedBy(entity.getCreatedBy());
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(createdAtStr);
        }
        if (entity.getUpdatedAt() != null) {
            item.setUpdatedAt(entity.getUpdatedAt().format(ISO_FMT));
        }
        if (entity.getQuestions() != null && !entity.getQuestions().isEmpty()) {
            try {
                item.setQuestionsJson(MAPPER.writeValueAsString(entity.getQuestions()));
            } catch (JsonProcessingException e) {
                item.setQuestionsJson(null);
            }
        }
        return item;
    }
}
