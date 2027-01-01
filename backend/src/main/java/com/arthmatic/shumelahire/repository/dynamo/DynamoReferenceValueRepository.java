package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.ReferenceListType;
import com.arthmatic.shumelahire.entity.ReferenceValue;
import com.arthmatic.shumelahire.repository.ReferenceValueDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.ReferenceValueItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for {@link ReferenceValue}.
 *
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     REFERENCE_VALUE#{id}
 *   GSI1PK: REFLIST#{tenantId}#{listType}                       GSI1SK: REFVALUE#{order}#{value}
 *   GSI4PK: REFVALUE_UNIQUE#{tenantId}#{listType}#{value}       GSI4SK: REFERENCE_VALUE#{id}
 * </pre>
 *
 * <p>Register #139. <b>The tenant is in both GSI partition keys, deliberately.</b> The department
 * repository alongside this one carries a comment about the time it was not: a GSI keyed on status
 * alone returned every active department in the table, so one customer's dropdown listed another
 * customer's organisational structure. A reference list is exactly that shape of data, and the same
 * mistake here would put uThukela's {@code B3/C1/C2/C3} grades in front of IDC.
 */
@Repository
public class DynamoReferenceValueRepository
        extends DynamoRepository<ReferenceValueItem, ReferenceValue>
        implements ReferenceValueDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoReferenceValueRepository(DynamoDbClient dynamoDbClient,
                                          DynamoDbEnhancedClient enhancedClient,
                                          String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, ReferenceValueItem.class);
    }

    @Override
    protected String entityType() {
        return "REFERENCE_VALUE";
    }

    /** Sort key padding, so 2 sorts before 10 rather than after it. */
    private static String orderKey(Integer displayOrder) {
        return String.format("%06d", displayOrder == null ? 0 : displayOrder);
    }

    private static Comparator<ReferenceValue> byDisplayOrder() {
        return Comparator
                .comparing((ReferenceValue v) -> v.getDisplayOrder() == null ? 0 : v.getDisplayOrder())
                .thenComparing(ReferenceValue::getValue, String.CASE_INSENSITIVE_ORDER);
    }

    // ── ReferenceValueDataRepository ─────────────────────────────────────────

    @Override
    public List<ReferenceValue> findByListType(ReferenceListType listType) {
        return queryGsiAll("GSI1", "REFLIST#" + currentTenantId() + "#" + listType.name()).stream()
                .sorted(byDisplayOrder())
                .collect(Collectors.toList());
    }

    @Override
    public List<ReferenceValue> findActiveByListType(ReferenceListType listType) {
        return findByListType(listType).stream()
                .filter(v -> !Boolean.FALSE.equals(v.getIsActive()))
                .collect(Collectors.toList());
    }

    @Override
    public Optional<ReferenceValue> findByListTypeAndValue(ReferenceListType listType, String value) {
        if (value == null) {
            return Optional.empty();
        }
        return findByGsiUnique("GSI4",
                "REFVALUE_UNIQUE#" + currentTenantId() + "#" + listType.name() + "#" + value.trim());
    }

    @Override
    public List<ReferenceValue> findByParentId(String parentId) {
        if (parentId == null) {
            return List.of();
        }
        // Reference lists are small per tenant — tens of rows, not thousands — so filtering the
        // tenant's own set is cheaper than carrying a fifth index for a relationship only
        // departments use.
        return findAll().stream()
                .filter(v -> parentId.equals(v.getParentId()))
                .sorted(byDisplayOrder())
                .collect(Collectors.toList());
    }

    // ── Conversion ───────────────────────────────────────────────────────────

    @Override
    protected ReferenceValue toEntity(ReferenceValueItem item) {
        var value = new ReferenceValue();
        if (item.getId() != null) {
            value.setId(item.getId());
        }
        value.setTenantId(item.getTenantId());
        if (item.getListType() != null) {
            try {
                value.setListType(ReferenceListType.valueOf(item.getListType()));
            } catch (IllegalArgumentException e) {
                // A list type retired from the enum leaves rows behind. Reading them back as null
                // keeps the rest of the record legible instead of failing the whole query.
                value.setListType(null);
            }
        }
        value.setValue(item.getValue());
        value.setLabel(item.getLabel());
        value.setDisplayOrder(item.getDisplayOrder());
        value.setIsActive(item.getIsActive());
        value.setParentId(item.getParentId());
        value.setSource(item.getSource());
        if (item.getCreatedAt() != null) {
            value.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        if (item.getUpdatedAt() != null) {
            value.setUpdatedAt(TimestampUtils.parseTimestamp(item.getUpdatedAt()));
        }
        return value;
    }

    @Override
    protected ReferenceValueItem toItem(ReferenceValue entity) {
        var item = new ReferenceValueItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : java.util.UUID.randomUUID().toString();
        String listType = entity.getListType() == null ? "UNKNOWN" : entity.getListType().name();
        String value = entity.getValue() == null ? "" : entity.getValue().trim();

        item.setPk("TENANT#" + tenantId);
        item.setSk("REFERENCE_VALUE#" + id);

        item.setGsi1pk("REFLIST#" + tenantId + "#" + listType);
        item.setGsi1sk("REFVALUE#" + orderKey(entity.getDisplayOrder()) + "#" + value);

        item.setGsi4pk("REFVALUE_UNIQUE#" + tenantId + "#" + listType + "#" + value);
        item.setGsi4sk("REFERENCE_VALUE#" + id);

        item.setId(id);
        item.setTenantId(tenantId);
        item.setListType(listType);
        item.setValue(value);
        item.setLabel(entity.getLabel());
        item.setDisplayOrder(entity.getDisplayOrder() == null ? 0 : entity.getDisplayOrder());
        item.setIsActive(entity.getIsActive() == null ? Boolean.TRUE : entity.getIsActive());
        item.setParentId(entity.getParentId());
        item.setSource(entity.getSource());
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(entity.getCreatedAt().format(ISO_FMT));
        }
        if (entity.getUpdatedAt() != null) {
            item.setUpdatedAt(entity.getUpdatedAt().format(ISO_FMT));
        }
        return item;
    }

    /**
     * Hand the generated id back to the caller.
     *
     * <p>{@code toItem} mints the id for a new row and sets it only on the item, so without this a
     * create returns an entity with a null id — the same defect registers #90 and #118 each hit
     * independently on their own new repositories.
     */
    @Override
    protected ReferenceValue afterSave(ReferenceValueItem item, ReferenceValue entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }
}
