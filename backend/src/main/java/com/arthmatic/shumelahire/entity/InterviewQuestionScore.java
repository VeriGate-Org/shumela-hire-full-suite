package com.arthmatic.shumelahire.entity;

import java.time.LocalDateTime;

/**
 * One panelist's score against one question, for one interview — register #90. Replaces
 * {@code InterviewFeedback}'s four generic numeric fields (rating/communicationSkills/
 * technicalSkills/culturalFit) with the real per-question, per-panelist model IDC's rating forms
 * actually use. {@code questionText}/{@code category} are snapshotted at scoring time — the same
 * reasoning {@code ReferenceCheckResponse} already uses for its question text — so a later edit to
 * the question bank never retroactively changes what a past score was actually scored against.
 */
public class InterviewQuestionScore extends TenantAwareEntity {

    private String id;
    private String interviewId;
    private String questionId;
    private String questionTextSnapshot;
    private InterviewQuestionCategory category;
    private String panelistUserId;
    private Integer score;
    private String note;
    private LocalDateTime submittedAt;

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getInterviewId() { return interviewId; }
    public void setInterviewId(String interviewId) { this.interviewId = interviewId; }

    public String getQuestionId() { return questionId; }
    public void setQuestionId(String questionId) { this.questionId = questionId; }

    public String getQuestionTextSnapshot() { return questionTextSnapshot; }
    public void setQuestionTextSnapshot(String questionTextSnapshot) { this.questionTextSnapshot = questionTextSnapshot; }

    public InterviewQuestionCategory getCategory() { return category; }
    public void setCategory(InterviewQuestionCategory category) { this.category = category; }

    public String getPanelistUserId() { return panelistUserId; }
    public void setPanelistUserId(String panelistUserId) { this.panelistUserId = panelistUserId; }

    public Integer getScore() { return score; }
    public void setScore(Integer score) { this.score = score; }

    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }

    public LocalDateTime getSubmittedAt() { return submittedAt; }
    public void setSubmittedAt(LocalDateTime submittedAt) { this.submittedAt = submittedAt; }
}
