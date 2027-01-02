package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.EmploymentType;
import com.arthmatic.shumelahire.entity.Requisition;
import com.arthmatic.shumelahire.entity.Requisition.RequisitionStatus;
import com.arthmatic.shumelahire.entity.RequisitionApproval;
import com.arthmatic.shumelahire.entity.RequisitionCompetency;
import com.arthmatic.shumelahire.entity.SignOffHistoryEntry;
import com.arthmatic.shumelahire.entity.SignOffStage;
import com.arthmatic.shumelahire.entity.SignOffStatus;
import com.arthmatic.shumelahire.repository.RequisitionDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.RequisitionItem;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the Requisition entity.
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     REQUISITION#{id}
 *   GSI1PK: REQ_STATUS#{tenantId}#{status}    GSI1SK: REQUISITION#{createdAt}
 *   GSI2PK: REQ_CREATOR#{tenantId}#{createdBy} GSI2SK: REQUISITION#{id}
 *   GSI6PK: REQ_DATE#{tenantId}               GSI6SK: REQUISITION#{createdAt}
 * </pre>
 */
@Repository
public class DynamoRequisitionRepository extends DynamoRepository<RequisitionItem, Requisition>
        implements RequisitionDataRepository {

    private static final Logger logger = LoggerFactory.getLogger(DynamoRequisitionRepository.class);

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private static final ObjectMapper MAPPER = new ObjectMapper()
            .registerModule(new JavaTimeModule());

    public DynamoRequisitionRepository(DynamoDbClient dynamoDbClient,
                                        DynamoDbEnhancedClient enhancedClient,
                                        String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, RequisitionItem.class);
    }

    @Override
    protected String entityType() {
        return "REQUISITION";
    }

    /**
     * toItem() generates a fresh id for a brand-new requisition but only sets it on the item
     * that gets persisted, never back on the entity — so POST /api/requisitions returned
     * id: null even though the item was persisted correctly under a real generated id. The
     * frontend then submits for approval against /api/requisitions/null/submit. Same root
     * cause as #142/#173/#175 (DynamoApplicationRepository / DynamoAgencyProfileRepository);
     * this is the same fix applied here.
     */
    @Override
    protected Requisition afterSave(RequisitionItem item, Requisition entity) {
        if (entity.getId() == null) {
            entity.setId(item.getId());
        }
        return entity;
    }

    // ── RequisitionDataRepository implementation ─────────────────────────────

    @Override
    public List<Requisition> findByStatusOrderByCreatedAtDesc(RequisitionStatus status) {
        return storedUnder(status).stream()
                .sorted(Comparator.comparing(Requisition::getCreatedAt, Comparator.reverseOrder()))
                .collect(Collectors.toList());
    }

    @Override
    public List<Requisition> findByCreatedBy(String createdBy) {
        String tenantId = currentTenantId();
        return queryGsiAll("GSI2", "REQ_CREATOR#" + tenantId + "#" + createdBy);
    }

    @Override
    public List<Requisition> findByHiringManagerId(String hiringManagerId) {
        return findAll().stream()
                .filter(r -> hiringManagerId.equals(r.getHiringManagerId()))
                .collect(Collectors.toList());
    }

    @Override
    public long countByStatus(RequisitionStatus status) {
        return storedUnder(status).size();
    }

    /**
     * Statuses written while an Executive also had to approve. HR approval is now final, so a
     * requisition stored under one of these is waiting on HR. Reading them that way needs no
     * migration: each is stored as PENDING_HR_APPROVAL, or its outcome, the next time it is saved.
     */
    private static final List<String> RETIRED_PENDING_STATUSES =
            List.of("PENDING_EXECUTIVE_APPROVAL", "PENDING_HR_AND_EXECUTIVE_APPROVAL");

    private List<Requisition> storedUnder(RequisitionStatus status) {
        String prefix = "REQ_STATUS#" + currentTenantId() + "#";
        List<Requisition> found = new java.util.ArrayList<>(queryGsiAll("GSI1", prefix + status.name()));
        if (status == RequisitionStatus.PENDING_HR_APPROVAL) {
            for (String retired : RETIRED_PENDING_STATUSES) {
                found.addAll(queryGsiAll("GSI1", prefix + retired));
            }
        }
        return found;
    }

    // ── Page-based queries (JPA compatibility) ───────────────────────────────

    @Override
    public Page<Requisition> findAll(Pageable pageable) {
        return page(findAll(), pageable);
    }

    @Override
    public Page<Requisition> findByStatus(RequisitionStatus status, Pageable pageable) {
        return page(findByStatusOrderByCreatedAtDesc(status), pageable);
    }

    /**
     * Sort, then slice.
     *
     * <p>These methods previously ignored {@code pageable.getSort()} outright — one returned
     * whatever order the scan produced and the other was hardcoded to createdAt descending — so the
     * {@code sort} parameter callers have always sent has never had any effect on this backend. A
     * queue ordered by longest wait needs {@code updatedAt} ascending, and that is not expressible
     * without honouring the sort.
     *
     * <p>Sorting before slicing is the point: sorting a page would only reorder the twenty rows
     * that already happened to be selected, which is the class of half-answer this work keeps
     * removing.
     */
    private Page<Requisition> page(List<Requisition> records, Pageable pageable) {
        List<Requisition> ordered = sorted(records, pageable.getSort());
        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), ordered.size());
        List<Requisition> pageContent = start < ordered.size() ? ordered.subList(start, end) : List.of();
        return new PageImpl<>(pageContent, pageable, ordered.size());
    }

    /**
     * Apply a Spring {@link Sort} to requisitions in memory.
     *
     * <p>Package-private and static so it can be tested directly: constructing the repository needs
     * a live DynamoDB client, and ordering rules are worth pinning without one.
     *
     * <p>Only the two timestamp properties are supported, because they are the only ones a queue
     * orders by and inventing more would imply capability that has not been tested. <b>An
     * unrecognised property is ignored rather than guessed at</b>, leaving the incoming order — a
     * silent mis-sort is harder to notice than an unchanged one.
     */
    static List<Requisition> sorted(List<Requisition> records, Sort sort) {
        if (sort == null || sort.isUnsorted()) {
            return records;
        }

        Comparator<Requisition> comparator = null;
        for (Sort.Order order : sort) {
            Comparator<Requisition> next = switch (order.getProperty()) {
                case "createdAt" -> Comparator.comparing(
                        Requisition::getCreatedAt, Comparator.nullsLast(Comparator.naturalOrder()));
                case "updatedAt" -> Comparator.comparing(
                        Requisition::getUpdatedAt, Comparator.nullsLast(Comparator.naturalOrder()));
                default -> null;
            };
            if (next == null) {
                logger.warn("Ignoring unsupported requisition sort property '{}'", order.getProperty());
                continue;
            }
            if (order.isDescending()) {
                // reversed() would move nulls to the front; keep records with no timestamp last
                // either way, since an unknown date should not lead a queue.
                next = next.reversed();
                next = Comparator.comparing(
                        (Requisition r) -> order.getProperty().equals("updatedAt")
                                ? r.getUpdatedAt() == null
                                : r.getCreatedAt() == null)
                        .thenComparing(next);
            }
            comparator = comparator == null ? next : comparator.thenComparing(next);
        }

        if (comparator == null) {
            return records;
        }
        return records.stream().sorted(comparator).collect(Collectors.toList());
    }

    // ── Conversion: RequisitionItem <-> Requisition ──────────────────────────

    @Override
    protected Requisition toEntity(RequisitionItem item) {
        var entity = new Requisition();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        entity.setJobTitle(item.getJobTitle());
        entity.setDepartment(item.getDepartment());
        entity.setLocation(item.getLocation());
        entity.setContractType(item.getContractType());
        if (item.getEmploymentType() != null) {
            entity.setEmploymentType(EmploymentType.valueOf(item.getEmploymentType()));
        }
        if (item.getSalaryMin() != null) {
            entity.setSalaryMin(new BigDecimal(item.getSalaryMin()));
        }
        if (item.getSalaryMax() != null) {
            entity.setSalaryMax(new BigDecimal(item.getSalaryMax()));
        }
        entity.setDescription(item.getDescription());
        entity.setJustification(item.getJustification());
        if (item.getStatus() != null) {
            entity.setStatus(RETIRED_PENDING_STATUSES.contains(item.getStatus())
                    ? RequisitionStatus.PENDING_HR_APPROVAL
                    : RequisitionStatus.valueOf(item.getStatus()));
        }
        if (item.getCreatedBy() != null) {
            entity.setCreatedBy(item.getCreatedBy());
        }
        entity.setHiringManagerId(item.getHiringManagerId());
        entity.setAssignedRecruiterIds(item.getAssignedRecruiterIds());
        entity.setTeamMemberIds(item.getTeamMemberIds());
        // Under a retired status this names the Executive it was forwarded to, who can no longer act.
        entity.setPendingApproverId(RETIRED_PENDING_STATUSES.contains(item.getStatus())
                ? null : item.getPendingApproverId());
        entity.setHrApproverId(item.getHrApproverId());
        entity.setExecutiveApproverId(item.getExecutiveApproverId());
        entity.setJobProfileDocumentKey(item.getJobProfileDocumentKey());
        entity.setJobProfileDocumentFilename(item.getJobProfileDocumentFilename());
        entity.setJobProfileId(item.getJobProfileId());
        if (item.getJobProfileVersionNumber() != null) {
            entity.setJobProfileVersionNumber(Integer.valueOf(item.getJobProfileVersionNumber()));
        }
        entity.setJobGrade(item.getJobGrade());
        entity.setOccupationalLevel(item.getOccupationalLevel());
        entity.setContractDuration(item.getContractDuration());
        entity.setRequiredCheckTypes(item.getRequiredCheckTypes());
        if (item.getEnforceCheckCompletion() != null) {
            entity.setEnforceCheckCompletion(Boolean.valueOf(item.getEnforceCheckCompletion()));
        }
        if (item.getParallelApproval() != null) {
            entity.setParallelApproval(Boolean.valueOf(item.getParallelApproval()));
        }
        // Unconditional, unlike the booleans above: the entity's own field default (45) must be
        // overridden to null for a record stored before this field existed, so it correctly
        // buckets as NO_KPI_APPLIED rather than silently inheriting a target it was never given.
        entity.setTimeToHireTargetWorkingDays(
                item.getTimeToHireTargetWorkingDays() != null
                        ? Integer.valueOf(item.getTimeToHireTargetWorkingDays())
                        : null);
        entity.setRequiredReferenceCheckCount(
                item.getRequiredReferenceCheckCount() != null
                        ? Integer.valueOf(item.getRequiredReferenceCheckCount())
                        : null);
        if (item.getEnforcePsychometricCompletion() != null) {
            entity.setEnforcePsychometricCompletion(Boolean.valueOf(item.getEnforcePsychometricCompletion()));
        }
        if (item.getEnforceDelinquentCheckCompletion() != null) {
            entity.setEnforceDelinquentCheckCompletion(Boolean.valueOf(item.getEnforceDelinquentCheckCompletion()));
        }
        if (item.getApprovedAt() != null) {
            entity.setApprovedAt(TimestampUtils.parseTimestamp(item.getApprovedAt()));
        }
        if (item.getFilledAt() != null) {
            entity.setFilledAt(TimestampUtils.parseTimestamp(item.getFilledAt()));
        }
        if (item.getKpiWarningIssuedAt() != null) {
            entity.setKpiWarningIssuedAt(TimestampUtils.parseTimestamp(item.getKpiWarningIssuedAt()));
        }
        entity.setPreferredApplicationId(item.getPreferredApplicationId());
        entity.setPreferredCandidateJustification(item.getPreferredCandidateJustification());
        entity.setPreferredCandidateMarkedBy(item.getPreferredCandidateMarkedBy());
        if (item.getPreferredCandidateMarkedAt() != null) {
            entity.setPreferredCandidateMarkedAt(TimestampUtils.parseTimestamp(item.getPreferredCandidateMarkedAt()));
        }
        if (item.getSignOffStatus() != null) {
            entity.setSignOffStatus(SignOffStatus.valueOf(item.getSignOffStatus()));
        }
        if (item.getSignOffStage() != null) {
            entity.setSignOffStage(SignOffStage.valueOf(item.getSignOffStage()));
        }
        if (item.getSignOffHistoryJson() != null) {
            try {
                entity.setSignOffHistory(MAPPER.readValue(item.getSignOffHistoryJson(),
                        new TypeReference<List<SignOffHistoryEntry>>() {}));
            } catch (JsonProcessingException e) {
                // A malformed history must not make the requisition unreadable.
                entity.setSignOffHistory(new java.util.ArrayList<>());
            }
        }
        if (item.getCreatedAt() != null) {
            entity.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        if (item.getApprovalHistoryJson() != null) {
            try {
                entity.setApprovalHistory(MAPPER.readValue(item.getApprovalHistoryJson(),
                        new TypeReference<List<RequisitionApproval>>() {}));
            } catch (JsonProcessingException e) {
                // A malformed history must not make the requisition unreadable.
                entity.setApprovalHistory(new java.util.ArrayList<>());
            }
        }
        if (item.getUpdatedAt() != null) {
            entity.setUpdatedAt(TimestampUtils.parseTimestamp(item.getUpdatedAt()));
        }
        if (item.getCompetenciesJson() != null) {
            try {
                entity.setCompetencies(MAPPER.readValue(item.getCompetenciesJson(),
                        new TypeReference<List<RequisitionCompetency>>() {}));
            } catch (JsonProcessingException e) {
                // A malformed list must not make the requisition unreadable.
                entity.setCompetencies(new java.util.ArrayList<>());
            }
        }
        return entity;
    }

    @Override
    protected RequisitionItem toItem(Requisition entity) {
        var item = new RequisitionItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();

        // Table keys
        item.setPk("TENANT#" + tenantId);
        item.setSk("REQUISITION#" + id);

        // GSI1: Status index, sorted by createdAt
        String statusStr = entity.getStatus() != null ? entity.getStatus().name() : "DRAFT";
        item.setGsi1pk("REQ_STATUS#" + tenantId + "#" + statusStr);
        String createdAtStr = entity.getCreatedAt() != null ? entity.getCreatedAt().format(ISO_FMT) : "";
        item.setGsi1sk("REQUISITION#" + createdAtStr);

        // GSI2: FK lookup — created by
        String createdByStr = entity.getCreatedBy() != null ? entity.getCreatedBy() : "UNKNOWN";
        item.setGsi2pk("REQ_CREATOR#" + tenantId + "#" + createdByStr);
        item.setGsi2sk("REQUISITION#" + id);

        // GSI6: Date range — creation date
        item.setGsi6pk("REQ_DATE#" + tenantId);
        item.setGsi6sk("REQUISITION#" + createdAtStr);

        // Entity fields
        item.setId(id);
        item.setTenantId(tenantId);
        item.setJobTitle(entity.getJobTitle());
        item.setDepartment(entity.getDepartment());
        item.setLocation(entity.getLocation());
        item.setContractType(entity.getContractType());
        if (entity.getEmploymentType() != null) {
            item.setEmploymentType(entity.getEmploymentType().name());
        }
        if (entity.getSalaryMin() != null) {
            item.setSalaryMin(entity.getSalaryMin().toPlainString());
        }
        if (entity.getSalaryMax() != null) {
            item.setSalaryMax(entity.getSalaryMax().toPlainString());
        }
        item.setDescription(entity.getDescription());
        item.setJustification(entity.getJustification());
        item.setStatus(statusStr);
        if (entity.getCreatedBy() != null) {
            item.setCreatedBy(entity.getCreatedBy());
        }
        item.setHiringManagerId(entity.getHiringManagerId());
        item.setAssignedRecruiterIds(entity.getAssignedRecruiterIds());
        item.setTeamMemberIds(entity.getTeamMemberIds());
        item.setPendingApproverId(entity.getPendingApproverId());
        item.setHrApproverId(entity.getHrApproverId());
        item.setExecutiveApproverId(entity.getExecutiveApproverId());
        item.setJobProfileDocumentKey(entity.getJobProfileDocumentKey());
        item.setJobProfileDocumentFilename(entity.getJobProfileDocumentFilename());
        item.setJobProfileId(entity.getJobProfileId());
        if (entity.getJobProfileVersionNumber() != null) {
            item.setJobProfileVersionNumber(entity.getJobProfileVersionNumber().toString());
        }
        item.setJobGrade(entity.getJobGrade());
        item.setOccupationalLevel(entity.getOccupationalLevel());
        item.setContractDuration(entity.getContractDuration());
        item.setRequiredCheckTypes(entity.getRequiredCheckTypes());
        item.setEnforceCheckCompletion(Boolean.toString(Boolean.TRUE.equals(entity.getEnforceCheckCompletion())));
        item.setParallelApproval(Boolean.toString(Boolean.TRUE.equals(entity.getParallelApproval())));
        item.setTimeToHireTargetWorkingDays(
                entity.getTimeToHireTargetWorkingDays() != null
                        ? entity.getTimeToHireTargetWorkingDays().toString()
                        : null);
        item.setRequiredReferenceCheckCount(
                entity.getRequiredReferenceCheckCount() != null
                        ? entity.getRequiredReferenceCheckCount().toString()
                        : null);
        item.setEnforcePsychometricCompletion(Boolean.toString(Boolean.TRUE.equals(entity.getEnforcePsychometricCompletion())));
        item.setEnforceDelinquentCheckCompletion(Boolean.toString(Boolean.TRUE.equals(entity.getEnforceDelinquentCheckCompletion())));
        if (entity.getApprovedAt() != null) {
            item.setApprovedAt(entity.getApprovedAt().format(ISO_FMT));
        }
        if (entity.getFilledAt() != null) {
            item.setFilledAt(entity.getFilledAt().format(ISO_FMT));
        }
        if (entity.getKpiWarningIssuedAt() != null) {
            item.setKpiWarningIssuedAt(entity.getKpiWarningIssuedAt().format(ISO_FMT));
        }
        item.setPreferredApplicationId(entity.getPreferredApplicationId());
        item.setPreferredCandidateJustification(entity.getPreferredCandidateJustification());
        item.setPreferredCandidateMarkedBy(entity.getPreferredCandidateMarkedBy());
        if (entity.getPreferredCandidateMarkedAt() != null) {
            item.setPreferredCandidateMarkedAt(entity.getPreferredCandidateMarkedAt().format(ISO_FMT));
        }
        item.setSignOffStatus(entity.getSignOffStatus() != null ? entity.getSignOffStatus().name() : null);
        item.setSignOffStage(entity.getSignOffStage() != null ? entity.getSignOffStage().name() : null);
        if (entity.getSignOffHistory() != null && !entity.getSignOffHistory().isEmpty()) {
            try {
                item.setSignOffHistoryJson(MAPPER.writeValueAsString(entity.getSignOffHistory()));
            } catch (JsonProcessingException e) {
                item.setSignOffHistoryJson(null);
            }
        }
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(entity.getCreatedAt().format(ISO_FMT));
        }
        if (entity.getApprovalHistory() != null && !entity.getApprovalHistory().isEmpty()) {
            try {
                item.setApprovalHistoryJson(MAPPER.writeValueAsString(entity.getApprovalHistory()));
            } catch (JsonProcessingException e) {
                item.setApprovalHistoryJson(null);
            }
        }
        if (entity.getCompetencies() != null && !entity.getCompetencies().isEmpty()) {
            try {
                item.setCompetenciesJson(MAPPER.writeValueAsString(entity.getCompetencies()));
            } catch (JsonProcessingException e) {
                item.setCompetenciesJson(null);
            }
        }
        if (entity.getUpdatedAt() != null) {
            item.setUpdatedAt(entity.getUpdatedAt().format(ISO_FMT));
        }

        return item;
    }
}
