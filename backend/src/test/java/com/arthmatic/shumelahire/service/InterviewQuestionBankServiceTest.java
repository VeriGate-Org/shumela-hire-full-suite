package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.ai.InterviewQuestionDto.GeneratedQuestion;
import com.arthmatic.shumelahire.entity.InterviewQuestion;
import com.arthmatic.shumelahire.entity.InterviewQuestionCategory;
import com.arthmatic.shumelahire.entity.InterviewQuestionSet;
import com.arthmatic.shumelahire.repository.InterviewQuestionSetDataRepository;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Register #90: the structured question bank, and the real destination for the AI interview
 * question generator's output (previously mounted with no {@code onApply} handler at all).
 */
@ExtendWith(MockitoExtension.class)
class InterviewQuestionBankServiceTest {

    @Mock private InterviewQuestionSetDataRepository questionSetRepository;

    @InjectMocks
    private InterviewQuestionBankService service;

    private InterviewQuestionSet existingSet() {
        InterviewQuestionSet set = new InterviewQuestionSet();
        set.setId("set-1");
        set.setTitle("Deal Finance Panel");
        return set;
    }

    @Test
    @DisplayName("creating a set persists the title and requisition link")
    void createsSet() {
        when(questionSetRepository.save(any(InterviewQuestionSet.class)))
                .thenAnswer(inv -> inv.getArgument(0));

        InterviewQuestionSet set = service.createSet("Deal Finance Panel", "req-1", "hr-admin-1");

        assertThat(set.getTitle()).isEqualTo("Deal Finance Panel");
        assertThat(set.getRequisitionId()).isEqualTo("req-1");
        assertThat(set.getCreatedBy()).isEqualTo("hr-admin-1");
        assertThat(set.getCreatedAt()).isNotNull();
    }

    @Test
    @DisplayName("addQuestion appends to the set's question list")
    void addsQuestion() {
        InterviewQuestionSet set = existingSet();
        when(questionSetRepository.findById("set-1")).thenReturn(Optional.of(set));
        when(questionSetRepository.save(any(InterviewQuestionSet.class))).thenAnswer(inv -> inv.getArgument(0));

        InterviewQuestion question = new InterviewQuestion();
        question.setText("Key risks in project finance and mitigants");
        question.setCategory(InterviewQuestionCategory.TECHNICAL);
        question.setEssential(true);

        InterviewQuestionSet updated = service.addQuestion("set-1", question);

        assertThat(updated.getQuestions()).hasSize(1);
        assertThat(updated.getQuestions().get(0).getText()).isEqualTo("Key risks in project finance and mitigants");
        assertThat(updated.getQuestions().get(0).getEssential()).isTrue();
    }

    @Test
    @DisplayName("removeQuestion drops only the matching question id")
    void removesQuestion() {
        InterviewQuestionSet set = existingSet();
        InterviewQuestion keep = new InterviewQuestion();
        keep.setId("q-keep");
        InterviewQuestion drop = new InterviewQuestion();
        drop.setId("q-drop");
        set.setQuestions(new java.util.ArrayList<>(List.of(keep, drop)));
        when(questionSetRepository.findById("set-1")).thenReturn(Optional.of(set));
        when(questionSetRepository.save(any(InterviewQuestionSet.class))).thenAnswer(inv -> inv.getArgument(0));

        InterviewQuestionSet updated = service.removeQuestion("set-1", "q-drop");

        assertThat(updated.getQuestions()).extracting(InterviewQuestion::getId).containsExactly("q-keep");
    }

    @Test
    @DisplayName("an unknown set id is refused rather than silently creating one")
    void unknownSetRefused() {
        when(questionSetRepository.findById("nope")).thenReturn(Optional.empty());

        assertThrows(IllegalArgumentException.class, () -> service.addQuestion("nope", new InterviewQuestion()));
    }

    @Test
    @DisplayName("importFromAiSuggestions maps generated questions into the set, defaulting an unrecognised category to TECHNICAL")
    void importsAiSuggestions() {
        InterviewQuestionSet set = existingSet();
        when(questionSetRepository.findById("set-1")).thenReturn(Optional.of(set));
        when(questionSetRepository.save(any(InterviewQuestionSet.class))).thenAnswer(inv -> inv.getArgument(0));

        GeneratedQuestion technical = new GeneratedQuestion();
        technical.setQuestion("Describe your financial modelling experience");
        technical.setCategory("TECHNICAL");

        GeneratedQuestion unrecognised = new GeneratedQuestion();
        unrecognised.setQuestion("What drives you?");
        unrecognised.setCategory("something-the-ai-made-up");

        InterviewQuestionSet updated = service.importFromAiSuggestions("set-1", List.of(technical, unrecognised));

        assertThat(updated.getQuestions()).hasSize(2);
        assertThat(updated.getQuestions().get(0).getCategory()).isEqualTo(InterviewQuestionCategory.TECHNICAL);
        assertThat(updated.getQuestions().get(1).getCategory()).isEqualTo(InterviewQuestionCategory.TECHNICAL);
    }
}
