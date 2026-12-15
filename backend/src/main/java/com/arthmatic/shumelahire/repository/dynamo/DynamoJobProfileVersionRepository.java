package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.JobProfileCompetencyRating;
import com.arthmatic.shumelahire.entity.JobProfileKpaEntry;
import com.arthmatic.shumelahire.entity.JobProfileRequirementRow;
import com.arthmatic.shumelahire.entity.JobProfileVersion;
import com.arthmatic.shumelahire.repository.JobProfileVersionDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.JobProfileVersionItem;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the JobProfileVersion entity — the append-only content history for a
 * JobProfile.
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     JOBPROFILEVERSION#{id}
 *   GSI1PK: JOBPROFILEVERSION_PROFILE#{tenantId}#{jobProfileId}  GSI1SK: JOBPROFILEVERSION#{versionNumber}
 * </pre>
 * Versions for one profile are fetched in full via GSI1 and sorted in memory on the real
 * {@code Integer versionNumber} field — the direct analog of
 * {@code DynamoEmployeeDocumentRepository.findLatestByEmployeeAndType}. No zero-padding: nothing
 * here relies on native numeric sort-key ordering.
 */
@Repository
public class DynamoJobProfileVersionRepository extends DynamoRepository<JobProfileVersionItem, JobProfileVersion>
        implements JobProfileVersionDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());

    public DynamoJobProfileVersionRepository(DynamoDbClient dynamoDbClient,
                                              DynamoDbEnhancedClient enhancedClient,
                                              String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, JobProfileVersionItem.class);
    }

    @Override
    protected String entityType() {
        return "JOBPROFILEVERSION";
    }

    /** Same recurring defect class fixed on DynamoRequisitionRepository/DynamoJobProfileRepository. */
    @Override
    protected JobProfileVersion afterSave(JobProfileVersionItem item, JobProfileVersion entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }

    @Override
    public List<JobProfileVersion> findVersionHistory(String jobProfileId) {
        String tenantId = currentTenantId();
        return sortedByVersionDesc(
                queryGsiAll("GSI1", "JOBPROFILEVERSION_PROFILE#" + tenantId + "#" + jobProfileId));
    }

    @Override
    public Optional<JobProfileVersion> findByJobProfileIdAndVersionNumber(String jobProfileId, Integer versionNumber) {
        return findVersionHistory(jobProfileId).stream()
                .filter(v -> versionNumber.equals(v.getVersionNumber()))
                .findFirst();
    }

    /**
     * Newest-version-first ordering, applied in memory on the real {@code Integer} field — the
     * direct analog of {@code DynamoEmployeeDocumentRepository.findLatestByEmployeeAndType}.
     * Static and package-private so it can be pinned without a live DynamoDB client, same as
     * {@code DynamoRequisitionRepository.sorted}.
     */
    static List<JobProfileVersion> sortedByVersionDesc(List<JobProfileVersion> versions) {
        return versions.stream()
                .sorted(Comparator.comparing(JobProfileVersion::getVersionNumber, Comparator.reverseOrder()))
                .collect(Collectors.toList());
    }

    // ── Conversion: JobProfileVersionItem <-> JobProfileVersion ──────────────

    @Override
    protected JobProfileVersion toEntity(JobProfileVersionItem item) {
        var entity = new JobProfileVersion();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        entity.setJobProfileId(item.getJobProfileId());
        if (item.getVersionNumber() != null) {
            entity.setVersionNumber(Integer.valueOf(item.getVersionNumber()));
        }
        entity.setTitle(item.getTitle());
        entity.setDepartment(item.getDepartment());
        entity.setDescription(item.getDescription());
        entity.setRequirements(item.getRequirements());
        entity.setResponsibilities(item.getResponsibilities());
        entity.setQualifications(item.getQualifications());
        entity.setReportingTo(item.getReportingTo());
        entity.setDivision(item.getDivision());
        if (item.getManagesOthers() != null) {
            entity.setManagesOthers(Boolean.valueOf(item.getManagesOthers()));
        }
        entity.setOccupationalLevel(item.getOccupationalLevel());
        entity.setJobFamily(item.getJobFamily());
        entity.setJobGrade(item.getJobGrade());
        entity.setLevelOfWork(item.getLevelOfWork());
        entity.setCriticalCoreScarceRole(item.getCriticalCoreScarceRole());
        entity.setJobAnalyst(item.getJobAnalyst());
        entity.setSubjectMatterExperts(item.getSubjectMatterExperts());
        entity.setAssessmentBatteryAndNorm(item.getAssessmentBatteryAndNorm());
        if (item.getKeyPerformanceAreasJson() != null) {
            try {
                entity.setKeyPerformanceAreas(MAPPER.readValue(
                        item.getKeyPerformanceAreasJson(), new TypeReference<List<JobProfileKpaEntry>>() {}));
            } catch (JsonProcessingException e) {
                entity.setKeyPerformanceAreas(Collections.emptyList());
            }
        }
        if (item.getBasicRequirementsJson() != null) {
            try {
                entity.setBasicRequirements(MAPPER.readValue(
                        item.getBasicRequirementsJson(), new TypeReference<List<JobProfileRequirementRow>>() {}));
            } catch (JsonProcessingException e) {
                entity.setBasicRequirements(Collections.emptyList());
            }
        }
        if (item.getUcfCompetencyProfileJson() != null) {
            try {
                entity.setUcfCompetencyProfile(MAPPER.readValue(
                        item.getUcfCompetencyProfileJson(), new TypeReference<List<JobProfileCompetencyRating>>() {}));
            } catch (JsonProcessingException e) {
                entity.setUcfCompetencyProfile(Collections.emptyList());
            }
        }
        entity.setChangedByUserId(item.getChangedByUserId());
        entity.setChangedByName(item.getChangedByName());
        entity.setChangeReason(item.getChangeReason());
        if (item.getCreatedAt() != null) {
            entity.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        return entity;
    }

    @Override
    protected JobProfileVersionItem toItem(JobProfileVersion entity) {
        var item = new JobProfileVersionItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();

        item.setPk("TENANT#" + tenantId);
        item.setSk("JOBPROFILEVERSION#" + id);

        item.setGsi1pk("JOBPROFILEVERSION_PROFILE#" + tenantId + "#" + entity.getJobProfileId());
        String versionStr = entity.getVersionNumber() != null ? entity.getVersionNumber().toString() : "0";
        item.setGsi1sk("JOBPROFILEVERSION#" + versionStr);

        item.setId(id);
        item.setTenantId(tenantId);
        item.setJobProfileId(entity.getJobProfileId());
        item.setVersionNumber(versionStr);
        item.setTitle(entity.getTitle());
        item.setDepartment(entity.getDepartment());
        item.setDescription(entity.getDescription());
        item.setRequirements(entity.getRequirements());
        item.setResponsibilities(entity.getResponsibilities());
        item.setQualifications(entity.getQualifications());
        item.setReportingTo(entity.getReportingTo());
        item.setDivision(entity.getDivision());
        if (entity.getManagesOthers() != null) {
            item.setManagesOthers(entity.getManagesOthers().toString());
        }
        item.setOccupationalLevel(entity.getOccupationalLevel());
        item.setJobFamily(entity.getJobFamily());
        item.setJobGrade(entity.getJobGrade());
        item.setLevelOfWork(entity.getLevelOfWork());
        item.setCriticalCoreScarceRole(entity.getCriticalCoreScarceRole());
        item.setJobAnalyst(entity.getJobAnalyst());
        item.setSubjectMatterExperts(entity.getSubjectMatterExperts());
        item.setAssessmentBatteryAndNorm(entity.getAssessmentBatteryAndNorm());
        if (entity.getKeyPerformanceAreas() != null) {
            try {
                item.setKeyPerformanceAreasJson(MAPPER.writeValueAsString(entity.getKeyPerformanceAreas()));
            } catch (JsonProcessingException e) {
                item.setKeyPerformanceAreasJson(null);
            }
        }
        if (entity.getBasicRequirements() != null) {
            try {
                item.setBasicRequirementsJson(MAPPER.writeValueAsString(entity.getBasicRequirements()));
            } catch (JsonProcessingException e) {
                item.setBasicRequirementsJson(null);
            }
        }
        if (entity.getUcfCompetencyProfile() != null) {
            try {
                item.setUcfCompetencyProfileJson(MAPPER.writeValueAsString(entity.getUcfCompetencyProfile()));
            } catch (JsonProcessingException e) {
                item.setUcfCompetencyProfileJson(null);
            }
        }
        item.setChangedByUserId(entity.getChangedByUserId());
        item.setChangedByName(entity.getChangedByName());
        item.setChangeReason(entity.getChangeReason());
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(entity.getCreatedAt().format(ISO_FMT));
        }

        return item;
    }
}
