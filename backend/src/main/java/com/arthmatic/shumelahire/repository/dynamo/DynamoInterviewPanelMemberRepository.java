package com.arthmatic.shumelahire.repository.dynamo;

import com.arthmatic.shumelahire.entity.InterviewPanelMember;
import com.arthmatic.shumelahire.entity.InterviewPanelRole;
import com.arthmatic.shumelahire.repository.InterviewPanelMemberDataRepository;
import com.arthmatic.shumelahire.repository.dynamo.items.InterviewPanelMemberItem;

import org.springframework.stereotype.Repository;

import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * DynamoDB repository for the InterviewPanelMember entity.
 * <p>
 * Key schema:
 * <pre>
 *   PK:     TENANT#{tenantId}
 *   SK:     INTERVIEW_PANEL_MEMBER#{id}
 *   GSI2PK: PANELMEMBER_INTERVIEW#{interviewId}    GSI2SK: INTERVIEW_PANEL_MEMBER#{createdAt}
 * </pre>
 */
@Repository
public class DynamoInterviewPanelMemberRepository
        extends DynamoRepository<InterviewPanelMemberItem, InterviewPanelMember>
        implements InterviewPanelMemberDataRepository {

    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    public DynamoInterviewPanelMemberRepository(DynamoDbClient dynamoDbClient,
                                                DynamoDbEnhancedClient enhancedClient,
                                                String dynamoDbTableName) {
        super(dynamoDbClient, enhancedClient, dynamoDbTableName, InterviewPanelMemberItem.class);
    }

    @Override
    protected String entityType() {
        return "INTERVIEW_PANEL_MEMBER";
    }

    // ── InterviewPanelMemberDataRepository implementation ────────────────────

    @Override
    public List<InterviewPanelMember> findByInterviewId(String interviewId) {
        return queryGsiAll("GSI2", "PANELMEMBER_INTERVIEW#" + interviewId);
    }

    @Override
    public List<InterviewPanelMember> findByUserId(String userId) {
        // Filtered in memory over the whole table rather than behind a by-user GSI, matching
        // findByInterviewIdAndUserId below: a panel is a handful of rows per interview, and a
        // second index for one caller is not worth the write cost on every seat assigned.
        return findAll().stream()
                .filter(member -> userId.equals(member.getUserId()))
                .toList();
    }

    @Override
    public Optional<InterviewPanelMember> findByInterviewIdAndUserId(String interviewId, String userId) {
        // Roster sizes per interview are small; filtering the FK-lookup result in memory avoids a
        // dedicated unique-constraint GSI for what is at most a handful of rows per interview.
        return findByInterviewId(interviewId).stream()
                .filter(m -> userId.equals(m.getUserId()))
                .findFirst();
    }

    // ── Conversion: InterviewPanelMemberItem <-> InterviewPanelMember ────────

    @Override
    protected InterviewPanelMember toEntity(InterviewPanelMemberItem item) {
        var entity = new InterviewPanelMember();
        if (item.getId() != null) {
            entity.setId(item.getId());
        }
        entity.setTenantId(item.getTenantId());
        entity.setInterviewId(item.getInterviewId());
        entity.setUserId(item.getUserId());
        if (item.getRole() != null) {
            try {
                entity.setRole(InterviewPanelRole.valueOf(item.getRole()));
            } catch (IllegalArgumentException ignored) {
                // Stale/unrecognised value on an older record; keep the entity default.
            }
        }
        if (item.getInvitedAt() != null) {
            entity.setInvitedAt(TimestampUtils.parseTimestamp(item.getInvitedAt()));
        }
        if (item.getConfirmedAt() != null) {
            entity.setConfirmedAt(TimestampUtils.parseTimestamp(item.getConfirmedAt()));
        }
        if (item.getCreatedAt() != null) {
            entity.setCreatedAt(TimestampUtils.parseTimestamp(item.getCreatedAt()));
        }
        return entity;
    }

    @Override
    protected InterviewPanelMemberItem toItem(InterviewPanelMember entity) {
        var item = new InterviewPanelMemberItem();
        String tenantId = entity.getTenantId() != null ? entity.getTenantId() : currentTenantId();
        String id = entity.getId() != null ? entity.getId() : UUID.randomUUID().toString();
        String createdAtStr = entity.getCreatedAt() != null ? entity.getCreatedAt().format(ISO_FMT) : "";

        item.setPk("TENANT#" + tenantId);
        item.setSk("INTERVIEW_PANEL_MEMBER#" + id);

        item.setGsi2pk("PANELMEMBER_INTERVIEW#" + entity.getInterviewId());
        item.setGsi2sk("INTERVIEW_PANEL_MEMBER#" + createdAtStr);

        item.setId(id);
        item.setTenantId(tenantId);
        item.setInterviewId(entity.getInterviewId());
        item.setUserId(entity.getUserId());
        if (entity.getRole() != null) {
            item.setRole(entity.getRole().name());
        }
        if (entity.getInvitedAt() != null) {
            item.setInvitedAt(entity.getInvitedAt().format(ISO_FMT));
        }
        if (entity.getConfirmedAt() != null) {
            item.setConfirmedAt(entity.getConfirmedAt().format(ISO_FMT));
        }
        if (entity.getCreatedAt() != null) {
            item.setCreatedAt(createdAtStr);
        }
        return item;
    }
}
