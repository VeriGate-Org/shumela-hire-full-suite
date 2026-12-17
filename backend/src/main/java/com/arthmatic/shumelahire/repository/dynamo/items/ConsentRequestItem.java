package com.arthmatic.shumelahire.repository.dynamo.items;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.*;

/**
 * DynamoDB item for the ConsentRequest entity.
 *
 * Table keys:
 *   PK:  TENANT#{tenantId}
 *   SK:  CONSENTREQ#{id}
 *
 * GSI2 (FK lookup — consent requests by application), reusing the same physical GSI2 index
 * every other entity's application-lookup uses in this single-table design:
 *   GSI2PK: CONSENTREQ_APP#{applicationId}
 *   GSI2SK: CONSENTREQ#{createdAt}
 */
@DynamoDbBean
public class ConsentRequestItem {

    private String pk;
    private String sk;
    private String gsi2pk;
    private String gsi2sk;

    private String id;
    private String tenantId;
    private String applicationId;
    private String consentType;
    private String candidateName;
    private String candidateEmail;
    private String assessmentType;
    private String status;
    private String requestedBy;
    private String requestedAt;

    private String eSignatureEnvelopeId;
    private String eSignatureProvider;
    private String eSignatureStatus;
    private String eSignatureSentAt;
    private String eSignatureCompletedAt;
    private String eSignatureSignerEmail;

    private Boolean handledManually;
    private String manualHandlingReason;
    private String manuallyCompletedBy;
    private String manuallyCompletedAt;
    private String manualCompletionNote;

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

    public String getConsentType() { return consentType; }
    public void setConsentType(String consentType) { this.consentType = consentType; }

    public String getCandidateName() { return candidateName; }
    public void setCandidateName(String candidateName) { this.candidateName = candidateName; }

    public String getCandidateEmail() { return candidateEmail; }
    public void setCandidateEmail(String candidateEmail) { this.candidateEmail = candidateEmail; }

    public String getAssessmentType() { return assessmentType; }
    public void setAssessmentType(String assessmentType) { this.assessmentType = assessmentType; }

    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }

    public String getRequestedBy() { return requestedBy; }
    public void setRequestedBy(String requestedBy) { this.requestedBy = requestedBy; }

    public String getRequestedAt() { return requestedAt; }
    public void setRequestedAt(String requestedAt) { this.requestedAt = requestedAt; }

    public String getESignatureEnvelopeId() { return eSignatureEnvelopeId; }
    public void setESignatureEnvelopeId(String eSignatureEnvelopeId) { this.eSignatureEnvelopeId = eSignatureEnvelopeId; }

    public String getESignatureProvider() { return eSignatureProvider; }
    public void setESignatureProvider(String eSignatureProvider) { this.eSignatureProvider = eSignatureProvider; }

    public String getESignatureStatus() { return eSignatureStatus; }
    public void setESignatureStatus(String eSignatureStatus) { this.eSignatureStatus = eSignatureStatus; }

    public String getESignatureSentAt() { return eSignatureSentAt; }
    public void setESignatureSentAt(String eSignatureSentAt) { this.eSignatureSentAt = eSignatureSentAt; }

    public String getESignatureCompletedAt() { return eSignatureCompletedAt; }
    public void setESignatureCompletedAt(String eSignatureCompletedAt) { this.eSignatureCompletedAt = eSignatureCompletedAt; }

    public String getESignatureSignerEmail() { return eSignatureSignerEmail; }
    public void setESignatureSignerEmail(String eSignatureSignerEmail) { this.eSignatureSignerEmail = eSignatureSignerEmail; }

    public Boolean getHandledManually() { return handledManually; }
    public void setHandledManually(Boolean handledManually) { this.handledManually = handledManually; }

    public String getManualHandlingReason() { return manualHandlingReason; }
    public void setManualHandlingReason(String manualHandlingReason) { this.manualHandlingReason = manualHandlingReason; }

    public String getManuallyCompletedBy() { return manuallyCompletedBy; }
    public void setManuallyCompletedBy(String manuallyCompletedBy) { this.manuallyCompletedBy = manuallyCompletedBy; }

    public String getManuallyCompletedAt() { return manuallyCompletedAt; }
    public void setManuallyCompletedAt(String manuallyCompletedAt) { this.manuallyCompletedAt = manuallyCompletedAt; }

    public String getManualCompletionNote() { return manualCompletionNote; }
    public void setManualCompletionNote(String manualCompletionNote) { this.manualCompletionNote = manualCompletionNote; }

    public String getCreatedAt() { return createdAt; }
    public void setCreatedAt(String createdAt) { this.createdAt = createdAt; }

    public String getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(String updatedAt) { this.updatedAt = updatedAt; }
}
