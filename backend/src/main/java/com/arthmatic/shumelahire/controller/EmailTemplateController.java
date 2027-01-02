package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.dto.ErrorResponse;
import com.arthmatic.shumelahire.entity.EmailClause;
import com.arthmatic.shumelahire.entity.EmailClauseType;
import com.arthmatic.shumelahire.entity.EmailTemplate;
import com.arthmatic.shumelahire.entity.EmailTemplateKind;
import com.arthmatic.shumelahire.repository.EmailTemplateDataRepository;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer.ClauseEvaluation;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer.RenderedEmail;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Admin CRUD for the email template library — the same shape {@code ContractTemplateController}
 * uses for the contract clause library, widened to {@code ADMIN} and {@code HR_MANAGER} per
 * register #141's scoping decision (contracts stay {@code ADMIN}-only; email copy is something
 * HR owns day to day).
 */
@RestController
@RequestMapping("/api/email-templates")
@PreAuthorize("hasAnyRole('ADMIN', 'HR_MANAGER')")
public class EmailTemplateController {

    @Autowired
    private EmailTemplateDataRepository emailTemplateRepository;

    @Autowired
    private EmailTemplateRenderer renderer;

    @PostMapping
    public ResponseEntity<EmailTemplate> create(@RequestBody EmailTemplate template) {
        template.setId(null);
        template.setIsActive(false);
        if (template.getVersionNumber() == null) {
            int nextVersion = emailTemplateRepository.findByKind(template.getKind()).stream()
                    .map(EmailTemplate::getVersionNumber)
                    .filter(Objects::nonNull)
                    .max(Integer::compareTo)
                    .orElse(0) + 1;
            template.setVersionNumber(nextVersion);
        }
        return ResponseEntity.ok(emailTemplateRepository.save(template));
    }

    /** Every revision ever saved for a kind, newest first — this list doubles as the version
     *  history view, same as {@code ContractTemplateController.list}. */
    @GetMapping
    public ResponseEntity<List<EmailTemplate>> list(@RequestParam EmailTemplateKind kind) {
        return ResponseEntity.ok(emailTemplateRepository.findByKind(kind));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> get(@PathVariable String id) {
        return emailTemplateRepository.findById(id)
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Activates this revision and deactivates the prior active revision for the same {@code kind}
     * — the same one-active-row discipline {@code ContractTemplateController.activate} uses.
     *
     * <p>Rejects the save first if the template's SUBJECT clauses don't resolve unambiguously —
     * {@code EmailTemplateRenderer} always renders exactly one subject, but a template missing its
     * default clause, or with two conditional clauses claiming the same {@code conditionKey},
     * would let the renderer's own "disappear quietly" fallback mask a real admin mistake until a
     * real send exercises the gap. Catching a duplicate/missing default here, at edit time, is
     * much cheaper than catching it in a sent email.</p>
     */
    @PostMapping("/{id}/activate")
    public ResponseEntity<?> activate(@PathVariable String id) {
        EmailTemplate target = emailTemplateRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Email template not found: " + id));

        String validationError = validateSubjectCoverage(target);
        if (validationError != null) {
            return ResponseEntity.badRequest().body(new ErrorResponse(validationError));
        }

        for (EmailTemplate existing : emailTemplateRepository.findByKind(target.getKind())) {
            if (Boolean.TRUE.equals(existing.getIsActive()) && !existing.getId().equals(target.getId())) {
                existing.setIsActive(false);
                emailTemplateRepository.save(existing);
            }
        }

        target.setIsActive(true);
        return ResponseEntity.ok(emailTemplateRepository.save(target));
    }

    /**
     * Renders the supplied (possibly unsaved) clause list directly, rather than a persisted
     * template — the editor's Preview button must work on a draft the admin hasn't saved yet.
     *
     * <p>Deliberately takes the merge-field map from the caller rather than a {@code referenceId}
     * to resolve against a real record: the per-kind resolvers that turn "this application" into
     * a field map (one {@code buildEmailMergeFields} method per domain service) are built
     * alongside each composer's migration in a later PR, not here. Until then, the caller (the
     * editor UI, or a test) supplies the fields directly.</p>
     */
    @PostMapping("/preview")
    public ResponseEntity<PreviewResponse> preview(@RequestBody PreviewRequest request) {
        EmailTemplate draft = new EmailTemplate();
        draft.setKind(request.getKind());
        draft.setClauses(request.getClauses());

        Map<String, String> fields = request.getFields() != null ? request.getFields() : Map.of();
        RenderedEmail rendered = renderer.render(draft, fields, request.getConditionContext());
        List<ClauseEvaluation> matches = renderer.evaluate(draft, request.getConditionContext());

        return ResponseEntity.ok(new PreviewResponse(rendered.subject(), rendered.html(), matches));
    }

    /**
     * Only SUBJECT coverage is validated: {@code EmailTemplateRenderer.evaluate} shows every body
     * clause's fate, and a duplicate or missing conditional body clause is not actually ambiguous
     * the way a subject is — {@code clauseApplies} is a filter (zero to many clauses may render at
     * once, same as {@code ContractDocumentService}'s single {@code ASR_CLAUSE} toggle), while
     * subject resolution is a select-exactly-one. A subject with no default, or two conditional
     * subjects both claiming the same {@code conditionKey}, is the one shape that can silently
     * pick the wrong winner (or none at all) — that is what this guards against.
     */
    private String validateSubjectCoverage(EmailTemplate template) {
        List<EmailClause> subjectClauses = template.getClauses().stream()
                .filter(c -> c.getClauseType() == EmailClauseType.SUBJECT)
                .toList();

        if (subjectClauses.isEmpty()) {
            return "This template has no subject clause — every email needs one";
        }

        long defaultCount = subjectClauses.stream().filter(c -> !Boolean.TRUE.equals(c.getConditional())).count();
        if (defaultCount == 0) {
            return "This template has no default (non-conditional) subject clause — a status with no "
                    + "matching clause would send with an empty subject";
        }
        if (defaultCount > 1) {
            return "This template has more than one default subject clause — exactly one must be "
                    + "non-conditional";
        }

        Set<String> seenConditionKeys = new HashSet<>();
        for (EmailClause clause : subjectClauses) {
            if (!Boolean.TRUE.equals(clause.getConditional())) {
                continue;
            }
            if (clause.getConditionKey() == null || clause.getConditionKey().isBlank()) {
                return "A conditional subject clause is missing its condition key";
            }
            if (!seenConditionKeys.add(clause.getConditionKey())) {
                return "Two subject clauses both claim condition key '" + clause.getConditionKey()
                        + "' — only one can win, and which one is not guaranteed";
            }
        }
        return null;
    }

    public static class PreviewRequest {
        private EmailTemplateKind kind;
        private List<EmailClause> clauses;
        private Map<String, String> fields;
        private String conditionContext;

        public EmailTemplateKind getKind() { return kind; }
        public void setKind(EmailTemplateKind kind) { this.kind = kind; }

        public List<EmailClause> getClauses() { return clauses; }
        public void setClauses(List<EmailClause> clauses) { this.clauses = clauses; }

        public Map<String, String> getFields() { return fields; }
        public void setFields(Map<String, String> fields) { this.fields = fields; }

        public String getConditionContext() { return conditionContext; }
        public void setConditionContext(String conditionContext) { this.conditionContext = conditionContext; }
    }

    public static class PreviewResponse {
        private final String subject;
        private final String html;
        private final List<ClauseEvaluation> matches;

        public PreviewResponse(String subject, String html, List<ClauseEvaluation> matches) {
            this.subject = subject;
            this.html = html;
            this.matches = matches;
        }

        public String getSubject() { return subject; }
        public String getHtml() { return html; }
        public List<ClauseEvaluation> getMatches() { return matches; }
    }
}
