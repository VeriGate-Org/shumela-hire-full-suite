package com.arthmatic.shumelahire.repository.dynamo.items;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.*;

/**
 * DynamoDB item for the InterviewQuestionSet entity.
 *
 * Table keys:
 *   PK:  TENANT#{tenantId}
 *   SK:  INTERVIEW_QUESTION_SET#{id}
 *
 * GSI2 (FK lookup — sets by requisition, only populated when requisitionId is set):
 *   GSI2PK: IQUESTIONSET_REQUISITION#{requisitionId}
 *   GSI2SK: INTERVIEW_QUESTION_SET#{createdAt}
 *
 * {@code questions} is stored as {@code questionsJson} — a JSON-serialized list, same convention
 * {@code Requisition.competenciesJson} already uses for {@code RequisitionCompetency}: no separate
 * table for a value object never queried independently of its parent.
 */
@DynamoDbBean
public class InterviewQuestionSetItem {

    private String pk;
    private String sk;
    private String gsi2pk;
    private String gsi2sk;

    // Entity fields
    private String id;
    private String tenantId;
    private String title;
    private String requisitionId;
    private String questionsJson;
    private Boolean isActive;
    private String createdBy;
    private String createdAt;
    private String updatedAt;

    // ── Table keys ───────────────────────────────────────────────────────────

    @DynamoDbPartitionKey
    @DynamoDbAttribute("PK")
    public String getPk() { return pk; }
    public void setPk(String pk) { this.pk = pk; }

    @DynamoDbSortKey
    @DynamoDbAttribute("SK")
    public String getSk() { return sk; }
    public void setSk(String sk) { this.sk = sk; }

    // ── GSI2: FK lookup — sets by requisition ────────────────────────────────

    @DynamoDbSecondaryPartitionKey(indexNames = "GSI2")
    @DynamoDbAttribute("GSI2PK")
    public String getGsi2pk() { return gsi2pk; }
    public void setGsi2pk(String gsi2pk) { this.gsi2pk = gsi2pk; }

    @DynamoDbSecondarySortKey(indexNames = "GSI2")
    @DynamoDbAttribute("GSI2SK")
    public String getGsi2sk() { return gsi2sk; }
    public void setGsi2sk(String gsi2sk) { this.gsi2sk = gsi2sk; }

    // ── Entity fields ────────────────────────────────────────────────────────

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }

    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }

    public String getRequisitionId() { return requisitionId; }
    public void setRequisitionId(String requisitionId) { this.requisitionId = requisitionId; }

    @DynamoDbAttribute("questionsJson")
    public String getQuestionsJson() { return questionsJson; }
    public void setQuestionsJson(String questionsJson) { this.questionsJson = questionsJson; }

    public Boolean getIsActive() { return isActive; }
    public void setIsActive(Boolean isActive) { this.isActive = isActive; }

    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }
}
