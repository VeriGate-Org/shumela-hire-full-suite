package com.arthmatic.shumelahire.repository.dynamo.items;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.*;

/**
 * DynamoDB item for the RescheduleRequest entity — register #118.
 *
 * Table keys:
 *   PK:  TENANT#{tenantId}
 *   SK:  RESCHEDULE_REQUEST#{id}
 *
 * GSI1 (the coordinator queue — open requests, oldest first):
 *   GSI1PK: RESCHEDULEREQ_STATUS#{tenantId}#{status}
 *   GSI1SK: RESCHEDULE_REQUEST#{createdAt}
 *
 * GSI2 (FK lookup — requests against one interview):
 *   GSI2PK: RESCHEDULEREQ_INTERVIEW#{interviewId}
 *   GSI2SK: RESCHEDULE_REQUEST#{createdAt}
 *
 * The status index exists because the queue is read on every coordinator's Interviews screen.
 * InterviewQuestionSet skipped its equivalent and pays for it with findAll() filters; a worklist
 * read that often earns the index.
 */
@DynamoDbBean
public class RescheduleRequestItem {

    private String pk;
    private String sk;
    private String gsi1pk;
    private String gsi1sk;
    private String gsi2pk;
    private String gsi2sk;

    private String id;
    private String tenantId;
    private String interviewId;
    private String requestedBy;
    private String reason;
    private String proposedAt;
    private String status;
    private String decisionNote;
    private String actionedBy;
    private String actionedAt;
    private String createdAt;

    @DynamoDbPartitionKey
    @DynamoDbAttribute("PK")
    public String getPk() { return pk; }
    public void setPk(String pk) { this.pk = pk; }

    @DynamoDbSortKey
    @DynamoDbAttribute("SK")
    public String getSk() { return sk; }
    public void setSk(String sk) { this.sk = sk; }

    @DynamoDbSecondaryPartitionKey(indexNames = "GSI1")
    @DynamoDbAttribute("GSI1PK")
    public String getGsi1pk() { return gsi1pk; }
    public void setGsi1pk(String gsi1pk) { this.gsi1pk = gsi1pk; }

    @DynamoDbSecondarySortKey(indexNames = "GSI1")
    @DynamoDbAttribute("GSI1SK")
    public String getGsi1sk() { return gsi1sk; }
    public void setGsi1sk(String gsi1sk) { this.gsi1sk = gsi1sk; }

    @DynamoDbSecondaryPartitionKey(indexNames = "GSI2")
    @DynamoDbAttribute("GSI2PK")
    public String getGsi2pk() { return gsi2pk; }
    public void setGsi2pk(String gsi2pk) { this.gsi2pk = gsi2pk; }

    @DynamoDbSecondarySortKey(indexNames = "GSI2")
    @DynamoDbAttribute("GSI2SK")
    public String getGsi2sk() { return gsi2sk; }
    public void setGsi2sk(String gsi2sk) { this.gsi2sk = gsi2sk; }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }

    public String getInterviewId() { return interviewId; }
    public void setInterviewId(String interviewId) { this.interviewId = interviewId; }

    public String getRequestedBy() { return requestedBy; }
    public void setRequestedBy(String requestedBy) { this.requestedBy = requestedBy; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public String getProposedAt() { return proposedAt; }
    public void setProposedAt(String proposedAt) { this.proposedAt = proposedAt; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getDecisionNote() { return decisionNote; }
    public void setDecisionNote(String decisionNote) { this.decisionNote = decisionNote; }

    public String getActionedBy() { return actionedBy; }
    public void setActionedBy(String actionedBy) { this.actionedBy = actionedBy; }

    public String getActionedAt() { return actionedAt; }
    public void setActionedAt(String actionedAt) { this.actionedAt = actionedAt; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }
}
