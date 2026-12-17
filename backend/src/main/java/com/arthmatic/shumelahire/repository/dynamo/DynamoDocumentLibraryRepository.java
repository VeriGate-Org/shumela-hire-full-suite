package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.DocumentLibraryCategory;
import com.arthmatic.shumelahire.entity.DocumentLibraryItem;
import com.arthmatic.shumelahire.repository.DocumentLibraryDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.DocumentLibraryItemItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the DocumentLibraryItem entity.
 * <p>
 * Key schema:
 * <pre>
 *   PK: TENANT#{tenantId}
 *   SK: DOCLIB#{id}
 * </pre>
 */
@Repository
public class DynamoDocumentLibraryRepository
        extends DynamoRepository<DocumentLibraryItemItem, DocumentLibraryItem>
        implements DocumentLibraryDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoDocumentLibraryRepository(DynamoDbClient dynamoDbClient,
                                            DynamoDbEnhancedClient enhancedClient,
                                            String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, DocumentLibraryItemItem.class);
    }

    @Override
    protected String entityType() {
        return "DOCLIB";
    }

    @Override
    protected DocumentLibraryItem afterSave(DocumentLibraryItemItem item, DocumentLibraryItem entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }

    @Override
    public List<DocumentLibraryItem> findActiveByCategory(DocumentLibraryCategory category) {
        return findAll().stream()
                .filter(d -> Boolean.TRUE.equals(d.getIsActive()))
                .filter(d -> category.equals(d.getCategory()))
                .sorted(Comparator.comparing(DocumentLibraryItem::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    @Override
    protected DocumentLibraryItem toEntity(DocumentLibraryItemItem item) {
        var entity = new DocumentLibraryItem();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        entity.setTitle(item.getTitle());
        entity.setDescription(item.getDescription());
        if (item.getCategory() != null) {
            entity.setCategory(DocumentLibraryCategory.valueOf(item.getCategory()));
        }
        entity.setFilename(item.getFilename());
        entity.setStorageKey(item.getStorageKey());
        if (item.getFileSize() != null) {
            entity.setFileSize(Long.valueOf(item.getFileSize()));
        }
        entity.setContentType(item.getContentType());
        if (item.getVersion() != null) {
            entity.setVersion(Integer.valueOf(item.getVersion()));
        }
        entity.setIsActive(item.getIsActive());
        entity.setUploadedBy(item.getUploadedBy());
        if (item.getCreatedAt() != null) {
            entity.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        if (item.getUpdatedAt() != null) {
            entity.setUpdatedAt(TimestampUtils.parseTimestamp(item.getUpdatedAt()));
        }
        return entity;
    }

    @Override
    protected DocumentLibraryItemItem toItem(DocumentLibraryItem entity) {
        var item = new DocumentLibraryItemItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();

        item.setPk("TENANT#" + tenantId);
        item.setSk(entitySk(id));

        item.setId(id);
        item.setTenantId(tenantId);
        item.setTitle(entity.getTitle());
        item.setDescription(entity.getDescription());
        item.setCategory(entity.getCategory() != null ? entity.getCategory().name() : null);
        item.setFilename(entity.getFilename());
        item.setStorageKey(entity.getStorageKey());
        if (entity.getFileSize() != null) {
            item.setFileSize(entity.getFileSize().toString());
        }
        item.setContentType(entity.getContentType());
        item.setVersion(entity.getVersion() != null ? entity.getVersion().toString() : "1");
        item.setIsActive(entity.getIsActive() != null ? entity.getIsActive() : Boolean.TRUE);
        item.setUploadedBy(entity.getUploadedBy());
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(entity.getCreatedAt().format(ISO_FMT));
        }
        if (entity.getUpdatedAt() != null) {
            item.setUpdatedAt(entity.getUpdatedAt().format(ISO_FMT));
        }

        return item;
    }
}
