package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.PsychometricAssessmentConsent;
import com.arthmatic.shumelahire.entity.PsychometricConsentStatus;
import com.arthmatic.shumelahire.repository.PsychometricAssessmentConsentDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.PsychometricAssessmentConsentItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the PsychometricAssessmentConsent entity.
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     PSYCHCONSENT#{id}
 *   GSI2PK: PSYCHCONSENT_APP#{applicationId}   GSI2SK: PSYCHCONSENT#{createdAt}
 * </pre>
 */
@Repository
public class DynamoPsychometricAssessmentConsentRepository
        extends DynamoRepository<PsychometricAssessmentConsentItem, PsychometricAssessmentConsent>
        implements PsychometricAssessmentConsentDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoPsychometricAssessmentConsentRepository(DynamoDbClient dynamoDbClient,
                                                          DynamoDbEnhancedClient enhancedClient,
                                                          String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, PsychometricAssessmentConsentItem.class);
    }

    @Override
    protected String entityType() {
        return "PSYCHCONSENT";
    }

    @Override
    protected PsychometricAssessmentConsent afterSave(PsychometricAssessmentConsentItem item,
                                                        PsychometricAssessmentConsent entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }

    @Override
    public List<PsychometricAssessmentConsent> findByApplicationIdOrderByCreatedAtDesc(String applicationId) {
        return queryGsiAll("GSI2", "PSYCHCONSENT_APP#" + applicationId).stream()
                .sorted(Comparator.comparing(PsychometricAssessmentConsent::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    @Override
    protected PsychometricAssessmentConsent toEntity(PsychometricAssessmentConsentItem item) {
        var entity = new PsychometricAssessmentConsent();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        if (item.getApplicationId() != null) {
            Application application = new Application();
            application.setId(item.getApplicationId());
            entity.setApplication(application);
        }
        entity.setCandidateName(item.getCandidateName());
        entity.setCandidateEmail(item.getCandidateEmail());
        entity.setAssessmentType(item.getAssessmentType());
        if (item.getStatus() != null) {
            entity.setStatus(PsychometricConsentStatus.valueOf(item.getStatus()));
        }
        entity.setConsentObtained(item.getConsentObtained());
        if (item.getConsentObtainedAt() != null) {
            entity.setConsentObtainedAt(TimestampUtils.parseTimestamp(item.getConsentObtainedAt()));
        }
        entity.setRequestedBy(item.getRequestedBy());
        if (item.getCreatedAt() != null) {
            entity.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        if (item.getUpdatedAt() != null) {
            entity.setUpdatedAt(TimestampUtils.parseTimestamp(item.getUpdatedAt()));
        }
        return entity;
    }

    @Override
    protected PsychometricAssessmentConsentItem toItem(PsychometricAssessmentConsent entity) {
        var item = new PsychometricAssessmentConsentItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();

        item.setPk("TENANT#" + tenantId);
        item.setSk(entitySk(id));

        String applicationId = entity.getApplication() != null ? entity.getApplication().getId() : null;
        String createdAtStr = entity.getCreatedAt() != null ? entity.getCreatedAt().format(ISO_FMT) : "";
        item.setGsi2pk("PSYCHCONSENT_APP#" + (applicationId != null ? applicationId : "UNKNOWN"));
        item.setGsi2sk(entitySk(createdAtStr));

        item.setId(id);
        item.setTenantId(tenantId);
        item.setApplicationId(applicationId);
        item.setCandidateName(entity.getCandidateName());
        item.setCandidateEmail(entity.getCandidateEmail());
        item.setAssessmentType(entity.getAssessmentType());
        item.setStatus(entity.getStatus() != null ? entity.getStatus().name() : PsychometricConsentStatus.PENDING_CONSENT.name());
        item.setConsentObtained(entity.getConsentObtained());
        if (entity.getConsentObtainedAt() != null) {
            item.setConsentObtainedAt(entity.getConsentObtainedAt().format(ISO_FMT));
        }
        item.setRequestedBy(entity.getRequestedBy());
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(createdAtStr);
        }
        if (entity.getUpdatedAt() != null) {
            item.setUpdatedAt(entity.getUpdatedAt().format(ISO_FMT));
        }

        return item;
    }
}
