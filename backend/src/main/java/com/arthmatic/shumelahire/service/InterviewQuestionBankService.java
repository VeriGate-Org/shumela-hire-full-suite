package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.ai.InterviewQuestionDto.GeneratedQuestion;
import com.arthmatic.shumelahire.entity.InterviewQuestion;
import com.arthmatic.shumelahire.entity.InterviewQuestionCategory;
import com.arthmatic.shumelahire.entity.InterviewQuestionSet;
import com.arthmatic.shumelahire.repository.InterviewQuestionSetDataRepository;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Register #90: CRUD for the structured interview question bank, and the real destination for the
 * AI interview-question generator's output — previously mounted with no {@code onApply} handler at
 * all (see the register #90 plan's Context), so generating questions was a dead end.
 */
@Service
public class InterviewQuestionBankService {

    @Autowired
    private InterviewQuestionSetDataRepository questionSetRepository;

    public InterviewQuestionSet createSet(String title, String requisitionId, String createdBy) {
        InterviewQuestionSet set = new InterviewQuestionSet();
        set.setTitle(title);
        set.setRequisitionId(requisitionId);
        set.setCreatedBy(createdBy);
        set.setCreatedAt(LocalDateTime.now());
        set.setUpdatedAt(LocalDateTime.now());
        return questionSetRepository.save(set);
    }

    public InterviewQuestionSet getSet(String id) {
        return questionSetRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Question set not found: " + id));
    }

    public InterviewQuestionSet addQuestion(String setId, InterviewQuestion question) {
        InterviewQuestionSet set = getSet(setId);
        set.getQuestions().add(question);
        set.setUpdatedAt(LocalDateTime.now());
        return questionSetRepository.save(set);
    }

    public InterviewQuestionSet removeQuestion(String setId, String questionId) {
        InterviewQuestionSet set = getSet(setId);
        set.getQuestions().removeIf(q -> questionId.equals(q.getId()));
        set.setUpdatedAt(LocalDateTime.now());
        return questionSetRepository.save(set);
    }

    public List<InterviewQuestionSet> getSetsForRequisition(String requisitionId) {
        return questionSetRepository.findByRequisitionId(requisitionId);
    }

    public List<InterviewQuestionSet> getGenericSets() {
        return questionSetRepository.findActiveGeneric();
    }

    /** Imports AI-suggested questions into an existing set — the destination
     *  {@code AiInterviewQuestionGenerator}'s {@code onApply} callback now actually has. A
     *  category the AI returns in free text that doesn't match a known category falls back to
     *  TECHNICAL rather than failing the whole import. */
    public InterviewQuestionSet importFromAiSuggestions(String setId, List<GeneratedQuestion> suggestions) {
        InterviewQuestionSet set = getSet(setId);
        for (GeneratedQuestion suggestion : suggestions) {
            InterviewQuestion question = new InterviewQuestion();
            question.setText(suggestion.getQuestion());
            question.setCategory(parseCategory(suggestion.getCategory()));
            question.setDisplayOrder(set.getQuestions().size());
            set.getQuestions().add(question);
        }
        set.setUpdatedAt(LocalDateTime.now());
        return questionSetRepository.save(set);
    }

    private static InterviewQuestionCategory parseCategory(String raw) {
        if (raw == null || raw.isBlank()) return InterviewQuestionCategory.TECHNICAL;
        try {
            return InterviewQuestionCategory.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return InterviewQuestionCategory.TECHNICAL;
        }
    }
}
