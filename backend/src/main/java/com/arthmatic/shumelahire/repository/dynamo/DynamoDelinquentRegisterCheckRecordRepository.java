package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.Application;
import com.arthmatic.shumelahire.entity.DelinquentRegisterCheckRecord;
import com.arthmatic.shumelahire.repository.DelinquentRegisterCheckRecordDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.DelinquentRegisterCheckRecordItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the DelinquentRegisterCheckRecord entity — register #84.
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     DELINQUENTCHECK#{id}
 *   GSI2PK: DELINQUENTCHECK_APP#{applicationId}   GSI2SK: DELINQUENTCHECK#{checkedAt}
 * </pre>
 * Same shape as {@code DynamoReferenceCheckRepository}'s GSI2 — an append-only history, newest
 * first, {@code findLatestByApplicationId} just taking the head of that list.
 */
@Repository
public class DynamoDelinquentRegisterCheckRecordRepository
        extends DynamoRepository<DelinquentRegisterCheckRecordItem, DelinquentRegisterCheckRecord>
        implements DelinquentRegisterCheckRecordDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoDelinquentRegisterCheckRecordRepository(DynamoDbClient dynamoDbClient,
                                                           DynamoDbEnhancedClient enhancedClient,
                                                           String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, DelinquentRegisterCheckRecordItem.class);
    }

    @Override
    protected String entityType() {
        return "DELINQUENTCHECK";
    }

    @Override
    protected DelinquentRegisterCheckRecord afterSave(DelinquentRegisterCheckRecordItem item, DelinquentRegisterCheckRecord entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }

    @Override
    public List<DelinquentRegisterCheckRecord> findByApplicationIdOrderByCheckedAtDesc(String applicationId) {
        return queryGsiAll("GSI2", "DELINQUENTCHECK_APP#" + applicationId).stream()
                .sorted(Comparator.comparing(DelinquentRegisterCheckRecord::getCheckedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    @Override
    protected DelinquentRegisterCheckRecord toEntity(DelinquentRegisterCheckRecordItem item) {
        var entity = new DelinquentRegisterCheckRecord();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        if (item.getApplicationId() != null) {
            Application application = new Application();
            application.setId(item.getApplicationId());
            entity.setApplication(application);
        }
        entity.setMatched(Boolean.parseBoolean(item.getMatched()));
        entity.setMatchedName(item.getMatchedName());
        entity.setMatchedCategory(item.getMatchedCategory());
        entity.setMatchedReason(item.getMatchedReason());
        entity.setCheckedByUserId(item.getCheckedByUserId());
        if (item.getCheckedAt() != null) {
            entity.setCheckedAt(TimestampUtils.parseTimestamp(item.getCheckedAt()));
        }
        return entity;
    }

    @Override
    protected DelinquentRegisterCheckRecordItem toItem(DelinquentRegisterCheckRecord entity) {
        var item = new DelinquentRegisterCheckRecordItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();

        item.setPk("TENANT#" + tenantId);
        item.setSk(entitySk(id));

        String applicationId = entity.getApplication() != null ? entity.getApplication().getId() : null;
        String checkedAtStr = entity.getCheckedAt() != null ? entity.getCheckedAt().format(ISO_FMT) : "";
        item.setGsi2pk("DELINQUENTCHECK_APP#" + (applicationId != null ? applicationId : "UNKNOWN"));
        item.setGsi2sk(entitySk(checkedAtStr));

        item.setId(id);
        item.setTenantId(tenantId);
        item.setApplicationId(applicationId);
        item.setMatched(Boolean.toString(entity.isMatched()));
        item.setMatchedName(entity.getMatchedName());
        item.setMatchedCategory(entity.getMatchedCategory());
        item.setMatchedReason(entity.getMatchedReason());
        item.setCheckedByUserId(entity.getCheckedByUserId());
        if (entity.getCheckedAt() != null) {
            item.setCheckedAt(checkedAtStr);
        }

        return item;
    }
}
