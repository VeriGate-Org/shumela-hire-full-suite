package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.ai.InterviewQuestionDto.GeneratedQuestion;
import com.arthmatic.shumelahire.entity.InterviewQuestion;
import com.arthmatic.shumelahire.entity.InterviewQuestionSet;
import com.arthmatic.shumelahire.service.InterviewQuestionBankService;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Register #90: the structured interview question bank — HR Admin-managed, interviewer-readable. */
@RestController
@RequestMapping("/api/interview-question-sets")
@PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HIRING_MANAGER', 'INTERVIEWER', 'HR_ADMINISTRATOR')")
public class InterviewQuestionBankController {

    @Autowired
    private InterviewQuestionBankService questionBankService;

    @PostMapping
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<InterviewQuestionSet> createSet(@RequestParam String title,
                                                          @RequestParam(required = false) String requisitionId,
                                                          @RequestParam String createdBy) {
        return ResponseEntity.ok(questionBankService.createSet(title, requisitionId, createdBy));
    }

    @GetMapping("/{id}")
    public ResponseEntity<InterviewQuestionSet> getSet(@PathVariable String id) {
        try {
            return ResponseEntity.ok(questionBankService.getSet(id));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @GetMapping("/requisition/{requisitionId}")
    public ResponseEntity<List<InterviewQuestionSet>> getSetsForRequisition(@PathVariable String requisitionId) {
        return ResponseEntity.ok(questionBankService.getSetsForRequisition(requisitionId));
    }

    @GetMapping("/generic")
    public ResponseEntity<List<InterviewQuestionSet>> getGenericSets() {
        return ResponseEntity.ok(questionBankService.getGenericSets());
    }

    @PostMapping("/{id}/questions")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<InterviewQuestionSet> addQuestion(@PathVariable String id,
                                                            @RequestBody InterviewQuestion question) {
        try {
            return ResponseEntity.ok(questionBankService.addQuestion(id, question));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @DeleteMapping("/{id}/questions/{questionId}")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<InterviewQuestionSet> removeQuestion(@PathVariable String id,
                                                               @PathVariable String questionId) {
        try {
            return ResponseEntity.ok(questionBankService.removeQuestion(id, questionId));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping("/{id}/import-ai-suggestions")
    @PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER', 'RECRUITER', 'HR_ADMINISTRATOR')")
    public ResponseEntity<InterviewQuestionSet> importAiSuggestions(@PathVariable String id,
                                                                    @RequestBody List<GeneratedQuestion> suggestions) {
        try {
            return ResponseEntity.ok(questionBankService.importFromAiSuggestions(id, suggestions));
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }
}
