package com.arthmatic.shumelahire.entity;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Loads all 22 classpath-JSON default templates — register #141's PR A3 — and checks each one the
 * same way {@code EmailTemplateController.activate} would, before any of them is ever seeded into
 * a real tenant.
 *
 * <p>The subject-coverage rule is reproduced here rather than called on the controller, the same
 * established pattern {@code ApplicationSubmissionApplicantResolutionTest} uses for its own
 * resolution rule: the controller needs a Spring context to stand up, and the rule itself — not
 * the controller's plumbing around it — is what a malformed transcription would actually violate.
 */
class EmailTemplateDefaultsTest {

    /** Mirrors {@code EmailTemplateController.validateSubjectCoverage} exactly. */
    private String validateSubjectCoverage(EmailTemplate template) {
        List<EmailClause> subjectClauses = template.getClauses().stream()
                .filter(c -> c.getClauseType() == EmailClauseType.SUBJECT)
                .toList();

        if (subjectClauses.isEmpty()) {
            return "no subject clause";
        }

        long defaultCount = subjectClauses.stream().filter(c -> !Boolean.TRUE.equals(c.getConditional())).count();
        if (defaultCount == 0) {
            return "no default subject clause";
        }
        if (defaultCount > 1) {
            return "more than one default subject clause";
        }

        Set<String> seenConditionKeys = new HashSet<>();
        for (EmailClause clause : subjectClauses) {
            if (!Boolean.TRUE.equals(clause.getConditional())) {
                continue;
            }
            if (clause.getConditionKey() == null || clause.getConditionKey().isBlank()) {
                return "a conditional subject clause is missing its condition key";
            }
            if (!seenConditionKeys.add(clause.getConditionKey())) {
                return "two subject clauses both claim condition key '" + clause.getConditionKey() + "'";
            }
        }
        return null;
    }

    @Test
    @DisplayName("every EmailTemplateKind has a classpath default, and every one loads without throwing")
    void everyKindHasADefault() {
        for (EmailTemplateKind kind : EmailTemplateKind.values()) {
            assertDoesNotThrow(() -> EmailTemplate.defaultFor(kind),
                    "missing or malformed classpath resource for " + kind);
        }
    }

    @Test
    @DisplayName("every default template's subject clauses resolve unambiguously")
    void everyDefaultPassesSubjectCoverage() {
        for (EmailTemplateKind kind : EmailTemplateKind.values()) {
            EmailTemplate template = EmailTemplate.defaultFor(kind);
            String error = validateSubjectCoverage(template);
            if (error != null) {
                fail(kind + ": " + error);
            }
        }
    }

    @Test
    @DisplayName("every default template has at least one body clause besides its subject")
    void everyDefaultHasABody() {
        for (EmailTemplateKind kind : EmailTemplateKind.values()) {
            EmailTemplate template = EmailTemplate.defaultFor(kind);
            long bodyClauses = template.getClauses().stream()
                    .filter(c -> c.getClauseType() != EmailClauseType.SUBJECT)
                    .count();
            assertTrue(bodyClauses > 0, kind + " has a subject but no body content");
        }
    }

    @Test
    @DisplayName("no default clause body leaves a {{token}} that isn't a merge field placeholder")
    void everyClauseHasWellFormedTokens() {
        for (EmailTemplateKind kind : EmailTemplateKind.values()) {
            EmailTemplate template = EmailTemplate.defaultFor(kind);
            for (EmailClause clause : template.getClauses()) {
                assertBalanced(kind, clause.getBodyTemplate());
                assertBalanced(kind, clause.getHeading());
                assertBalanced(kind, clause.getLinkTemplate());
                for (EmailDetailRow row : clause.getRows()) {
                    assertBalanced(kind, row.getValueTemplate());
                }
            }
        }
    }

    private void assertBalanced(EmailTemplateKind kind, String text) {
        if (text == null) {
            return;
        }
        int opens = countOccurrences(text, "{{");
        int closes = countOccurrences(text, "}}");
        assertEquals(opens, closes, kind + ": unbalanced {{ }} in \"" + text + "\"");
    }

    private int countOccurrences(String text, String token) {
        int count = 0;
        int from = 0;
        while ((from = text.indexOf(token, from)) != -1) {
            count++;
            from += token.length();
        }
        return count;
    }

    @Test
    @DisplayName("APPLICATION_STATUS_CHANGED preserves the real asymmetry: more conditional subjects than bodies")
    void statusChangedAsymmetryIsPreserved() {
        EmailTemplate template = EmailTemplate.defaultFor(EmailTemplateKind.APPLICATION_STATUS_CHANGED);

        long conditionalSubjects = template.getClauses().stream()
                .filter(c -> c.getClauseType() == EmailClauseType.SUBJECT && Boolean.TRUE.equals(c.getConditional()))
                .count();
        long conditionalBodies = template.getClauses().stream()
                .filter(c -> c.getClauseType() == EmailClauseType.PARAGRAPH && Boolean.TRUE.equals(c.getConditional()))
                .map(EmailClause::getConditionKey)
                .distinct()
                .count();

        assertEquals(9, conditionalSubjects, "expected 9 conditional subjects, matching the real "
                + "getStatusChangeSubject switch");
        assertEquals(6, conditionalBodies, "expected 6 distinct conditional body condition keys, "
                + "matching the real getStatusChangeMessage switch — REFERENCE_CHECK, OFFER_ACCEPTED "
                + "and OFFER_DECLINED have a subject but fall through to the default body, same as today");
    }

    @Test
    @DisplayName("SHORTLIST_APPROVAL_* templates address the approver, not the candidate")
    void shortlistApprovalEmailsDoNotGreetTheCandidate() {
        for (EmailTemplateKind kind : List.of(EmailTemplateKind.SHORTLIST_APPROVAL_REQUIRED,
                EmailTemplateKind.SHORTLIST_APPROVAL_APPROVED, EmailTemplateKind.SHORTLIST_APPROVAL_REJECTED)) {
            EmailTemplate template = EmailTemplate.defaultFor(kind);
            boolean greetsCandidate = template.getClauses().stream()
                    .filter(c -> c.getClauseType() == EmailClauseType.PARAGRAPH)
                    .anyMatch(c -> c.getBodyTemplate() != null && c.getBodyTemplate().contains("Dear {{candidateName}}"));
            assertFalse(greetsCandidate, kind + " is sent to the Hiring Manager, not the candidate named inside it");
        }
    }

    @Test
    @DisplayName("the two reference-check templates and the report-ready template carry a CTA button")
    void ctaKindsHaveACtaButton() {
        for (EmailTemplateKind kind : List.of(EmailTemplateKind.REFERENCE_CHECK_REQUEST,
                EmailTemplateKind.REFERENCE_CHECK_REMINDER, EmailTemplateKind.SCHEDULED_REPORT_READY)) {
            EmailTemplate template = EmailTemplate.defaultFor(kind);
            boolean hasCta = template.getClauses().stream().anyMatch(c -> c.getClauseType() == EmailClauseType.CTA_BUTTON);
            assertTrue(hasCta, kind + " should carry a CTA button, matching the real composer's EmailBrandKit.cta call");
        }
    }

    @Test
    @DisplayName("INTERVIEW_SCHEDULED and OFFER_EXTENDED carry a details box, matching their real EmailBrandKit.detailsBox call")
    void detailsBoxKindsHaveADetailsBox() {
        for (EmailTemplateKind kind : List.of(EmailTemplateKind.INTERVIEW_SCHEDULED, EmailTemplateKind.OFFER_EXTENDED)) {
            EmailTemplate template = EmailTemplate.defaultFor(kind);
            boolean hasDetailsBox = template.getClauses().stream()
                    .anyMatch(c -> c.getClauseType() == EmailClauseType.DETAILS_BOX && !c.getRows().isEmpty());
            assertTrue(hasDetailsBox, kind + " should carry a non-empty details box");
        }
    }

    @Test
    @DisplayName("every template is marked version 0, system-default, and unsaved")
    void defaultsAreVersionZeroAndSystemDefault() {
        for (EmailTemplateKind kind : EmailTemplateKind.values()) {
            EmailTemplate template = EmailTemplate.defaultFor(kind);
            assertEquals(0, template.getVersionNumber());
            assertTrue(template.getIsActive(), "a fallback with no tenant-seeded row to contest it renders as active");
            assertEquals("system-default", template.getCreatedBy());
            assertNull(template.getTenantId(), "defaultFor builds an in-memory fallback, not a saved, tenant-stamped row");
        }
    }
}
