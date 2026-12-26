package com.arthmatic.shumelahire.repository.dynamo.items;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.*;

/**
 * DynamoDB item for the PsychometricAssessment entity (register #57 follow-up).
 *
 * Table keys:
 *   PK:  TENANT#{tenantId}
 *   SK:  PSYCHASSESS#{id}
 *
 * GSI2 (FK lookup — application):
 *   GSI2PK: PSYCHASSESS_APP#{applicationId}
 *   GSI2SK: PSYCHASSESS#{createdAt}
 */
@DynamoDbBean
public class PsychometricAssessmentItem {

    private String pk;
    private String sk;
    private String gsi2pk;
    private String gsi2sk;

    private String id;
    private String tenantId;
    private String applicationId;
    private String consentRequestId;
    private String status;
    private String scheduledAt;
    private String completedAt;
    private String reportDocumentKey;
    private String reportDocumentFilename;
    private String recommendation;
    private Integer score;
    private String requestedBy;
    private String completedBy;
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

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }

    public String getApplicationId() { return applicationId; }
    public void setApplicationId(String applicationId) { this.applicationId = applicationId; }

    public String getConsentRequestId() { return consentRequestId; }
    public void setConsentRequestId(String consentRequestId) { this.consentRequestId = consentRequestId; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getScheduledAt() { return scheduledAt; }
    public void setScheduledAt(String scheduledAt) { this.scheduledAt = scheduledAt; }

    public String getCompletedAt() { return completedAt; }
    public void setCompletedAt(String completedAt) { this.completedAt = completedAt; }

    public String getReportDocumentKey() { return reportDocumentKey; }
    public void setReportDocumentKey(String reportDocumentKey) { this.reportDocumentKey = reportDocumentKey; }

    public String getReportDocumentFilename() { return reportDocumentFilename; }
    public void setReportDocumentFilename(String reportDocumentFilename) { this.reportDocumentFilename = reportDocumentFilename; }

    public String getRecommendation() { return recommendation; }
    public void setRecommendation(String recommendation) { this.recommendation = recommendation; }

    public Integer getScore() { return score; }
    public void setScore(Integer score) { this.score = score; }

    public String getRequestedBy() { return requestedBy; }
    public void setRequestedBy(String requestedBy) { this.requestedBy = requestedBy; }

    public String getCompletedBy() { return completedBy; }
    public void setCompletedBy(String completedBy) { this.completedBy = completedBy; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }
}
