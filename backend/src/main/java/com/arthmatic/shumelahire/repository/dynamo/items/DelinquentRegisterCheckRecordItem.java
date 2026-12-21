package com.arthmatic.shumelahire.repository.dynamo.items;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.*;

/**
 * DynamoDB item for the DelinquentRegisterCheckRecord entity — register #84.
 *
 * Table keys:
 *   PK:  TENANT#{tenantId}
 *   SK:  DELINQUENTCHECK#{id}
 *   GSI2PK: DELINQUENTCHECK_APP#{applicationId}   GSI2SK: DELINQUENTCHECK#{checkedAt}
 */
@DynamoDbBean
public class DelinquentRegisterCheckRecordItem {

    private String pk;
    private String sk;
    private String gsi2pk;
    private String gsi2sk;

    private String id;
    private String tenantId;
    private String applicationId;
    private String matched;
    private String matchedName;
    private String matchedCategory;
    private String matchedReason;
    private String checkedByUserId;
    private String checkedAt;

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

    public String getMatched() { return matched; }
    public void setMatched(String matched) { this.matched = matched; }

    public String getMatchedName() { return matchedName; }
    public void setMatchedName(String matchedName) { this.matchedName = matchedName; }

    public String getMatchedCategory() { return matchedCategory; }
    public void setMatchedCategory(String matchedCategory) { this.matchedCategory = matchedCategory; }

    public String getMatchedReason() { return matchedReason; }
    public void setMatchedReason(String matchedReason) { this.matchedReason = matchedReason; }

    public String getCheckedByUserId() { return checkedByUserId; }
    public void setCheckedByUserId(String checkedByUserId) { this.checkedByUserId = checkedByUserId; }

    public String getCheckedAt() { return checkedAt; }
    public void setCheckedAt(String checkedAt) { this.checkedAt = checkedAt; }
}
