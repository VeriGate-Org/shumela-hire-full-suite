package com.arthmatic.shumelahire.service.email;

import com.arthmatic.shumelahire.entity.EmailClause;
import com.arthmatic.shumelahire.entity.EmailClauseType;
import com.arthmatic.shumelahire.entity.EmailDetailRow;
import com.arthmatic.shumelahire.entity.EmailTemplate;
import com.arthmatic.shumelahire.entity.EmailTemplateKind;
import com.arthmatic.shumelahire.repository.EmailTemplateDataRepository;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer.ClauseEvaluation;
import com.arthmatic.shumelahire.service.email.EmailTemplateRenderer.RenderedEmail;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

/**
 * Hand-built templates only — no classpath JSON yet (that's register #140's PR A3), no controller.
 * Mirrors {@code ContractDocumentServiceTest}'s own convention of stubbing the repository to
 * return empty so every render exercises a deliberately chosen path, rather than standing up real
 * persisted data.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class EmailTemplateRendererTest {

    @Mock
    private EmailTemplateDataRepository repository;

    private EmailTemplateRenderer renderer;

    @BeforeEach
    void setUp() {
        renderer = new EmailTemplateRenderer(repository, "https://dev.shumelahire.co.za");
    }

    private EmailClause subject(String bodyTemplate, int sortOrder, boolean conditional, String conditionKey) {
        EmailClause clause = new EmailClause();
        clause.setClauseType(EmailClauseType.SUBJECT);
        clause.setBodyTemplate(bodyTemplate);
        clause.setSortOrder(sortOrder);
        clause.setConditional(conditional);
        clause.setConditionKey(conditionKey);
        return clause;
    }

    private EmailClause paragraph(String bodyTemplate, int sortOrder) {
        EmailClause clause = new EmailClause();
        clause.setClauseType(EmailClauseType.PARAGRAPH);
        clause.setBodyTemplate(bodyTemplate);
        clause.setSortOrder(sortOrder);
        clause.setConditional(false);
        return clause;
    }

    private EmailClause conditionalParagraph(String bodyTemplate, int sortOrder, String conditionKey) {
        EmailClause clause = paragraph(bodyTemplate, sortOrder);
        clause.setConditional(true);
        clause.setConditionKey(conditionKey);
        return clause;
    }

    private EmailTemplate template(EmailClause... clauses) {
        EmailTemplate template = new EmailTemplate();
        template.setKind(EmailTemplateKind.APPLICATION_STATUS_CHANGED);
        template.setIsActive(true);
        template.setVersionNumber(1);
        List<EmailClause> list = new ArrayList<>(List.of(clauses));
        template.setClauses(list);
        return template;
    }

    @Test
    @DisplayName("merges every token and leaves no unresolved {{ in the rendered HTML")
    void mergesEveryToken() {
        EmailTemplate t = template(
                subject("Application update for {{jobTitle}}", 0, false, null),
                paragraph("Dear {{candidateName}}, thank you for applying for {{jobTitle}}.", 1));

        RenderedEmail result = renderer.render(t,
                Map.of("candidateName", "Thandiwe Khumalo", "jobTitle", "Senior Data Analyst"), null);

        assertEquals("Application update for Senior Data Analyst", result.subject());
        assertTrue(result.html().contains("Thandiwe Khumalo"));
        assertTrue(result.html().contains("Senior Data Analyst"));
        assertFalse(result.html().contains("{{"), "no unresolved token may survive to a sent email");
    }

    @Test
    @DisplayName("picks the subject clause whose conditionKey matches the render context")
    void picksMatchingSubject() {
        EmailTemplate t = template(
                subject("Application Status Update", 0, false, null),
                subject("Interview Scheduled", 1, true, "STATUS_INTERVIEW_SCHEDULED"),
                subject("Application Status Update: Rejected", 2, true, "STATUS_REJECTED"),
                paragraph("Body.", 3));

        assertEquals("Interview Scheduled",
                renderer.render(t, Map.of(), "STATUS_INTERVIEW_SCHEDULED").subject());
        assertEquals("Application Status Update: Rejected",
                renderer.render(t, Map.of(), "STATUS_REJECTED").subject());
    }

    @Test
    @DisplayName("falls back to the non-conditional subject when no conditional one matches the context")
    void fallsBackToDefaultSubject() {
        // Mirrors the real asymmetry in NotificationService today: REFERENCE_CHECK has its own
        // subject but shares the default body — the default subject clause is what covers every
        // context nobody wrote a dedicated clause for.
        EmailTemplate t = template(
                subject("Application Status Update", 0, false, null),
                subject("Interview Scheduled", 1, true, "STATUS_INTERVIEW_SCHEDULED"),
                paragraph("Body.", 2));

        assertEquals("Application Status Update",
                renderer.render(t, Map.of(), "STATUS_REFERENCE_CHECK").subject());
        assertEquals("Application Status Update",
                renderer.render(t, Map.of(), null).subject());
    }

    @Test
    @DisplayName("a conditional paragraph only renders when its conditionKey matches the context")
    void conditionalParagraphIsGated() {
        EmailTemplate t = template(
                subject("Subject", 0, false, null),
                paragraph("Always shown.", 1),
                conditionalParagraph("Only for rejected candidates.", 2, "STATUS_REJECTED"));

        RenderedEmail rejected = renderer.render(t, Map.of(), "STATUS_REJECTED");
        assertTrue(rejected.html().contains("Always shown."));
        assertTrue(rejected.html().contains("Only for rejected candidates."));

        RenderedEmail screening = renderer.render(t, Map.of(), "STATUS_SCREENING");
        assertTrue(screening.html().contains("Always shown."));
        assertFalse(screening.html().contains("Only for rejected candidates."),
                "a clause gated on a different status must not leak into an unrelated render");
    }

    @Test
    @DisplayName("HTML-escapes a merge field substituted into a rich-text paragraph body")
    void escapesFieldValuesInsideParagraphs() {
        EmailTemplate t = template(
                subject("Subject", 0, false, null),
                paragraph("<p>Dear {{candidateName}},</p>", 1));

        RenderedEmail result = renderer.render(t, Map.of("candidateName", "<script>alert(1)</script>"), null);

        assertFalse(result.html().contains("<script>"),
                "an unescaped candidate-supplied value inside rich-text markup is an HTML-injection hole");
        assertTrue(result.html().contains("&lt;script&gt;"));
    }

    @Test
    @DisplayName("renders a details box from its rows, merging each row's value")
    void rendersDetailsBox() {
        EmailClause details = new EmailClause();
        details.setClauseType(EmailClauseType.DETAILS_BOX);
        details.setSortOrder(1);
        details.setConditional(false);
        details.setRows(List.of(new EmailDetailRow("Date", "{{interviewDate}}")));

        EmailTemplate t = template(subject("Interview Scheduled", 0, false, null), details);

        RenderedEmail result = renderer.render(t, Map.of("interviewDate", "14 Jan 2027"), null);

        assertTrue(result.html().contains("Date"));
        assertTrue(result.html().contains("14 Jan 2027"));
    }

    @Test
    @DisplayName("renders a CTA button from its label and merged link")
    void rendersCtaButton() {
        EmailClause cta = new EmailClause();
        cta.setClauseType(EmailClauseType.CTA_BUTTON);
        cta.setSortOrder(1);
        cta.setConditional(false);
        cta.setBodyTemplate("Complete the reference form");
        cta.setLinkTemplate("{{baseUrl}}/reference-check/{{token}}");

        EmailTemplate t = template(subject("Reference request", 0, false, null), cta);

        RenderedEmail result = renderer.render(t,
                Map.of("baseUrl", "https://idc.shumelahire.co.za", "token", "abc123"), null);

        assertTrue(result.html().contains("Complete the reference form"));
        assertTrue(result.html().contains("https://idc.shumelahire.co.za/reference-check/abc123"));
    }

    @Test
    @DisplayName("derives a plain-text alternative from the rendered HTML")
    void derivesPlainText() {
        EmailTemplate t = template(
                subject("Subject", 0, false, null),
                paragraph("Dear {{candidateName}}, welcome.", 1));

        RenderedEmail result = renderer.render(t, Map.of("candidateName", "Thandiwe"), null);

        assertFalse(result.plainText().contains("<"), "the plain-text alternative must carry no markup");
        assertTrue(result.plainText().contains("Thandiwe"));
    }

    @Test
    @DisplayName("evaluate() reports exactly one matched subject and the reason every other clause was skipped")
    void evaluateReportsSubjectResolution() {
        EmailClause rejectedSubject = subject("Rejected", 1, true, "STATUS_REJECTED");
        EmailTemplate t = template(
                subject("Default", 0, false, null),
                rejectedSubject,
                paragraph("Always shown.", 2),
                conditionalParagraph("Only for interview.", 3, "STATUS_INTERVIEW_SCHEDULED"));

        List<ClauseEvaluation> evaluations = renderer.evaluate(t, "STATUS_REJECTED");

        long matchedSubjects = evaluations.stream().filter(e -> e.label().startsWith("SUBJECT") && e.matched()).count();
        assertEquals(1, matchedSubjects, "exactly one subject clause must be reported as matched");

        ClauseEvaluation defaultSubjectEval = evaluations.get(0);
        assertFalse(defaultSubjectEval.matched(), "the default subject did not win this render");

        ClauseEvaluation conditionalParagraphEval = evaluations.get(evaluations.size() - 1);
        assertFalse(conditionalParagraphEval.matched());
        assertTrue(conditionalParagraphEval.reason().contains("does not match"));
    }

    @Test
    @DisplayName("falls back to EmailTemplate.defaultFor when the tenant has no active revision")
    void fallsBackToDefaultWhenNoActiveRevisionExists() {
        when(repository.findActiveByKind(EmailTemplateKind.APPLICATION_SUBMITTED)).thenReturn(Optional.empty());

        // PR A3 added the real classpath default for this kind, so the fallback now succeeds with
        // real content rather than throwing — EmailTemplateDefaultsTest is what actually pins the
        // content of all 22 defaults; this just confirms the renderer reaches that fallback path
        // at all when the repository has nothing.
        RenderedEmail result = renderer.render(EmailTemplateKind.APPLICATION_SUBMITTED,
                Map.of("candidateName", "Thandiwe", "jobTitle", "Senior Data Analyst"), null);

        assertEquals("Application Submitted Successfully", result.subject());
        assertTrue(result.html().contains("Thandiwe"));
    }

    @Test
    @DisplayName("renders by kind from the repository's active revision when one exists")
    void rendersActiveRevisionFromRepository() {
        EmailTemplate active = template(subject("From the active revision", 0, false, null), paragraph("Body.", 1));
        when(repository.findActiveByKind(EmailTemplateKind.APPLICATION_STATUS_CHANGED)).thenReturn(Optional.of(active));

        RenderedEmail result = renderer.render(EmailTemplateKind.APPLICATION_STATUS_CHANGED, Map.of(), null);

        assertEquals("From the active revision", result.subject());
    }
}
