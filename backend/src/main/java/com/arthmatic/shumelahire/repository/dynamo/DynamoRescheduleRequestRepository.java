package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.RescheduleRequest;
import com.arthmatic.shumelahire.entity.RescheduleRequestStatus;
import com.arthmatic.shumelahire.repository.RescheduleRequestDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.RescheduleRequestItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * DynamoDB repository for the RescheduleRequest entity — register #118.
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     RESCHEDULE_REQUEST#{id}
 *   GSI1PK: RESCHEDULEREQ_STATUS#{tenantId}#{status}  GSI1SK: RESCHEDULE_REQUEST#{createdAt}
 *   GSI2PK: RESCHEDULEREQ_INTERVIEW#{interviewId}     GSI2SK: RESCHEDULE_REQUEST#{createdAt}
 * </pre>
 */
@Repository
public class DynamoRescheduleRequestRepository
        extends DynamoRepository<RescheduleRequestItem, RescheduleRequest>
        implements RescheduleRequestDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoRescheduleRequestRepository(DynamoDbClient dynamoDbClient,
                                             DynamoDbEnhancedClient enhancedClient,
                                             String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, RescheduleRequestItem.class);
    }

    @Override
    protected String entityType() {
        return "RESCHEDULE_REQUEST";
    }

    @Override
    public List<RescheduleRequest> findByInterviewId(String interviewId) {
        return queryGsiAll("GSI2", "RESCHEDULEREQ_INTERVIEW#" + interviewId);
    }

    @Override
    public List<RescheduleRequest> findByStatus(RescheduleRequestStatus status) {
        return queryGsiAll("GSI1", "RESCHEDULEREQ_STATUS#" + currentTenantId() + "#" + status.name());
    }

    @Override
    protected RescheduleRequest toEntity(RescheduleRequestItem item) {
        RescheduleRequest entity = new RescheduleRequest();
        entity.setId(item.getId());
        entity.setTenantId(item.getTenantId());
        entity.setInterviewId(item.getInterviewId());
        entity.setRequestedBy(item.getRequestedBy());
        entity.setReason(item.getReason());
        entity.setProposedAt(parse(item.getProposedAt()));
        if (item.getStatus() != null) {
            entity.setStatus(RescheduleRequestStatus.valueOf(item.getStatus()));
        }
        entity.setDecisionNote(item.getDecisionNote());
        entity.setActionedBy(item.getActionedBy());
        entity.setActionedAt(parse(item.getActionedAt()));
        entity.setCreatedAt(parse(item.getCreatedAt()));
        return entity;
    }

    @Override
    protected RescheduleRequestItem toItem(RescheduleRequest entity) {
        var item = new RescheduleRequestItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();
        String createdAtStr = entity.getCreatedAt() != null ? entity.getCreatedAt().format(ISO_FMT) : "";
        String status = entity.getStatus() != null
                ? entity.getStatus().name() : RescheduleRequestStatus.PENDING.name();

        item.setPk("TENANT#" + tenantId);
        item.setSk("RESCHEDULE_REQUEST#" + id);

        item.setGsi1pk("RESCHEDULEREQ_STATUS#" + tenantId + "#" + status);
        item.setGsi1sk("RESCHEDULE_REQUEST#" + createdAtStr);

        item.setGsi2pk("RESCHEDULEREQ_INTERVIEW#" + entity.getInterviewId());
        item.setGsi2sk("RESCHEDULE_REQUEST#" + createdAtStr);

        item.setId(id);
        item.setTenantId(tenantId);
        item.setInterviewId(entity.getInterviewId());
        item.setRequestedBy(entity.getRequestedBy());
        item.setReason(entity.getReason());
        if (entity.getProposedAt() != null) {
            item.setProposedAt(entity.getProposedAt().format(ISO_FMT));
        }
        item.setStatus(status);
        item.setDecisionNote(entity.getDecisionNote());
        item.setActionedBy(entity.getActionedBy());
        if (entity.getActionedAt() != null) {
            item.setActionedAt(entity.getActionedAt().format(ISO_FMT));
        }
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(createdAtStr);
        }
        return item;
    }

    /**
     * The generated id has to reach the caller.
     *
     * <p>The base implementation returns the entity untouched, which left
     * {@code POST /api/interview-question-sets} answering with {@code id: null} while the row
     * persisted with a real UUID — the create-then-select flows downstream had nothing to select.
     * Not repeating that here.
     */
    @Override
    protected RescheduleRequest afterSave(RescheduleRequestItem item, RescheduleRequest entity) {
        entity.setId(item.getId());
        entity.setTenantId(item.getTenantId());
        return entity;
    }

    private LocalDateTime parse(String value) {
        return value == null || value.isBlank() ? null : LocalDateTime.parse(value, ISO_FMT);
    }
}
