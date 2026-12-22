package com.arthmatic.shumelahire.repository.dynamo.items;

import software.amazon.awssdk.enhanced.dynamodb.mapper.annotations.*;

/**
 * DynamoDB item for the InterviewQuestionScore entity.
 *
 * Table keys:
 *   PK:  TENANT#{tenantId}
 *   SK:  INTERVIEW_QUESTION_SCORE#{id}
 *
 * GSI2 (FK lookup — scores by interview):
 *   GSI2PK: IQSCORE_INTERVIEW#{interviewId}
 *   GSI2SK: INTERVIEW_QUESTION_SCORE#{submittedAt}
 *
 * GSI4 (unique constraint — one score per panelist per question per interview):
 *   GSI4PK: IQSCORE_UNIQUE#{interviewId}#{questionId}#{panelistUserId}
 *   GSI4SK: INTERVIEW_QUESTION_SCORE#{id}
 */
@DynamoDbBean
public class InterviewQuestionScoreItem {

    private String pk;
    private String sk;
    private String gsi2pk;
    private String gsi2sk;
    private String gsi4pk;
    private String gsi4sk;

    // Entity fields
    private String id;
    private String tenantId;
    private String interviewId;
    private String questionId;
    private String questionTextSnapshot;
    private String category;
    private String panelistUserId;
    private Integer score;
    private String note;
    private String submittedAt;

    // ── Table keys ───────────────────────────────────────────────────────────

    @DynamoDbPartitionKey
    @DynamoDbAttribute("PK")
    public String getPk() { return pk; }
    public void setPk(String pk) { this.pk = pk; }

    @DynamoDbSortKey
    @DynamoDbAttribute("SK")
    public String getSk() { return sk; }
    public void setSk(String sk) { this.sk = sk; }

    // ── GSI2: FK lookup — scores by interview ────────────────────────────────

    @DynamoDbSecondaryPartitionKey(indexNames = "GSI2")
    @DynamoDbAttribute("GSI2PK")
    public String getGsi2pk() { return gsi2pk; }
    public void setGsi2pk(String gsi2pk) { this.gsi2pk = gsi2pk; }

    @DynamoDbSecondarySortKey(indexNames = "GSI2")
    @DynamoDbAttribute("GSI2SK")
    public String getGsi2sk() { return gsi2sk; }
    public void setGsi2sk(String gsi2sk) { this.gsi2sk = gsi2sk; }

    // ── GSI4: Unique constraint — one score per panelist per question per interview ─

    @DynamoDbSecondaryPartitionKey(indexNames = "GSI4")
    @DynamoDbAttribute("GSI4PK")
    public String getGsi4pk() { return gsi4pk; }
    public void setGsi4pk(String gsi4pk) { this.gsi4pk = gsi4pk; }

    @DynamoDbSecondarySortKey(indexNames = "GSI4")
    @DynamoDbAttribute("GSI4SK")
    public String getGsi4sk() { return gsi4sk; }
    public void setGsi4sk(String gsi4sk) { this.gsi4sk = gsi4sk; }

    // ── Entity fields ────────────────────────────────────────────────────────

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getTenantId() { return tenantId; }
    public void setTenantId(String tenantId) { this.tenantId = tenantId; }

    public String getInterviewId() { return interviewId; }
    public void setInterviewId(String interviewId) { this.interviewId = interviewId; }

    public String getQuestionId() { return questionId; }
    public void setQuestionId(String questionId) { this.questionId = questionId; }

    public String getQuestionTextSnapshot() { return questionTextSnapshot; }
    public void setQuestionTextSnapshot(String questionTextSnapshot) { this.questionTextSnapshot = questionTextSnapshot; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getPanelistUserId() { return panelistUserId; }
    public void setPanelistUserId(String panelistUserId) { this.panelistUserId = panelistUserId; }

    public Integer getScore() { return score; }
    public void setScore(Integer score) { this.score = score; }

    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }

    public String getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(String submittedAt) { this.submittedAt = submittedAt; }
}
