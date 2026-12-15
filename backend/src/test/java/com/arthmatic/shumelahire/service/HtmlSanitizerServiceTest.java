package com.arthmatic.shumelahire.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Mirrors the frontend's src/lib/richText.ts sanitizeHtmlForRender test cases so the two
 * allowlists are verified to actually agree, not just asserted to in a comment.
 */
class HtmlSanitizerServiceTest {

    private final HtmlSanitizerService sanitizer = new HtmlSanitizerService();

    @Test
    void stripsScriptTagsEntirely() {
        assertThat(sanitizer.sanitize("<p>Hello</p><script>alert(1)</script>")).isEqualTo("<p>Hello</p>");
    }

    @Test
    void stripsEventHandlerAttributes() {
        String result = sanitizer.sanitize("<img src=\"x\" onerror=\"alert(1)\" />");
        assertThat(result).doesNotContain("onerror");
        assertThat(result).doesNotContain("alert");
    }

    @Test
    void stripsDisallowedTagsButKeepsTextContent() {
        assertThat(sanitizer.sanitize("<iframe src=\"evil.com\"></iframe><p>Safe</p>")).isEqualTo("<p>Safe</p>");
    }

    @Test
    void passesAllowedFormattingTagsThrough() {
        String html = "<p>Para</p><strong>bold</strong><em>italic</em><ul><li>one</li></ul>";
        assertThat(sanitizer.sanitize(html)).isEqualTo(html);
    }

    @Test
    void passesHeadingsThroughForTheJobProfileFlatteningCase() {
        assertThat(sanitizer.sanitize("<h3>Section</h3><p>Body</p>")).isEqualTo("<h3>Section</h3><p>Body</p>");
    }

    @Test
    void returnsNullForNullInput() {
        assertThat(sanitizer.sanitize(null)).isNull();
    }
}
