package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.Interview;
import com.arthmatic.shumelahire.entity.InterviewQuestion;
import com.arthmatic.shumelahire.entity.InterviewQuestionCategory;
import com.arthmatic.shumelahire.entity.InterviewQuestionScore;
import com.arthmatic.shumelahire.entity.InterviewQuestionSet;
import com.arthmatic.shumelahire.repository.InterviewDataRepository;
import com.arthmatic.shumelahire.repository.InterviewQuestionScoreDataRepository;
import com.arthmatic.shumelahire.service.InterviewScoringService.OverallInterviewScore;
import com.arthmatic.shumelahire.service.InterviewScoringService.QuestionScoreInput;
import com.arthmatic.shumelahire.service.InterviewScoringService.SectionAverage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Register #90: per-question, per-panelist scoring — the real model IDC's interview rating forms
 * use, replacing InterviewFeedback's four generic numeric fields.
 */
@ExtendWith(MockitoExtension.class)
class InterviewScoringServiceTest {

    @Mock private InterviewQuestionScoreDataRepository scoreRepository;
    @Mock private InterviewQuestionBankService questionBankService;
    @Mock private InterviewService interviewService;
    @Mock private InterviewDataRepository interviewRepository;

    @InjectMocks
    private InterviewScoringService service;

    private InterviewQuestion technicalQuestion;
    private InterviewQuestion behaviouralQuestion;
    private InterviewQuestionSet set;
    private Interview interview;

    @BeforeEach
    void setUp() {
        technicalQuestion = new InterviewQuestion();
        technicalQuestion.setId("q-technical");
        technicalQuestion.setText("Key risks in project finance and mitigants");
        technicalQuestion.setCategory(InterviewQuestionCategory.TECHNICAL);

        behaviouralQuestion = new InterviewQuestion();
        behaviouralQuestion.setId("q-behavioural");
        behaviouralQuestion.setText("Tell us about a time you could not get everything done on time.");
        behaviouralQuestion.setCategory(InterviewQuestionCategory.BEHAVIOURAL);
        behaviouralQuestion.setCompetencyName("Planning and Organising");

        set = new InterviewQuestionSet();
        set.setId("set-1");
        set.setQuestions(List.of(technicalQuestion, behaviouralQuestion));

        interview = new Interview();
        interview.setId("interview-1");
        interview.setQuestionSetId("set-1");
    }

    @Test
    @DisplayName("submits scores for every question, snapshotting text and category from the set")
    void submitsScoresWithSnapshot() {
        when(interviewService.getInterviewById("interview-1")).thenReturn(interview);
        when(questionBankService.getSet("set-1")).thenReturn(set);
        when(scoreRepository.findByInterviewIdAndQuestionIdAndPanelistUserId("interview-1", "q-technical", "panelist-1"))
                .thenReturn(Optional.empty());
        when(scoreRepository.findByInterviewIdAndQuestionIdAndPanelistUserId("interview-1", "q-behavioural", "panelist-1"))
                .thenReturn(Optional.empty());
        when(scoreRepository.save(any(InterviewQuestionScore.class))).thenAnswer(inv -> inv.getArgument(0));

        List<InterviewQuestionScore> saved = service.submitQuestionScores("interview-1", "panelist-1", List.of(
                new QuestionScoreInput("q-technical", 4, null),
                new QuestionScoreInput("q-behavioural", 5, "Strong example")));

        assertThat(saved).hasSize(2);
        assertThat(saved.get(0).getQuestionTextSnapshot()).isEqualTo("Key risks in project finance and mitigants");
        assertThat(saved.get(0).getCategory()).isEqualTo(InterviewQuestionCategory.TECHNICAL);
        assertThat(saved.get(1).getNote()).isEqualTo("Strong example");
    }

    @Test
    @DisplayName("resubmitting a score for the same (interview, question, panelist) updates the existing row")
    void resubmissionUpdatesExistingRow() {
        InterviewQuestionScore existing = new InterviewQuestionScore();
        existing.setId("score-1");
        existing.setScore(2);

        when(interviewService.getInterviewById("interview-1")).thenReturn(interview);
        when(questionBankService.getSet("set-1")).thenReturn(set);
        when(scoreRepository.findByInterviewIdAndQuestionIdAndPanelistUserId("interview-1", "q-technical", "panelist-1"))
                .thenReturn(Optional.of(existing));
        when(scoreRepository.save(any(InterviewQuestionScore.class))).thenAnswer(inv -> inv.getArgument(0));

        List<InterviewQuestionScore> saved = service.submitQuestionScores("interview-1", "panelist-1",
                List.of(new QuestionScoreInput("q-technical", 5, null)));

        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).getId()).isEqualTo("score-1");
        assertThat(saved.get(0).getScore()).isEqualTo(5);
    }

    @Test
    @DisplayName("a question id not in the assigned set is refused")
    void unknownQuestionRefused() {
        when(interviewService.getInterviewById("interview-1")).thenReturn(interview);
        when(questionBankService.getSet("set-1")).thenReturn(set);

        assertThrows(IllegalArgumentException.class, () -> service.submitQuestionScores(
                "interview-1", "panelist-1", List.of(new QuestionScoreInput("nope", 3, null))));
    }

    @Test
    @DisplayName("an interview with no question set assigned refuses scoring rather than silently accepting it")
    void noQuestionSetAssignedRefused() {
        Interview noSet = new Interview();
        noSet.setId("interview-2");
        when(interviewService.getInterviewById("interview-2")).thenReturn(noSet);

        assertThrows(IllegalStateException.class, () -> service.submitQuestionScores(
                "interview-2", "panelist-1", List.of(new QuestionScoreInput("q-technical", 3, null))));
    }

    @Test
    @DisplayName("section averages are computed per category and omit a category with zero scores")
    void sectionAveragesOmitUnscoredCategories() {
        InterviewQuestionScore technicalScoreA = scoreOf(InterviewQuestionCategory.TECHNICAL, 4);
        InterviewQuestionScore technicalScoreB = scoreOf(InterviewQuestionCategory.TECHNICAL, 2);
        when(scoreRepository.findByInterviewId("interview-1")).thenReturn(List.of(technicalScoreA, technicalScoreB));

        Map<InterviewQuestionCategory, SectionAverage> averages = service.computeSectionAverages("interview-1");

        assertThat(averages).containsKey(InterviewQuestionCategory.TECHNICAL);
        assertThat(averages.get(InterviewQuestionCategory.TECHNICAL).average()).isEqualTo(3.0);
        assertThat(averages.get(InterviewQuestionCategory.TECHNICAL).scoredCount()).isEqualTo(2);
        assertThat(averages).doesNotContainKey(InterviewQuestionCategory.BEHAVIOURAL);
        assertThat(averages).doesNotContainKey(InterviewQuestionCategory.MOTIVATIONAL);
    }

    private static InterviewQuestionScore scoreOf(InterviewQuestionCategory category, int score) {
        InterviewQuestionScore s = new InterviewQuestionScore();
        s.setCategory(category);
        s.setScore(score);
        return s;
    }

    @Test
    @DisplayName("overall interview score pools scores across every round and panelist for the application")
    void overallInterviewScoreAveragesAcrossRounds() {
        Interview round1 = new Interview();
        round1.setId("interview-1");
        Interview round2 = new Interview();
        round2.setId("interview-2");
        when(interviewRepository.findByApplicationId("app-1")).thenReturn(List.of(round1, round2));
        when(scoreRepository.findByInterviewId("interview-1"))
                .thenReturn(List.of(scoreOf(InterviewQuestionCategory.TECHNICAL, 4)));
        when(scoreRepository.findByInterviewId("interview-2"))
                .thenReturn(List.of(scoreOf(InterviewQuestionCategory.BEHAVIOURAL, 2)));

        OverallInterviewScore result = service.computeOverallInterviewScore("app-1");

        assertThat(result.average()).isEqualTo(3.0);
        assertThat(result.scoredCount()).isEqualTo(2);
        assertThat(result.interviewCount()).isEqualTo(2);
    }

    @Test
    @DisplayName("overall interview score is null, not a fabricated zero, when nothing has been scored")
    void overallInterviewScoreNullWhenUnscored() {
        Interview round1 = new Interview();
        round1.setId("interview-1");
        when(interviewRepository.findByApplicationId("app-1")).thenReturn(List.of(round1));
        when(scoreRepository.findByInterviewId("interview-1")).thenReturn(List.of());

        OverallInterviewScore result = service.computeOverallInterviewScore("app-1");

        assertThat(result.average()).isNull();
        assertThat(result.scoredCount()).isEqualTo(0);
        assertThat(result.interviewCount()).isEqualTo(1);
    }
}
