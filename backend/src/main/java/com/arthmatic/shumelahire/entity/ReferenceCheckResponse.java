package com.arthmatic.shumelahire.entity;

/**
 * One answered question on a {@link ReferenceCheck}. {@code questionText} is snapshotted from the
 * {@link ReferenceCheckTemplate} at the moment the request was sent, not read live from the
 * template at render time — so a later edit to the question wording never retroactively changes
 * what an already-answered record appears to have asked.
 */
public class ReferenceCheckResponse {

    private String questionId;

    private String questionText;

    private String answerText;

    public ReferenceCheckResponse() {
    }

    public ReferenceCheckResponse(String questionId, String questionText, String answerText) {
        this.questionId = questionId;
        this.questionText = questionText;
        this.answerText = answerText;
    }

    public String getQuestionId() { return questionId; }
    public void setQuestionId(String questionId) { this.questionId = questionId; }

    public String getQuestionText() { return questionText; }
    public void setQuestionText(String questionText) { this.questionText = questionText; }

    public String getAnswerText() { return answerText; }
    public void setAnswerText(String answerText) { this.answerText = answerText; }
}
