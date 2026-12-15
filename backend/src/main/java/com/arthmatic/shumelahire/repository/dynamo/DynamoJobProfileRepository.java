package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.JobProfile;
import com.arthmatic.shumelahire.entity.JobProfileStatus;
import com.arthmatic.shumelahire.repository.JobProfileDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.JobProfileItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the JobProfile entity.
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     JOBPROFILE#{id}
 *   GSI1PK: JOBPROFILE_STATUS#{tenantId}#{status}     GSI1SK: JOBPROFILE#{updatedAt}
 *   GSI2PK: JOBPROFILE_OWNER#{tenantId}#{ownerUserId} GSI2SK: JOBPROFILE#{id}
 * </pre>
 */
@Repository
public class DynamoJobProfileRepository extends DynamoRepository<JobProfileItem, JobProfile>
        implements JobProfileDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoJobProfileRepository(DynamoDbClient dynamoDbClient,
                                       DynamoDbEnhancedClient enhancedClient,
                                       String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, JobProfileItem.class);
    }

    @Override
    protected String entityType() {
        return "JOBPROFILE";
    }

    /**
     * toItem() generates a fresh id for a brand-new profile but only sets it on the item that
     * gets persisted, never back on the entity — the same defect class fixed on
     * DynamoRequisitionRepository (#142/#173/#175). Without this, POST /api/job-profiles would
     * return id: null even though the row was persisted correctly.
     */
    @Override
    protected JobProfile afterSave(JobProfileItem item, JobProfile entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }

    @Override
    public List<JobProfile> findAllByStatus(JobProfileStatus status) {
        String tenantId = currentTenantId();
        return queryGsiAll("GSI1", "JOBPROFILE_STATUS#" + tenantId + "#" + status.name()).stream()
                .sorted(Comparator.comparing(JobProfile::getUpdatedAt, Comparator.reverseOrder()))
                .collect(Collectors.toList());
    }

    @Override
    public List<JobProfile> findAllActive() {
        return findAllByStatus(JobProfileStatus.ACTIVE);
    }

    @Override
    public List<JobProfile> findByOwner(String ownerUserId) {
        String tenantId = currentTenantId();
        return queryGsiAll("GSI2", "JOBPROFILE_OWNER#" + tenantId + "#" + ownerUserId);
    }

    // ── Conversion: JobProfileItem <-> JobProfile ────────────────────────────

    @Override
    protected JobProfile toEntity(JobProfileItem item) {
        var entity = new JobProfile();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        entity.setTitle(item.getTitle());
        entity.setDepartment(item.getDepartment());
        entity.setJobGrade(item.getJobGrade());
        if (item.getCurrentVersionNumber() != null) {
            entity.setCurrentVersionNumber(Integer.valueOf(item.getCurrentVersionNumber()));
        }
        if (item.getStatus() != null) {
            entity.setStatus(JobProfileStatus.valueOf(item.getStatus()));
        }
        entity.setOwnerUserId(item.getOwnerUserId());
        entity.setCreatedBy(item.getCreatedBy());
        if (item.getCreatedAt() != null) {
            entity.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        if (item.getUpdatedAt() != null) {
            entity.setUpdatedAt(TimestampUtils.parseTimestamp(item.getUpdatedAt()));
        }
        return entity;
    }

    @Override
    protected JobProfileItem toItem(JobProfile entity) {
        var item = new JobProfileItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();

        item.setPk("TENANT#" + tenantId);
        item.setSk("JOBPROFILE#" + id);

        String statusStr = entity.getStatus() != null ? entity.getStatus().name() : JobProfileStatus.ACTIVE.name();
        String updatedAtStr = entity.getUpdatedAt() != null ? entity.getUpdatedAt().format(ISO_FMT) : "";
        item.setGsi1pk("JOBPROFILE_STATUS#" + tenantId + "#" + statusStr);
        item.setGsi1sk("JOBPROFILE#" + updatedAtStr);

        String ownerStr = entity.getOwnerUserId() != null ? entity.getOwnerUserId() : "UNKNOWN";
        item.setGsi2pk("JOBPROFILE_OWNER#" + tenantId + "#" + ownerStr);
        item.setGsi2sk("JOBPROFILE#" + id);

        item.setId(id);
        item.setTenantId(tenantId);
        item.setTitle(entity.getTitle());
        item.setDepartment(entity.getDepartment());
        item.setJobGrade(entity.getJobGrade());
        if (entity.getCurrentVersionNumber() != null) {
            item.setCurrentVersionNumber(entity.getCurrentVersionNumber().toString());
        }
        item.setStatus(statusStr);
        item.setOwnerUserId(entity.getOwnerUserId());
        item.setCreatedBy(entity.getCreatedBy());
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(entity.getCreatedAt().format(ISO_FMT));
        }
        if (entity.getUpdatedAt() != null) {
            item.setUpdatedAt(entity.getUpdatedAt().format(ISO_FMT));
        }

        return item;
    }
}
