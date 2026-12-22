package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ReferenceCheck;
import com.arthmatic.shumelahire.entity.ReferenceCheckCompletionMethod;
import com.arthmatic.shumelahire.entity.ReferenceCheckResponse;
import com.arthmatic.shumelahire.entity.ReferenceCheckStatus;
import com.arthmatic.shumelahire.repository.ReferenceCheckDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.ReferenceCheckItem;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the ReferenceCheck entity.
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     REFCHECK#{id}
 *   GSI2PK: REFCHECK_APP#{applicationId}   GSI2SK: REFCHECK#{createdAt}
 *   GSI3PK: REFCHECK_TOKEN#{accessToken}   GSI3SK: REFCHECK#{id}
 * </pre>
 * {@code findSentBefore} is an in-memory filter over {@code findAll()} — same precedent as
 * {@code DynamoConsentRequestRepository#findByHandledManuallyTrueAndStatus}, not a new index.
 */
@Repository
public class DynamoReferenceCheckRepository
        extends DynamoRepository<ReferenceCheckItem, ReferenceCheck>
        implements ReferenceCheckDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    public DynamoReferenceCheckRepository(DynamoDbClient dynamoDbClient,
                                           DynamoDbEnhancedClient enhancedClient,
                                           String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, ReferenceCheckItem.class);
    }

    @Override
    protected String entityType() {
        return "REFCHECK";
    }

    @Override
    protected ReferenceCheck afterSave(ReferenceCheckItem item, ReferenceCheck entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }

    @Override
    public List<ReferenceCheck> findByApplicationIdOrderByCreatedAtDesc(String applicationId) {
        return queryGsiAll("GSI2", "REFCHECK_APP#" + applicationId).stream()
                .sorted(Comparator.comparing(ReferenceCheck::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    @Override
    public Optional<ReferenceCheck> findByAccessToken(String accessToken) {
        if (accessToken == null || accessToken.isBlank()) {
            return Optional.empty();
        }
        return findByGsiUnique("GSI3", "REFCHECK_TOKEN#" + accessToken);
    }

    @Override
    public List<ReferenceCheck> findSentBefore(LocalDateTime cutoff) {
        return findAll().stream()
                .filter(rc -> rc.getStatus() == ReferenceCheckStatus.SENT
                        && rc.getSentAt() != null
                        && rc.getSentAt().isBefore(cutoff))
                .sorted(Comparator.comparing(ReferenceCheck::getSentAt, Comparator.nullsLast(Comparator.naturalOrder())))
                .collect(Collectors.toList());
    }

    @Override
    protected ReferenceCheck toEntity(ReferenceCheckItem item) {
        var entity = new ReferenceCheck();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        if (item.getApplicationId() != null) {
            Application application = new Application();
            application.setId(item.getApplicationId());
            entity.setApplication(application);
        }
        entity.setRefereeName(item.getRefereeName());
        entity.setRefereeEmail(item.getRefereeEmail());
        entity.setRefereePhone(item.getRefereePhone());
        entity.setRelationshipToApplicant(item.getRelationshipToApplicant());
        if (item.getStatus() != null) {
            entity.setStatus(ReferenceCheckStatus.valueOf(item.getStatus()));
        }
        if (item.getCompletionMethod() != null) {
            entity.setCompletionMethod(ReferenceCheckCompletionMethod.valueOf(item.getCompletionMethod()));
        }
        entity.setCompletedByUserId(item.getCompletedByUserId());
        entity.setAccessToken(item.getAccessToken());
        if (item.getTokenExpiresAt() != null) {
            entity.setTokenExpiresAt(TimestampUtils.parseTimestamp(item.getTokenExpiresAt()));
        }
        entity.setRequestedBy(item.getRequestedBy());
        if (item.getRequestedAt() != null) {
            entity.setRequestedAt(TimestampUtils.parseTimestamp(item.getRequestedAt()));
        }
        if (item.getSentAt() != null) {
            entity.setSentAt(TimestampUtils.parseTimestamp(item.getSentAt()));
        }
        if (item.getCompletedAt() != null) {
            entity.setCompletedAt(TimestampUtils.parseTimestamp(item.getCompletedAt()));
        }
        if (item.getLastReminderSentAt() != null) {
            entity.setLastReminderSentAt(TimestampUtils.parseTimestamp(item.getLastReminderSentAt()));
        }
        if (item.getResponsesJson() != null) {
            try {
                entity.setResponses(MAPPER.readValue(item.getResponsesJson(),
                        new TypeReference<List<ReferenceCheckResponse>>() {}));
            } catch (JsonProcessingException e) {
                // A malformed responses blob must not make the record unreadable.
                entity.setResponses(new ArrayList<>());
            }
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
    protected ReferenceCheckItem toItem(ReferenceCheck entity) {
        var item = new ReferenceCheckItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();

        item.setPk("TENANT#" + tenantId);
        item.setSk(entitySk(id));

        String applicationId = entity.getApplication() != null ? entity.getApplication().getId() : null;
        String createdAtStr = entity.getCreatedAt() != null ? entity.getCreatedAt().format(ISO_FMT) : "";
        item.setGsi2pk("REFCHECK_APP#" + (applicationId != null ? applicationId : "UNKNOWN"));
        item.setGsi2sk(entitySk(createdAtStr));

        // The token GSI entry is deliberately omitted once there is no token to look up by
        // (e.g. a hypothetical future record created with no self-service link at all) — an
        // empty-string GSI key would otherwise collide across every such record.
        if (entity.getAccessToken() != null && !entity.getAccessToken().isBlank()) {
            item.setGsi3pk("REFCHECK_TOKEN#" + entity.getAccessToken());
            item.setGsi3sk(entitySk(id));
        }

        item.setId(id);
        item.setTenantId(tenantId);
        item.setApplicationId(applicationId);
        item.setRefereeName(entity.getRefereeName());
        item.setRefereeEmail(entity.getRefereeEmail());
        item.setRefereePhone(entity.getRefereePhone());
        item.setRelationshipToApplicant(entity.getRelationshipToApplicant());
        item.setStatus(entity.getStatus() != null ? entity.getStatus().name() : ReferenceCheckStatus.PENDING_SEND.name());
        item.setCompletionMethod(entity.getCompletionMethod() != null ? entity.getCompletionMethod().name() : null);
        item.setCompletedByUserId(entity.getCompletedByUserId());
        item.setAccessToken(entity.getAccessToken());
        if (entity.getTokenExpiresAt() != null) {
            item.setTokenExpiresAt(entity.getTokenExpiresAt().format(ISO_FMT));
        }
        item.setRequestedBy(entity.getRequestedBy());
        if (entity.getRequestedAt() != null) {
            item.setRequestedAt(entity.getRequestedAt().format(ISO_FMT));
        }
        if (entity.getSentAt() != null) {
            item.setSentAt(entity.getSentAt().format(ISO_FMT));
        }
        if (entity.getCompletedAt() != null) {
            item.setCompletedAt(entity.getCompletedAt().format(ISO_FMT));
        }
        if (entity.getLastReminderSentAt() != null) {
            item.setLastReminderSentAt(entity.getLastReminderSentAt().format(ISO_FMT));
        }
        if (entity.getResponses() != null && !entity.getResponses().isEmpty()) {
            try {
                item.setResponsesJson(MAPPER.writeValueAsString(entity.getResponses()));
            } catch (JsonProcessingException e) {
                item.setResponsesJson(null);
            }
        }
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(createdAtStr);
        }
        if (entity.getUpdatedAt() != null) {
            item.setUpdatedAt(entity.getUpdatedAt().format(ISO_FMT));
        }

        return item;
    }
}
