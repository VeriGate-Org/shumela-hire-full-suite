package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.ReferenceCheckTemplate;
import com.arthmatic.shumelahire.repository.ReferenceCheckTemplateDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.ReferenceCheckTemplateItem;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * DynamoDB repository for the ReferenceCheckTemplate entity — a single well-known record per
 * tenant (id {@code "default"}), not a collection; no GSI needed.
 */
@Repository
public class DynamoReferenceCheckTemplateRepository
        extends DynamoRepository<ReferenceCheckTemplateItem, ReferenceCheckTemplate>
        implements ReferenceCheckTemplateDataRepository {

    private static final String DEFAULT_ID = "default";
    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public DynamoReferenceCheckTemplateRepository(DynamoDbClient dynamoDbClient,
                                                    DynamoDbEnhancedClient enhancedClient,
                                                    String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, ReferenceCheckTemplateItem.class);
    }

    @Override
    protected String entityType() {
        return "REFCHECKTEMPLATE";
    }

    @Override
    public Optional<ReferenceCheckTemplate> findActive() {
        return findById(DEFAULT_ID);
    }

    @Override
    public ReferenceCheckTemplate save(ReferenceCheckTemplate entity) {
        entity.setId(DEFAULT_ID);
        return super.save(entity);
    }

    @Override
    protected ReferenceCheckTemplate toEntity(ReferenceCheckTemplateItem item) {
        var entity = new ReferenceCheckTemplate();
        entity.setId(item.getId() != null ? item.getId() : DEFAULT_ID);
        entity.setTenantId(item.getTenantId());
        if (item.getQuestionsJson() != null) {
            try {
                entity.setQuestions(MAPPER.readValue(item.getQuestionsJson(),
                        new TypeReference<List<String>>() {}));
            } catch (JsonProcessingException e) {
                entity.setQuestions(new ArrayList<>());
            }
        }
        entity.setUpdatedByUserId(item.getUpdatedByUserId());
        if (item.getUpdatedAt() != null) {
            entity.setUpdatedAt(TimestampUtils.parseTimestamp(item.getUpdatedAt()));
        }
        if (item.getCreatedAt() != null) {
            entity.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        return entity;
    }

    @Override
    protected ReferenceCheckTemplateItem toItem(ReferenceCheckTemplate entity) {
        var item = new ReferenceCheckTemplateItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : DEFAULT_ID;

        item.setPk("TENANT#" + tenantId);
        item.setSk(entitySk(id));
        item.setId(id);
        item.setTenantId(tenantId);
        if (entity.getQuestions() != null) {
            try {
                item.setQuestionsJson(MAPPER.writeValueAsString(entity.getQuestions()));
            } catch (JsonProcessingException e) {
                item.setQuestionsJson(null);
            }
        }
        item.setUpdatedByUserId(entity.getUpdatedByUserId());
        if (entity.getUpdatedAt() != null) {
            item.setUpdatedAt(entity.getUpdatedAt().format(ISO_FMT));
        }
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(entity.getCreatedAt().format(ISO_FMT));
        }
        return item;
    }
}
