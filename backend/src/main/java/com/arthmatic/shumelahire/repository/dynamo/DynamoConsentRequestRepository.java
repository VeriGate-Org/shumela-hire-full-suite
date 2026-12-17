package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.ConsentRequest;
import com.arthmatic.shumelahire.entity.ConsentRequestStatus;
import com.arthmatic.shumelahire.entity.ConsentType;
import com.arthmatic.shumelahire.repository.ConsentRequestDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.ConsentRequestItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the ConsentRequest entity.
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     CONSENTREQ#{id}
 *   GSI2PK: CONSENTREQ_APP#{applicationId}   GSI2SK: CONSENTREQ#{createdAt}
 * </pre>
 * {@code findByHandledManuallyTrueAndStatus} is an in-memory filter over {@code findAll()} —
 * consistent with how {@code ESignatureEventApplier}'s envelope-id lookups already work against
 * the Offer and EmployeeDocument repositories; not a new index.
 */
@Repository
public class DynamoConsentRequestRepository
        extends DynamoRepository<ConsentRequestItem, ConsentRequest>
        implements ConsentRequestDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoConsentRequestRepository(DynamoDbClient dynamoDbClient,
                                           DynamoDbEnhancedClient enhancedClient,
                                           String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, ConsentRequestItem.class);
    }

    @Override
    protected String entityType() {
        return "CONSENTREQ";
    }

    @Override
    protected ConsentRequest afterSave(ConsentRequestItem item, ConsentRequest entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }

    @Override
    public List<ConsentRequest> findByApplicationIdOrderByCreatedAtDesc(String applicationId) {
        return queryGsiAll("GSI2", "CONSENTREQ_APP#" + applicationId).stream()
                .sorted(Comparator.comparing(ConsentRequest::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    @Override
    public List<ConsentRequest> findByHandledManuallyTrueAndStatus(ConsentRequestStatus status) {
        return findAll().stream()
                .filter(c -> Boolean.TRUE.equals(c.getHandledManually()) && status == c.getStatus())
                .sorted(Comparator.comparing(ConsentRequest::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    @Override
    protected ConsentRequest toEntity(ConsentRequestItem item) {
        var entity = new ConsentRequest();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        if (item.getApplicationId() != null) {
            Application application = new Application();
            application.setId(item.getApplicationId());
            entity.setApplication(application);
        }
        if (item.getConsentType() != null) {
            entity.setConsentType(ConsentType.valueOf(item.getConsentType()));
        }
        entity.setCandidateName(item.getCandidateName());
        entity.setCandidateEmail(item.getCandidateEmail());
        entity.setAssessmentType(item.getAssessmentType());
        if (item.getStatus() != null) {
            entity.setStatus(ConsentRequestStatus.valueOf(item.getStatus()));
        }
        entity.setRequestedBy(item.getRequestedBy());
        if (item.getRequestedAt() != null) {
            entity.setRequestedAt(TimestampUtils.parseTimestamp(item.getRequestedAt()));
        }
        entity.setESignatureEnvelopeId(item.getESignatureEnvelopeId());
        entity.setESignatureProvider(item.getESignatureProvider());
        entity.setESignatureStatus(item.getESignatureStatus());
        if (item.getESignatureSentAt() != null) {
            entity.setESignatureSentAt(TimestampUtils.parseTimestamp(item.getESignatureSentAt()));
        }
        if (item.getESignatureCompletedAt() != null) {
            entity.setESignatureCompletedAt(TimestampUtils.parseTimestamp(item.getESignatureCompletedAt()));
        }
        entity.setESignatureSignerEmail(item.getESignatureSignerEmail());
        entity.setHandledManually(item.getHandledManually());
        entity.setManualHandlingReason(item.getManualHandlingReason());
        entity.setManuallyCompletedBy(item.getManuallyCompletedBy());
        if (item.getManuallyCompletedAt() != null) {
            entity.setManuallyCompletedAt(TimestampUtils.parseTimestamp(item.getManuallyCompletedAt()));
        }
        entity.setManualCompletionNote(item.getManualCompletionNote());
        if (item.getCreatedAt() != null) {
            entity.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        if (item.getUpdatedAt() != null) {
            entity.setUpdatedAt(TimestampUtils.parseTimestamp(item.getUpdatedAt()));
        }
        return entity;
    }

    @Override
    protected ConsentRequestItem toItem(ConsentRequest entity) {
        var item = new ConsentRequestItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();

        item.setPk("TENANT#" + tenantId);
        item.setSk(entitySk(id));

        String applicationId = entity.getApplication() != null ? entity.getApplication().getId() : null;
        String createdAtStr = entity.getCreatedAt() != null ? entity.getCreatedAt().format(ISO_FMT) : "";
        item.setGsi2pk("CONSENTREQ_APP#" + (applicationId != null ? applicationId : "UNKNOWN"));
        item.setGsi2sk(entitySk(createdAtStr));

        item.setId(id);
        item.setTenantId(tenantId);
        item.setApplicationId(applicationId);
        item.setConsentType(entity.getConsentType() != null ? entity.getConsentType().name() : null);
        item.setCandidateName(entity.getCandidateName());
        item.setCandidateEmail(entity.getCandidateEmail());
        item.setAssessmentType(entity.getAssessmentType());
        item.setStatus(entity.getStatus() != null ? entity.getStatus().name() : ConsentRequestStatus.PENDING_SEND.name());
        item.setRequestedBy(entity.getRequestedBy());
        if (entity.getRequestedAt() != null) {
            item.setRequestedAt(entity.getRequestedAt().format(ISO_FMT));
        }
        item.setESignatureEnvelopeId(entity.getESignatureEnvelopeId());
        item.setESignatureProvider(entity.getESignatureProvider());
        item.setESignatureStatus(entity.getESignatureStatus());
        if (entity.getESignatureSentAt() != null) {
            item.setESignatureSentAt(entity.getESignatureSentAt().format(ISO_FMT));
        }
        if (entity.getESignatureCompletedAt() != null) {
            item.setESignatureCompletedAt(entity.getESignatureCompletedAt().format(ISO_FMT));
        }
        item.setESignatureSignerEmail(entity.getESignatureSignerEmail());
        item.setHandledManually(entity.getHandledManually() != null ? entity.getHandledManually() : Boolean.FALSE);
        item.setManualHandlingReason(entity.getManualHandlingReason());
        item.setManuallyCompletedBy(entity.getManuallyCompletedBy());
        if (entity.getManuallyCompletedAt() != null) {
            item.setManuallyCompletedAt(entity.getManuallyCompletedAt().format(ISO_FMT));
        }
        item.setManualCompletionNote(entity.getManualCompletionNote());
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(createdAtStr);
        }
        if (entity.getUpdatedAt() != null) {
            item.setUpdatedAt(entity.getUpdatedAt().format(ISO_FMT));
        }

        return item;
    }
}
