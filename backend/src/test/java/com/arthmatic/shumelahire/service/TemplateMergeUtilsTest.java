package com.arthmatic.shumelahire.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The extraction target for {@code ContractPdfRenderer.merge} — see {@code
 * ContractPdfRendererTest.mergeResolvesTokens} for the test that pins the delegating method still
 * behaves identically after the extraction.
 */
class TemplateMergeUtilsTest {

    @Test
    @DisplayName("resolves every {{token}} present in the field map")
    void resolvesKnownTokens() {
        String merged = TemplateMergeUtils.merge(
                "Dear {{candidateName}}, your role is {{jobTitle}}.",
                Map.of("candidateName", "Thandiwe Khumalo", "jobTitle", "Senior Data Analyst"));

        assertEquals("Dear Thandiwe Khumalo, your role is Senior Data Analyst.", merged);
    }

    @Test
    @DisplayName("leaves a token with no matching map entry visible, not blank")
    void leavesUnknownTokenVisible() {
        String merged = TemplateMergeUtils.merge("Dear {{candidateName}}, see {{unknownToken}}.",
                Map.of("candidateName", "Thandiwe"));

        assertTrue(merged.contains("{{unknownToken}}"),
                "a missing merge field should be an obvious review flag, not an invisible gap");
        assertEquals("Dear Thandiwe, see {{unknownToken}}.", merged);
    }

    @Test
    @DisplayName("substitutes an empty string for a present key with a null value")
    void nullValueBecomesEmptyString() {
        Map<String, String> fields = new java.util.HashMap<>();
        fields.put("reason", null);

        String merged = TemplateMergeUtils.merge("Reason: {{reason}}", fields);

        assertEquals("Reason: ", merged);
    }

    @Test
    @DisplayName("a null template renders as an empty string")
    void nullTemplateIsEmpty() {
        assertEquals("", TemplateMergeUtils.merge(null, Map.of("x", "y")));
    }
}
