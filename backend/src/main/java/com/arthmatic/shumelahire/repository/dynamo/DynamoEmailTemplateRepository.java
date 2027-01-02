package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.EmailClause;
import com.arthmatic.shumelahire.entity.EmailTemplate;
import com.arthmatic.shumelahire.entity.EmailTemplateKind;
import com.arthmatic.shumelahire.repository.EmailTemplateDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.EmailTemplateItem;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the EmailTemplate entity. See {@link EmailTemplateItem} for the key
 * schema.
 */
@Repository
public class DynamoEmailTemplateRepository extends DynamoRepository<EmailTemplateItem, EmailTemplate>
        implements EmailTemplateDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public DynamoEmailTemplateRepository(DynamoDbClient dynamoDbClient,
                                          DynamoDbEnhancedClient enhancedClient,
                                          String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, EmailTemplateItem.class);
    }

    @Override
    protected String entityType() {
        return "EMAILTEMPLATE";
    }

    @Override
    public Optional<EmailTemplate> findActiveByKind(EmailTemplateKind kind) {
        return findByKind(kind).stream()
                .filter(t -> Boolean.TRUE.equals(t.getIsActive()))
                .findFirst();
    }

    @Override
    public List<EmailTemplate> findByKind(EmailTemplateKind kind) {
        return queryGsiAll("GSI1", "EMAILTEMPLATE_KIND#" + kind.name()).stream()
                .sorted(Comparator.comparing(EmailTemplate::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    @Override
    protected EmailTemplate toEntity(EmailTemplateItem item) {
        var entity = new EmailTemplate();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        if (item.getKind() != null) {
            entity.setKind(EmailTemplateKind.valueOf(item.getKind()));
        }
        entity.setVersionNumber(item.getVersionNumber());
        if (item.getEffectiveFrom() != null) {
            entity.setEffectiveFrom(LocalDate.parse(item.getEffectiveFrom()));
        }
        entity.setIsActive(item.getIsActive());
        if (item.getClausesJson() != null) {
            try {
                entity.setClauses(MAPPER.readValue(item.getClausesJson(),
                        new TypeReference<List<EmailClause>>() {}));
            } catch (JsonProcessingException e) {
                entity.setClauses(new ArrayList<>());
            }
        }
        entity.setCreatedBy(item.getCreatedBy());
        if (item.getCreatedAt() != null) {
            entity.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        return entity;
    }

    @Override
    protected EmailTemplateItem toItem(EmailTemplate entity) {
        var item = new EmailTemplateItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();
        String createdAtStr = entity.getCreatedAt() != null
                ? entity.getCreatedAt().format(ISO_FMT) : LocalDateTime.now().format(ISO_FMT);

        item.setPk("TENANT#" + tenantId);
        item.setSk(entitySk(id));

        String kind = entity.getKind() != null ? entity.getKind().name() : "";
        item.setGsi1pk("EMAILTEMPLATE_KIND#" + kind);
        item.setGsi1sk("EMAILTEMPLATE#" + createdAtStr);

        item.setId(id);
        item.setTenantId(tenantId);
        item.setKind(kind.isEmpty() ? null : kind);
        item.setVersionNumber(entity.getVersionNumber());
        if (entity.getEffectiveFrom() != null) {
            item.setEffectiveFrom(entity.getEffectiveFrom().toString());
        }
        item.setIsActive(entity.getIsActive());
        try {
            item.setClausesJson(MAPPER.writeValueAsString(entity.getClauses()));
        } catch (JsonProcessingException e) {
            item.setClausesJson(null);
        }
        item.setCreatedBy(entity.getCreatedBy());
        item.setCreatedAt(createdAtStr);

        return item;
    }

    @Override
    protected EmailTemplate afterSave(EmailTemplateItem item, EmailTemplate entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }
}
