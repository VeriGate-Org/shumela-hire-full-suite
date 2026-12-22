package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.ContractClause;
import com.arthmatic.shumelahire.entity.ContractDocumentKind;
import com.arthmatic.shumelahire.entity.ContractTemplate;
import com.arthmatic.shumelahire.repository.ContractTemplateDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.ContractTemplateItem;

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
 * DynamoDB repository for the ContractTemplate entity. See {@link ContractTemplateItem} for the
 * key schema.
 */
@Repository
public class DynamoContractTemplateRepository extends DynamoRepository<ContractTemplateItem, ContractTemplate>
        implements ContractTemplateDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public DynamoContractTemplateRepository(DynamoDbClient dynamoDbClient,
                                             DynamoDbEnhancedClient enhancedClient,
                                             String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, ContractTemplateItem.class);
    }

    @Override
    protected String entityType() {
        return "CONTRACTTEMPLATE";
    }

    @Override
    public Optional<ContractTemplate> findActiveByDocumentKind(ContractDocumentKind documentKind) {
        return findByDocumentKind(documentKind).stream()
                .filter(t -> Boolean.TRUE.equals(t.getIsActive()))
                .findFirst();
    }

    @Override
    public List<ContractTemplate> findByDocumentKind(ContractDocumentKind documentKind) {
        return queryGsiAll("GSI1", "CONTRACTTEMPLATE_KIND#" + documentKind.name()).stream()
                .sorted(Comparator.comparing(ContractTemplate::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
    }

    @Override
    protected ContractTemplate toEntity(ContractTemplateItem item) {
        var entity = new ContractTemplate();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        if (item.getDocumentKind() != null) {
            entity.setDocumentKind(ContractDocumentKind.valueOf(item.getDocumentKind()));
        }
        entity.setVersionNumber(item.getVersionNumber());
        if (item.getEffectiveFrom() != null) {
            entity.setEffectiveFrom(LocalDate.parse(item.getEffectiveFrom()));
        }
        entity.setIsActive(item.getIsActive());
        if (item.getClausesJson() != null) {
            try {
                entity.setClauses(MAPPER.readValue(item.getClausesJson(),
                        new TypeReference<List<ContractClause>>() {}));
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
    protected ContractTemplateItem toItem(ContractTemplate entity) {
        var item = new ContractTemplateItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();
        String createdAtStr = entity.getCreatedAt() != null
                ? entity.getCreatedAt().format(ISO_FMT) : LocalDateTime.now().format(ISO_FMT);

        item.setPk("TENANT#" + tenantId);
        item.setSk(entitySk(id));

        String documentKind = entity.getDocumentKind() != null ? entity.getDocumentKind().name() : "";
        item.setGsi1pk("CONTRACTTEMPLATE_KIND#" + documentKind);
        item.setGsi1sk("CONTRACTTEMPLATE#" + createdAtStr);

        item.setId(id);
        item.setTenantId(tenantId);
        item.setDocumentKind(documentKind.isEmpty() ? null : documentKind);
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
    protected ContractTemplate afterSave(ContractTemplateItem item, ContractTemplate entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }
}
