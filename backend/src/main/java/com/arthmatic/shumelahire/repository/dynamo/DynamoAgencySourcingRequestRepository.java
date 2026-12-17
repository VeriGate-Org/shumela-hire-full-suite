package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.AgencyProfile;
import com.arthmatic.shumelahire.entity.AgencySourcingRequest;
import com.arthmatic.shumelahire.entity.AgencySourcingRequestStatus;
import com.arthmatic.shumelahire.entity.JobPosting;
import com.arthmatic.shumelahire.repository.AgencySourcingRequestDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.AgencySourcingRequestItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.UUID;

/**
 * DynamoDB repository for the AgencySourcingRequest entity (register #43).
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     AGENCY_SOURCING_REQUEST#{id}
 *   GSI1PK: AGSRCREQ_JOB#{tenantId}#{jobPostingId}   GSI1SK: AGENCY_SOURCING_REQUEST#{requestedAt}
 * </pre>
 */
@Repository
public class DynamoAgencySourcingRequestRepository
        extends DynamoRepository<AgencySourcingRequestItem, AgencySourcingRequest>
        implements AgencySourcingRequestDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoAgencySourcingRequestRepository(DynamoDbClient dynamoDbClient,
                                                  DynamoDbEnhancedClient enhancedClient,
                                                  String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, AgencySourcingRequestItem.class);
    }

    @Override
    protected String entityType() {
        return "AGENCY_SOURCING_REQUEST";
    }

    @Override
    public List<AgencySourcingRequest> findByJobPostingId(String jobPostingId) {
        String tenantId = currentTenantId();
        return queryGsiAll("GSI1", "AGSRCREQ_JOB#" + tenantId + "#" + jobPostingId);
    }

    @Override
    protected AgencySourcingRequest toEntity(AgencySourcingRequestItem item) {
        var entity = new AgencySourcingRequest();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());

        if (item.getAgencyId() != null) {
            var agency = new AgencyProfile();
            agency.setId(item.getAgencyId());
            entity.setAgency(agency);
        }

        if (item.getJobPostingId() != null) {
            var jobPosting = new JobPosting();
            jobPosting.setId(item.getJobPostingId());
            entity.setJobPosting(jobPosting);
        }

        entity.setRequestedBy(item.getRequestedBy());
        entity.setMessage(item.getMessage());
        if (item.getStatus() != null) {
            entity.setStatus(AgencySourcingRequestStatus.valueOf(item.getStatus()));
        }
        if (item.getRequestedAt() != null) {
            entity.setRequestedAt(TimestampUtils.parseTimestamp(item.getRequestedAt()));
        }
        return entity;
    }

    @Override
    protected AgencySourcingRequest afterSave(AgencySourcingRequestItem item, AgencySourcingRequest entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }

    @Override
    protected AgencySourcingRequestItem toItem(AgencySourcingRequest entity) {
        var item = new AgencySourcingRequestItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();

        String agencyId = entity.getAgency() != null && entity.getAgency().getId() != null
                ? entity.getAgency().getId() : "UNKNOWN";
        String jobPostingId = entity.getJobPosting() != null && entity.getJobPosting().getId() != null
                ? entity.getJobPosting().getId() : "UNKNOWN";
        String requestedAtStr = entity.getRequestedAt() != null ? entity.getRequestedAt().format(ISO_FMT) : "";
        String statusStr = entity.getStatus() != null ? entity.getStatus().name() : "SENT";

        item.setPk("TENANT#" + tenantId);
        item.setSk("AGENCY_SOURCING_REQUEST#" + id);

        item.setGsi1pk("AGSRCREQ_JOB#" + tenantId + "#" + jobPostingId);
        item.setGsi1sk("AGENCY_SOURCING_REQUEST#" + requestedAtStr);

        item.setId(id);
        item.setTenantId(tenantId);
        item.setAgencyId(agencyId);
        item.setJobPostingId(jobPostingId);
        item.setRequestedBy(entity.getRequestedBy());
        item.setRequestedAt(requestedAtStr);
        item.setMessage(entity.getMessage());
        item.setStatus(statusStr);

        return item;
    }
}
