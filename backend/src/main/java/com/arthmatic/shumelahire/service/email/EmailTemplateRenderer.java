package com.arthmatic.shumelahire.service.email;

import com.arthmatic.shumelahire.entity.EmailClause;
import com.arthmatic.shumelahire.entity.EmailClauseType;
import com.arthmatic.shumelahire.entity.EmailDetailRow;
import com.arthmatic.shumelahire.entity.EmailTemplate;
import com.arthmatic.shumelahire.entity.EmailTemplateKind;
import com.arthmatic.shumelahire.repository.EmailTemplateDataRepository;
import com.arthmatic.shumelahire.service.TemplateMergeUtils;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Renders an {@link EmailTemplate} against a caller-supplied field map and an optional condition
 * context (e.g. an {@code ApplicationStatus} name) into a subject, an HTML body, and a plain-text
 * alternative — replacing the hardcoded {@code String.format}/{@code switch} copy that currently
 * lives in {@code NotificationService} and the other three email-composing services.
 *
 * <p><b>Clause bodies are treated as trusted, sanitized HTML, not plain text.</b> The admin editor
 * wires {@code PARAGRAPH} clause bodies through a rich-text editor, so {@link EmailClause
 * #getBodyTemplate()} for that clause type already contains real markup by the time it reaches
 * here. Splicing a candidate-supplied field value (a name, a reason) directly into that markup
 * without escaping it would be an HTML-injection hole — the exact risk {@code EmailBrandKit}'s own
 * helpers already guard against for their callers. So merge fields are HTML-escaped before being
 * substituted into a {@code PARAGRAPH} body or heading, but left raw for {@code DETAILS_BOX}/
 * {@code CTA_BUTTON}/{@code SUBJECT} clauses, which hand their own (plain, non-HTML) values to
 * {@code EmailBrandKit.detailsBox}/{@code cta} — both of which already escape internally — or, for
 * {@code SUBJECT}, go straight into an email client's subject line, which is not HTML at all and
 * must not have its ampersands turned into {@code &amp;}.
 */
@Service
public class EmailTemplateRenderer {

    private static final Logger logger = LoggerFactory.getLogger(EmailTemplateRenderer.class);

    private final EmailTemplateDataRepository repository;
    private final String appUrl;

    public EmailTemplateRenderer(EmailTemplateDataRepository repository,
                                  @Value("${APP_URL:}") String appUrl) {
        this.repository = repository;
        this.appUrl = appUrl;
    }

    /** One rendered result of a template: what the client's inbox gets, and the plain-text
     *  message the in-app notification center and SQS payload carry — {@code EmailBrandKit
     *  .toPlainText(html)} gives that method its first real caller. */
    public record RenderedEmail(String subject, String html, String plainText) {}

    /** One clause's fate for a given render context — the "clauses evaluated" panel the preview
     *  screen shows an editor, so they can see *why* a clause did or didn't appear rather than
     *  just the final merged output. */
    public record ClauseEvaluation(String label, boolean matched, String reason) {}

    /** Resolves the tenant's active revision for {@code kind} (falling back to
     *  {@link EmailTemplate#defaultFor} if none exists yet) and renders it. */
    public RenderedEmail render(EmailTemplateKind kind, Map<String, String> fields, String conditionContext) {
        EmailTemplate template = repository.findActiveByKind(kind)
                .orElseGet(() -> EmailTemplate.defaultFor(kind));
        return render(template, fields, conditionContext);
    }

    /** Renders an already-resolved template directly — used for previewing an in-progress draft
     *  that may not be persisted yet, and by tests against hand-built templates. */
    public RenderedEmail render(EmailTemplate template, Map<String, String> fields, String conditionContext) {
        Map<String, String> htmlEscapedFields = escapeForHtml(fields);
        String subject = resolveSubject(template, fields, conditionContext);

        StringBuilder bodyHtml = new StringBuilder();
        for (EmailClause clause : bodyClauses(template)) {
            if (!clauseApplies(clause, conditionContext)) {
                continue;
            }
            bodyHtml.append(renderClause(clause, fields, htmlEscapedFields));
        }
        bodyHtml.append(EmailBrandKit.signOff());

        String html = new EmailBrandKit(appUrl).render(null, subject, bodyHtml.toString());
        String plainText = EmailBrandKit.toPlainText(html);
        return new RenderedEmail(subject, html, plainText);
    }

    /**
     * What the preview screen's "clauses evaluated" panel shows: every clause on the template,
     * in render order, with whether it matched for {@code conditionContext} and why — the subject
     * clauses first (exactly one of which is "matched"), then the body clauses (zero to many).
     */
    public List<ClauseEvaluation> evaluate(EmailTemplate template, String conditionContext) {
        List<ClauseEvaluation> evaluations = new java.util.ArrayList<>();

        List<EmailClause> subjectClauses = sortedSubjectClauses(template);
        EmailClause chosenSubject = chooseSubjectClause(subjectClauses, conditionContext);
        for (EmailClause clause : subjectClauses) {
            boolean matched = clause == chosenSubject;
            String reason;
            if (!Boolean.TRUE.equals(clause.getConditional())) {
                reason = matched ? "default subject" : "a conditional subject matched instead";
            } else {
                reason = matched
                        ? "conditionKey '" + clause.getConditionKey() + "' matches"
                        : "conditionKey '" + clause.getConditionKey() + "' does not match — skipped";
            }
            evaluations.add(new ClauseEvaluation(clauseLabel(clause), matched, reason));
        }

        for (EmailClause clause : bodyClauses(template)) {
            boolean matched = clauseApplies(clause, conditionContext);
            String reason;
            if (!Boolean.TRUE.equals(clause.getConditional())) {
                reason = "always sent";
            } else {
                reason = matched
                        ? "conditionKey '" + clause.getConditionKey() + "' matches"
                        : "conditionKey '" + clause.getConditionKey() + "' does not match — skipped";
            }
            evaluations.add(new ClauseEvaluation(clauseLabel(clause), matched, reason));
        }
        return evaluations;
    }

    private String clauseLabel(EmailClause clause) {
        if (clause.getHeading() != null && !clause.getHeading().isBlank()) {
            return clause.getClauseType() + " — " + clause.getHeading();
        }
        return clause.getClauseType().toString();
    }

    private List<EmailClause> bodyClauses(EmailTemplate template) {
        return template.getClauses().stream()
                .filter(c -> c.getClauseType() != EmailClauseType.SUBJECT)
                .sorted(Comparator.comparing(EmailClause::getSortOrder, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private List<EmailClause> sortedSubjectClauses(EmailTemplate template) {
        return template.getClauses().stream()
                .filter(c -> c.getClauseType() == EmailClauseType.SUBJECT)
                .sorted(Comparator.comparing(EmailClause::getSortOrder, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    /**
     * Exactly one SUBJECT clause resolves per render: the first conditional one whose
     * conditionKey matches {@code conditionContext}, or — when none match, which is the common
     * case for every kind except {@code APPLICATION_STATUS_CHANGED} — the one clause with {@code
     * conditional=false}. {@code EmailTemplateController}'s activate-time validation is what
     * guarantees this resolves for any context the template's own clauses declare; a missing
     * match here is enum drift (a status added after the template was last activated), logged and
     * swallowed rather than failing the send — the same "disappear quietly" discipline
     * {@link #clauseApplies} follows for body clauses.
     */
    private EmailClause chooseSubjectClause(List<EmailClause> subjectClauses, String conditionContext) {
        Optional<EmailClause> matched = subjectClauses.stream()
                .filter(c -> Boolean.TRUE.equals(c.getConditional())
                        && c.getConditionKey() != null
                        && c.getConditionKey().equals(conditionContext))
                .findFirst();

        return matched.orElseGet(() -> subjectClauses.stream()
                .filter(c -> !Boolean.TRUE.equals(c.getConditional()))
                .findFirst()
                .orElse(null));
    }

    private String resolveSubject(EmailTemplate template, Map<String, String> fields, String conditionContext) {
        EmailClause chosen = chooseSubjectClause(sortedSubjectClauses(template), conditionContext);
        if (chosen == null) {
            logger.warn("No subject clause resolved for kind {} context {} — sending with an empty subject",
                    template.getKind(), conditionContext);
            return "";
        }
        return TemplateMergeUtils.merge(chosen.getBodyTemplate(), fields);
    }

    /** Whether a body clause renders at all — mirrors {@code ContractDocumentService
     *  .clauseApplies}: a non-conditional clause always applies; a conditional one applies only
     *  when its conditionKey matches the render context. Unlike the contract version, condition
     *  keys here are per-kind dynamic strings (e.g. {@code "STATUS_REJECTED"}), not a fixed
     *  recognised set, so a non-matching key simply does not apply rather than needing its own
     *  "unrecognised key" branch. */
    private boolean clauseApplies(EmailClause clause, String conditionContext) {
        if (!Boolean.TRUE.equals(clause.getConditional())) {
            return true;
        }
        return clause.getConditionKey() != null && clause.getConditionKey().equals(conditionContext);
    }

    private String renderClause(EmailClause clause, Map<String, String> rawFields, Map<String, String> htmlEscapedFields) {
        StringBuilder out = new StringBuilder();
        if (clause.getHeading() != null && !clause.getHeading().isBlank()) {
            String heading = TemplateMergeUtils.merge(clause.getHeading(), rawFields);
            out.append(EmailBrandKit.paragraphOf(EmailBrandKit.bold(heading)));
        }
        switch (clause.getClauseType()) {
            case PARAGRAPH -> out.append(renderParagraph(clause, htmlEscapedFields));
            case DETAILS_BOX -> out.append(renderDetailsBox(clause, rawFields));
            case CTA_BUTTON -> out.append(renderCta(clause, rawFields));
            case SUBJECT -> { /* handled by resolveSubject, never reaches here */ }
        }
        return out.toString();
    }

    private String renderParagraph(EmailClause clause, Map<String, String> htmlEscapedFields) {
        String merged = TemplateMergeUtils.merge(clause.getBodyTemplate(), htmlEscapedFields);
        return "<div style=\"font-size:15px; line-height:1.65; color:" + EmailBrandKit.CHARCOAL
                + "; margin:0 0 16px;\">" + merged + "</div>";
    }

    private String renderDetailsBox(EmailClause clause, Map<String, String> rawFields) {
        List<EmailDetailRow> rows = clause.getRows();
        if (rows == null || rows.isEmpty()) {
            return "";
        }
        String[] pairs = new String[rows.size() * 2];
        int i = 0;
        for (EmailDetailRow row : rows) {
            pairs[i++] = row.getLabel();
            pairs[i++] = TemplateMergeUtils.merge(row.getValueTemplate(), rawFields);
        }
        return EmailBrandKit.detailsBox(EmailBrandKit.rows(pairs));
    }

    private String renderCta(EmailClause clause, Map<String, String> rawFields) {
        String label = TemplateMergeUtils.merge(clause.getBodyTemplate(), rawFields);
        String href = TemplateMergeUtils.merge(clause.getLinkTemplate(), rawFields);
        return EmailBrandKit.cta(label, href);
    }

    private static Map<String, String> escapeForHtml(Map<String, String> fields) {
        Map<String, String> escaped = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            escaped.put(entry.getKey(), entry.getValue() == null ? null : htmlEscape(entry.getValue()));
        }
        return escaped;
    }

    private static String htmlEscape(String text) {
        return text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }
}
