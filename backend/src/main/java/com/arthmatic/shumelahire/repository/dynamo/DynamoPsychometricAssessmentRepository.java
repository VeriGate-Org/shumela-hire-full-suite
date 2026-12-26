package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.PsychometricAssessment;
import com.arthmatic.shumelahire.entity.PsychometricAssessmentStatus;
import com.arthmatic.shumelahire.repository.PsychometricAssessmentDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.PsychometricAssessmentItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the PsychometricAssessment entity (register #57 follow-up).
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     PSYCHASSESS#{id}
 *   GSI2PK: PSYCHASSESS_APP#{applicationId}   GSI2SK: PSYCHASSESS#{createdAt}
 * </pre>
 */
@Repository
public class DynamoPsychometricAssessmentRepository
        extends DynamoRepository<PsychometricAssessmentItem, PsychometricAssessment>
        implements PsychometricAssessmentDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoPsychometricAssessmentRepository(DynamoDbClient dynamoDbClient,
                                                   DynamoDbEnhancedClient enhancedClient,
                                                   String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, PsychometricAssessmentItem.class);
    }

    @Override
    protected String entityType() {
        return "PSYCHASSESS";
    }

    @Override
    public List<PsychometricAssessment> findByApplicationIdOrderByCreatedAtDesc(String applicationId) {
        return queryGsiAll("GSI2", "PSYCHASSESS_APP#" + applicationId).stream()
                .sorted(Comparator.comparing(PsychometricAssessment::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    @Override
    protected PsychometricAssessment afterSave(PsychometricAssessmentItem item, PsychometricAssessment entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }

    @Override
    protected PsychometricAssessment toEntity(PsychometricAssessmentItem item) {
        var entity = new PsychometricAssessment();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());

        if (item.getApplicationId() != null) {
            var application = new Application();
            application.setId(item.getApplicationId());
            entity.setApplication(application);
        }

        entity.setConsentRequestId(item.getConsentRequestId());
        if (item.getStatus() != null) {
            entity.setStatus(PsychometricAssessmentStatus.valueOf(item.getStatus()));
        }
        if (item.getScheduledAt() != null) {
            entity.setScheduledAt(TimestampUtils.parseTimestamp(item.getScheduledAt()));
        }
        if (item.getCompletedAt() != null) {
            entity.setCompletedAt(TimestampUtils.parseTimestamp(item.getCompletedAt()));
        }
        entity.setReportDocumentKey(item.getReportDocumentKey());
        entity.setReportDocumentFilename(item.getReportDocumentFilename());
        entity.setRecommendation(item.getRecommendation());
        entity.setScore(item.getScore());
        entity.setRequestedBy(item.getRequestedBy());
        entity.setCompletedBy(item.getCompletedBy());
        if (item.getCreatedAt() != null) {
            entity.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        if (item.getUpdatedAt() != null) {
            entity.setUpdatedAt(TimestampUtils.parseTimestamp(item.getUpdatedAt()));
        }
        return entity;
    }

    @Override
    protected PsychometricAssessmentItem toItem(PsychometricAssessment entity) {
        var item = new PsychometricAssessmentItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();

        String applicationId = entity.getApplication() != null && entity.getApplication().getId() != null
                ? entity.getApplication().getId() : "UNKNOWN";
        String createdAtStr = entity.getCreatedAt() != null ? entity.getCreatedAt().format(ISO_FMT) : "";

        item.setPk("TENANT#" + tenantId);
        item.setSk("PSYCHASSESS#" + id);

        item.setGsi2pk("PSYCHASSESS_APP#" + applicationId);
        item.setGsi2sk("PSYCHASSESS#" + createdAtStr);

        item.setId(id);
        item.setTenantId(tenantId);
        item.setApplicationId(applicationId);
        item.setConsentRequestId(entity.getConsentRequestId());
        item.setStatus(entity.getStatus() != null ? entity.getStatus().name() : PsychometricAssessmentStatus.PENDING_CONSENT.name());
        if (entity.getScheduledAt() != null) {
            item.setScheduledAt(entity.getScheduledAt().format(ISO_FMT));
        }
        if (entity.getCompletedAt() != null) {
            item.setCompletedAt(entity.getCompletedAt().format(ISO_FMT));
        }
        item.setReportDocumentKey(entity.getReportDocumentKey());
        item.setReportDocumentFilename(entity.getReportDocumentFilename());
        item.setRecommendation(entity.getRecommendation());
        item.setScore(entity.getScore());
        item.setRequestedBy(entity.getRequestedBy());
        item.setCompletedBy(entity.getCompletedBy());
        item.setCreatedAt(createdAtStr);
        if (entity.getUpdatedAt() != null) {
            item.setUpdatedAt(entity.getUpdatedAt().format(ISO_FMT));
        }

        return item;
    }
}
