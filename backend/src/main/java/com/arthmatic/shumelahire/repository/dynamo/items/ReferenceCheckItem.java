package com.arthmatic.shumelahire.repository.dynamo.items;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.*;

/**
 * DynamoDB item for the ReferenceCheck entity.
 *
 * Table keys:
 *   PK:  TENANT#{tenantId}
 *   SK:  REFCHECK#{id}
 *
 * GSI2 (FK lookup — reference checks by application), reusing the same physical GSI2 index every
 * other entity's application-lookup uses in this single-table design:
 *   GSI2PK: REFCHECK_APP#{applicationId}   GSI2SK: REFCHECK#{createdAt}
 *
 * GSI3 (unique lookup — the public self-service endpoint resolves a request by token alone, no
 * tenant/application context available at that point in the request):
 *   GSI3PK: REFCHECK_TOKEN#{accessToken}   GSI3SK: REFCHECK#{id}
 */
@DynamoDbBean
public class ReferenceCheckItem {

    private String pk;
    private String sk;
    private String gsi2pk;
    private String gsi2sk;
    private String gsi3pk;
    private String gsi3sk;

    private String id;
    private String tenantId;
    private String applicationId;
    private String refereeName;
    private String refereeEmail;
    private String refereePhone;
    private String relationshipToApplicant;
    private String status;
    private String completionMethod;
    private String completedByUserId;
    private String accessToken;
    private String tokenExpiresAt;
    private String requestedBy;
    private String requestedAt;
    private String sentAt;
    private String completedAt;
    private String lastReminderSentAt;
    private String responsesJson;

    private String createdAt;
    private String updatedAt;

    @DynamoDbPartitionKey
    @DynamoDbAttribute("PK")
    public String getPk() { return pk; }
    public void setPk(String pk) { this.pk = pk; }

    @DynamoDbSortKey
    @DynamoDbAttribute("SK")
    public String getSk() { return sk; }
    public void setSk(String sk) { this.sk = sk; }

    @DynamoDbSecondaryPartitionKey(indexNames = "GSI2")
    @DynamoDbAttribute("GSI2PK")
    public String getGsi2pk() { return gsi2pk; }
    public void setGsi2pk(String gsi2pk) { this.gsi2pk = gsi2pk; }

    @DynamoDbSecondarySortKey(indexNames = "GSI2")
    @DynamoDbAttribute("GSI2SK")
    public String getGsi2sk() { return gsi2sk; }
    public void setGsi2sk(String gsi2sk) { this.gsi2sk = gsi2sk; }

    @DynamoDbSecondaryPartitionKey(indexNames = "GSI3")
    @DynamoDbAttribute("GSI3PK")
    public String getGsi3pk() { return gsi3pk; }
    public void setGsi3pk(String gsi3pk) { this.gsi3pk = gsi3pk; }

    @DynamoDbSecondarySortKey(indexNames = "GSI3")
    @DynamoDbAttribute("GSI3SK")
    public String getGsi3sk() { return gsi3sk; }
    public void setGsi3sk(String gsi3sk) { this.gsi3sk = gsi3sk; }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }

    public String getApplicationId() { return applicationId; }
    public void setApplicationId(String applicationId) { this.applicationId = applicationId; }

    public String getRefereeName() { return refereeName; }
    public void setRefereeName(String refereeName) { this.refereeName = refereeName; }

    public String getRefereeEmail() { return refereeEmail; }
    public void setRefereeEmail(String refereeEmail) { this.refereeEmail = refereeEmail; }

    public String getRefereePhone() { return refereePhone; }
    public void setRefereePhone(String refereePhone) { this.refereePhone = refereePhone; }

    public String getRelationshipToApplicant() { return relationshipToApplicant; }
    public void setRelationshipToApplicant(String relationshipToApplicant) { this.relationshipToApplicant = relationshipToApplicant; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getCompletionMethod() { return completionMethod; }
    public void setCompletionMethod(String completionMethod) { this.completionMethod = completionMethod; }

    public String getCompletedByUserId() { return completedByUserId; }
    public void setCompletedByUserId(String completedByUserId) { this.completedByUserId = completedByUserId; }

    public String getAccessToken() { return accessToken; }
    public void setAccessToken(String accessToken) { this.accessToken = accessToken; }

    public String getTokenExpiresAt() { return tokenExpiresAt; }
    public void setTokenExpiresAt(String tokenExpiresAt) { this.tokenExpiresAt = tokenExpiresAt; }

    public String getRequestedBy() { return requestedBy; }
    public void setRequestedBy(String requestedBy) { this.requestedBy = requestedBy; }

    public String getRequestedAt() { return requestedAt; }
    public void setRequestedAt(String requestedAt) { this.requestedAt = requestedAt; }

    public String getSentAt() { return sentAt; }
    public void setSentAt(String sentAt) { this.sentAt = sentAt; }

    public String getCompletedAt() { return completedAt; }
    public void setCompletedAt(String completedAt) { this.completedAt = completedAt; }

    public String getLastReminderSentAt() { return lastReminderSentAt; }
    public void setLastReminderSentAt(String lastReminderSentAt) { this.lastReminderSentAt = lastReminderSentAt; }

    public String getResponsesJson() { return responsesJson; }
    public void setResponsesJson(String responsesJson) { this.responsesJson = responsesJson; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }
}
