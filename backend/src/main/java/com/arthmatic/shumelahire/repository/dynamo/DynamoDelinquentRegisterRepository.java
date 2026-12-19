package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.DelinquentRegisterEntry;
import com.arthmatic.shumelahire.repository.DelinquentRegisterDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.DelinquentRegisterEntryItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * DynamoDB repository for the DelinquentRegisterEntry entity (register #17).
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     DELINQUENT_ENTRY#{id}
 *   GSI1PK: DELINQUENT_IDNUM#{tenantId}#{idNumber}   GSI1SK: DELINQUENT_ENTRY#{id}
 * </pre>
 */
@Repository
public class DynamoDelinquentRegisterRepository
        extends DynamoRepository<DelinquentRegisterEntryItem, DelinquentRegisterEntry>
        implements DelinquentRegisterDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoDelinquentRegisterRepository(DynamoDbClient dynamoDbClient,
                                               DynamoDbEnhancedClient enhancedClient,
                                               String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, DelinquentRegisterEntryItem.class);
    }

    @Override
    protected String entityType() {
        return "DELINQUENT_ENTRY";
    }

    @Override
    public Optional<DelinquentRegisterEntry> findByIdNumber(String idNumber) {
        String tenantId = currentTenantId();
        return findByGsiUnique("GSI1", "DELINQUENT_IDNUM#" + tenantId + "#" + idNumber);
    }

    @Override
    protected DelinquentRegisterEntry toEntity(DelinquentRegisterEntryItem item) {
        var entity = new DelinquentRegisterEntry();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        entity.setIdNumber(item.getIdNumber());
        entity.setName(item.getName());
        entity.setCategory(item.getCategory());
        entity.setReason(item.getReason());
        entity.setSource(item.getSource());
        if (item.getAddedAt() != null) {
            entity.setAddedAt(TimestampUtils.parseTimestamp(item.getAddedAt()));
        }
        return entity;
    }

    @Override
    protected DelinquentRegisterEntry afterSave(DelinquentRegisterEntryItem item, DelinquentRegisterEntry entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }

    @Override
    protected DelinquentRegisterEntryItem toItem(DelinquentRegisterEntry entity) {
        var item = new DelinquentRegisterEntryItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();

        item.setPk("TENANT#" + tenantId);
        item.setSk("DELINQUENT_ENTRY#" + id);

        item.setGsi1pk("DELINQUENT_IDNUM#" + tenantId + "#" + entity.getIdNumber());
        item.setGsi1sk("DELINQUENT_ENTRY#" + id);

        item.setId(id);
        item.setTenantId(tenantId);
        item.setIdNumber(entity.getIdNumber());
        item.setName(entity.getName());
        item.setCategory(entity.getCategory());
        item.setReason(entity.getReason());
        item.setSource(entity.getSource());
        if (entity.getAddedAt() != null) {
            item.setAddedAt(entity.getAddedAt().format(ISO_FMT));
        }

        return item;
    }
}
