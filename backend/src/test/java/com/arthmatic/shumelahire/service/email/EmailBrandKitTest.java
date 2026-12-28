package com.arthmatic.shumelahire.service.email;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Register #127: the shared branded shell every outbound email will eventually be migrated onto
 * (not done in this change — this just builds and pins the kit itself). Grounded in a real test
 * round actually sent to an inbox before this was written: Outlook does not render a {@code
 * data:} URI image in an email body at all, only a real hosted {@code https://} one — confirmed
 * by sending both and comparing — which is why the logo header needs a configured asset host
 * rather than an embedded image the way {@code ReportBrandKit} uses for PDFs.
 */
class EmailBrandKitTest {

    @Test
    @DisplayName("renders a full branded document with the real eyebrow, title and body")
    void rendersBrandedDocument() {
        EmailBrandKit kit = new EmailBrandKit("https://dev.shumelahire.co.za");

        String html = kit.render("Interview scheduled", "Your second-round interview is confirmed",
                EmailBrandKit.paragraph("Dear Thandiwe,"));

        assertThat(html).contains("<!doctype html>");
        assertThat(html).contains("INTERVIEW SCHEDULED");
        assertThat(html).contains("Your second-round interview is confirmed");
        assertThat(html).contains("Dear Thandiwe,");
        assertThat(html).contains(EmailBrandKit.TEAL);
        assertThat(html).contains(EmailBrandKit.GOLD);
    }

    @Test
    @DisplayName("the logo header uses the real hosted asset URLs when APP_URL is configured")
    void logoHeaderUsesConfiguredHost() {
        EmailBrandKit kit = new EmailBrandKit("https://dev.shumelahire.co.za/");

        String html = kit.render("Eyebrow", "Title", EmailBrandKit.paragraph("Body"));

        assertThat(html).contains("src=\"https://dev.shumelahire.co.za/shumelahire-logo.svg\"");
        assertThat(html).contains("src=\"https://dev.shumelahire.co.za/idc-logo.png\"");
        // A trailing slash on APP_URL must not produce a doubled slash in the asset path.
        assertThat(html).doesNotContain("//shumelahire-logo.svg");
    }

    @Test
    @DisplayName("degrades to a text wordmark, not a broken image, when APP_URL is unset")
    void degradesGracefullyWhenAppUrlUnset() {
        EmailBrandKit kit = new EmailBrandKit(null);

        String html = kit.render("Eyebrow", "Title", EmailBrandKit.paragraph("Body"));

        assertThat(html).doesNotContain("<img");
        assertThat(html).contains("Shumela");
        assertThat(html).contains("Hire");
    }

    @Test
    @DisplayName("blank APP_URL degrades the same way as null")
    void degradesGracefullyWhenAppUrlBlank() {
        EmailBrandKit kit = new EmailBrandKit("   ");

        String html = kit.render("Eyebrow", "Title", EmailBrandKit.paragraph("Body"));

        assertThat(html).doesNotContain("<img");
    }

    @Test
    @DisplayName("never mentions Arthmatic anywhere in a rendered email")
    void neverMentionsArthmatic() {
        EmailBrandKit kit = new EmailBrandKit("https://dev.shumelahire.co.za");

        String html = kit.render("Eyebrow", "Title",
                EmailBrandKit.paragraph("Body") + EmailBrandKit.signOff());

        assertThat(html.toLowerCase()).doesNotContain("arthmatic");
    }

    @Test
    @DisplayName("the footer carries the ShumelaHire wordmark and the POPIA notice")
    void footerCarriesWordmarkAndPopiaNotice() {
        EmailBrandKit kit = new EmailBrandKit("https://dev.shumelahire.co.za");

        String html = kit.render("Eyebrow", "Title", EmailBrandKit.paragraph("Body"));

        assertThat(html).contains("Prepared for IDC");
        assertThat(html).contains("POPIA");
    }

    @Test
    @DisplayName("signOff() is the one consistent sign-off, not \"HR Team\"")
    void signOffIsConsistent() {
        String signOff = EmailBrandKit.signOff();

        assertThat(signOff).contains("The ShumelaHire Team");
        assertThat(signOff).doesNotContain("HR Team");
    }

    @Test
    @DisplayName("paragraph() escapes untrusted text — a candidate-supplied name can't inject markup")
    void paragraphEscapesUntrustedText() {
        String html = EmailBrandKit.paragraph("<script>alert(1)</script>");

        assertThat(html).doesNotContain("<script>");
        assertThat(html).contains("&lt;script&gt;");
    }

    @Test
    @DisplayName("bold() escapes its inner text the same way")
    void boldEscapesInnerText() {
        String html = EmailBrandKit.bold("<img src=x onerror=alert(1)>");

        assertThat(html).doesNotContain("<img");
        assertThat(html).contains("&lt;img");
    }

    @Test
    @DisplayName("paragraphOf() mixes plain and bold fragments into one sentence")
    void paragraphOfMixesFragments() {
        String html = EmailBrandKit.paragraphOf(
                "Your interview for ", EmailBrandKit.bold("Investment Analyst"), " is confirmed.");

        assertThat(html).contains("Your interview for <strong>Investment Analyst</strong> is confirmed.");
    }

    @Test
    @DisplayName("detailsBox() renders rows in insertion order and escapes both label and value")
    void detailsBoxRendersInOrderAndEscapes() {
        Map<String, String> rows = EmailBrandKit.rows(
                "Date", "15 January 2027",
                "Format", "<b>Video</b> call"
        );

        String html = EmailBrandKit.detailsBox(rows);

        int dateIndex = html.indexOf("Date");
        int formatIndex = html.indexOf("Format");
        assertThat(dateIndex).isLessThan(formatIndex);
        assertThat(html).contains("15 January 2027");
        assertThat(html).doesNotContain("<b>Video</b>");
        assertThat(html).contains("&lt;b&gt;Video&lt;/b&gt;");
    }

    @Test
    @DisplayName("rows() rejects an odd number of arguments")
    void rowsRejectsOddArguments() {
        assertThrows(IllegalArgumentException.class, () -> EmailBrandKit.rows("Date", "15 January 2027", "Format"));
    }

    @Test
    @DisplayName("cta() escapes the label and the href attribute")
    void ctaEscapesLabelAndHref() {
        String html = EmailBrandKit.cta("View \"your\" offer", "https://example.com/\" onmouseover=\"alert(1)");

        assertThat(html).contains("View &quot;your&quot; offer");
        assertThat(html).doesNotContain("onmouseover=\"alert(1)\"");
    }

    @Test
    @DisplayName("toPlainText() converts <br> to a line break and block ends to blank lines")
    void toPlainTextConvertsBreaksAndBlocks() {
        String html = "<p>Dear Thandiwe,</p><p>Line one<br />Line two</p>";

        String text = EmailBrandKit.toPlainText(html);

        assertThat(text).isEqualTo("Dear Thandiwe,\n\nLine one\nLine two");
    }

    @Test
    @DisplayName("toPlainText() unescapes common entities and strips remaining tags")
    void toPlainTextUnescapesEntities() {
        String html = "<p>Prepared for IDC &middot; Confidential &amp; &quot;final&quot;</p>";

        String text = EmailBrandKit.toPlainText(html);

        assertThat(text).isEqualTo("Prepared for IDC · Confidential & \"final\"");
    }

    @Test
    @DisplayName("fromPlainText() turns a blank line into a new paragraph and a single newline into a <br>")
    void fromPlainTextConvertsParagraphsAndBreaks() {
        String plain = "Dear Thandiwe,\n\nPosition: Investment Analyst\nDepartment: Corporate Finance\n\nBest regards,\nThe Team";

        String html = EmailBrandKit.fromPlainText(plain);

        assertThat(html).isEqualTo(
                "<p style=\"font-size:15px; line-height:1.65; color:#1E293B; margin:0 0 16px;\">Dear Thandiwe,</p>"
                        + "<p style=\"font-size:15px; line-height:1.65; color:#1E293B; margin:0 0 16px;\">Position: Investment Analyst<br />Department: Corporate Finance</p>"
                        + "<p style=\"font-size:15px; line-height:1.65; color:#1E293B; margin:0 0 16px;\">Best regards,<br />The Team</p>"
        );
    }

    @Test
    @DisplayName("fromPlainText() escapes untrusted content the same way every other helper does")
    void fromPlainTextEscapesUntrustedContent() {
        String html = EmailBrandKit.fromPlainText("Dear <script>alert(1)</script>,");

        assertThat(html).doesNotContain("<script>");
        assertThat(html).contains("&lt;script&gt;");
    }

    @Test
    @DisplayName("fromPlainText() of blank/null input is an empty string, not a stray paragraph")
    void fromPlainTextOfBlankInput() {
        assertThat(EmailBrandKit.fromPlainText(null)).isEmpty();
        assertThat(EmailBrandKit.fromPlainText("   ")).isEmpty();
    }

    @Test
    @DisplayName("toPlainText() of a full rendered email reads as real prose, not markup soup")
    void toPlainTextOfFullRenderIsReadable() {
        EmailBrandKit kit = new EmailBrandKit("https://dev.shumelahire.co.za");
        String html = kit.render("Interview scheduled", "Your interview is confirmed",
                EmailBrandKit.paragraph("Dear Thandiwe,")
                        + EmailBrandKit.detailsBox(EmailBrandKit.rows("Date", "15 January 2027"))
                        + EmailBrandKit.signOff());

        String text = EmailBrandKit.toPlainText(html);

        assertThat(text).doesNotContain("<");
        assertThat(text).doesNotContain(">");
        assertThat(text).contains("Your interview is confirmed");
        assertThat(text).contains("Dear Thandiwe,");
        assertThat(text).contains("Date");
        assertThat(text).contains("15 January 2027");
        assertThat(text).contains("The ShumelaHire Team");
    }
}
