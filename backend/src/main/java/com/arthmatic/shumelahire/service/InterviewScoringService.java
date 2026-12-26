package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewQuestion;
import com.arthmatic.shumelahire.entity.InterviewQuestionCategory;
import com.arthmatic.shumelahire.entity.InterviewQuestionScore;
import com.arthmatic.shumelahire.entity.InterviewQuestionSet;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewQuestionScoreDataRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Register #90: per-question, per-panelist interview scoring — the real model IDC's HR/Line
 * Manager interview rating forms use, replacing {@link com.arthmatic.shumelahire.entity.
 * InterviewFeedback}'s four generic numeric fields. Additive: {@code InterviewFeedback}'s own
 * free-text/recommendation fields are untouched and still submitted alongside these scores.
 */
@Service
public class InterviewScoringService {

    @Autowired
    private InterviewQuestionScoreDataRepository scoreRepository;

    @Autowired
    private InterviewQuestionBankService questionBankService;

    @Autowired
    private InterviewService interviewService;

    @Autowired
    private InterviewDataRepository interviewRepository;

    /** One question's score from one panelist, as submitted from the score-capture form. */
    public record QuestionScoreInput(String questionId, Integer score, String note) {}

    /** The averaged 0-5 Interview-category input to {@code CandidateComparisonService}'s
     *  weighted Overall Score, plus an honest count of what it was averaged across. */
    public record OverallInterviewScore(Double average, int scoredCount, int interviewCount) {}

    /** A category's average across every score recorded for it so far — across all panelists,
     *  not per-panelist — with an honest count rather than a fabricated completeness percentage
     *  (unlike {@code ScoreCard}, there is no fixed "expected total" to measure against here: the
     *  panel roster size and question count can both still change after scoring begins). */
    public record SectionAverage(Double average, int scoredCount, String confidenceNote) {}

    /** Records (or updates, if this panelist already scored this question) every score in one
     *  submission. Each question's text/category is snapshotted from the set at submission time —
     *  a later edit to the question bank never retroactively changes what a past score was
     *  actually scored against. */
    public List<InterviewQuestionScore> submitQuestionScores(String interviewId, String panelistUserId,
                                                              List<QuestionScoreInput> inputs) {
        Interview interview = interviewService.getInterviewById(interviewId);
        if (interview.getQuestionSetId() == null) {
            throw new IllegalStateException("This interview has no question set assigned");
        }
        InterviewQuestionSet set = questionBankService.getSet(interview.getQuestionSetId());
        Map<String, InterviewQuestion> questionsById = set.getQuestions().stream()
                .collect(java.util.stream.Collectors.toMap(InterviewQuestion::getId, q -> q));

        return inputs.stream().map(input -> {
            InterviewQuestion question = questionsById.get(input.questionId());
            if (question == null) {
                throw new IllegalArgumentException("Question not found in set: " + input.questionId());
            }

            InterviewQuestionScore scoreEntity = scoreRepository
                    .findByInterviewIdAndQuestionIdAndPanelistUserId(interviewId, input.questionId(), panelistUserId)
                    .orElseGet(InterviewQuestionScore::new);

            scoreEntity.setInterviewId(interviewId);
            scoreEntity.setQuestionId(input.questionId());
            scoreEntity.setQuestionTextSnapshot(question.getText());
            scoreEntity.setCategory(question.getCategory());
            scoreEntity.setPanelistUserId(panelistUserId);
            scoreEntity.setScore(input.score());
            scoreEntity.setNote(input.note());
            scoreEntity.setSubmittedAt(LocalDateTime.now());
            return scoreRepository.save(scoreEntity);
        }).toList();
    }

    public List<InterviewQuestionScore> getScoresForInterview(String interviewId) {
        return scoreRepository.findByInterviewId(interviewId);
    }

    public List<InterviewQuestionScore> getScoresForPanelist(String interviewId, String panelistUserId) {
        return scoreRepository.findByInterviewIdAndPanelistUserId(interviewId, panelistUserId);
    }

    /** One average per category that has at least one score; a category with none is omitted
     *  entirely rather than reported as a fabricated zero — the same "say what's missing, don't
     *  default to zero" discipline {@code ScoreCard.confidenceNote()} already established. */
    public Map<InterviewQuestionCategory, SectionAverage> computeSectionAverages(String interviewId) {
        List<InterviewQuestionScore> scores = getScoresForInterview(interviewId);
        Map<InterviewQuestionCategory, SectionAverage> result = new EnumMap<>(InterviewQuestionCategory.class);

        for (InterviewQuestionCategory category : InterviewQuestionCategory.values()) {
            List<InterviewQuestionScore> inCategory = scores.stream()
                    .filter(s -> category.equals(s.getCategory()) && s.getScore() != null)
                    .toList();
            if (inCategory.isEmpty()) continue;

            double average = inCategory.stream().mapToInt(InterviewQuestionScore::getScore).average().orElse(0);
            result.put(category, new SectionAverage(
                    average,
                    inCategory.size(),
                    "averaged across " + inCategory.size() + " score(s)"));
        }
        return result;
    }

    /**
     * One Interview-category number for {@code CandidateComparisonService}, across every round
     * and every panelist for this application — register-#90's per-question scores averaged
     * together, not {@code Interview.recommendation}'s last-write-wins single field. A candidate
     * interviewed twice (e.g. a panel round and a line-manager round) gets one pooled average
     * across both, not a pick of either.
     */
    public OverallInterviewScore computeOverallInterviewScore(String applicationId) {
        List<Interview> interviews = interviewRepository.findByApplicationId(applicationId);
        List<InterviewQuestionScore> allScores = interviews.stream()
                .flatMap(interview -> getScoresForInterview(interview.getId()).stream())
                .filter(s -> s.getScore() != null)
                .toList();

        if (allScores.isEmpty()) {
            return new OverallInterviewScore(null, 0, interviews.size());
        }

        double average = allScores.stream().mapToInt(InterviewQuestionScore::getScore).average().orElse(0);
        return new OverallInterviewScore(average, allScores.size(), interviews.size());
    }
}
