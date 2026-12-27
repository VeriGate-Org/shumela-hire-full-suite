package com.arthmatic.shumelahire.service.email;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Shared ShumelaHire brand treatment for outbound email — register #127. The email counterpart
 * to {@code ReportBrandKit} (PDF reports): same real brand colours, same dual-logo header
 * (ShumelaHire + the client), same POPIA footer line — but built on inline CSS and real hosted
 * image URLs rather than an embedded PDF image, since email clients strip {@code <style>} blocks
 * inconsistently and — confirmed by actually sending a test round to a real inbox before this was
 * written — several clients (Outlook among them) simply never render a {@code data:} URI image
 * at all, only a real {@code https://} one.
 *
 * <p>Every email composed in this codebase used to be its own ad hoc string (plain text dumped
 * into an HTML body with no paragraph tags, in most of them), with no ShumelaHire branding
 * anywhere and no two bodies formatted quite the same way. This is the one place that now lives;
 * the next step is migrating {@code NotificationService}'s ~20 email bodies, then the other three
 * composer classes, onto it — not done in this change, which only builds the kit itself.
 *
 * <p>No Arthmatic mention anywhere, by design — every candidate/client-facing surface in this
 * product (the PDF reports, the UI itself) is ShumelaHire-only, and email stays consistent with
 * that.
 */
public final class EmailBrandKit {

    public static final String TEAL = "#05527E";
    public static final String TEAL_DEEP = "#032E49";
    public static final String GOLD = "#F1C54B";
    public static final String GRAY = "#64748B";
    public static final String GRAY_LIGHT = "#94A3B8";
    public static final String GRAY_BORDER = "#E2E8F0";
    public static final String CHARCOAL = "#1E293B";

    private static final String FONT_STACK = "'Segoe UI', Helvetica, Arial, sans-serif";

    private static final String SHUMELAHIRE_LOGO_PATH = "/shumelahire-logo.svg";

    /**
     * Hardcoded to IDC — ShumelaHire's only live, paying tenant at the time this was written.
     * The exact same deliberate, documented simplification {@code ReportBrandKit}'s own PDF
     * header already makes. A genuinely multi-tenant version would need a per-tenant client logo
     * on file; flagged rather than built speculatively.
     */
    private static final String CLIENT_LOGO_PATH = "/idc-logo.png";

    private static final String POPIA_NOTICE =
            "This email contains personal information protected under POPIA. Please handle and store it accordingly.";

    private static final Pattern TAG = Pattern.compile("<[^>]+>");
    private static final Pattern BLOCK_CLOSE = Pattern.compile("(?i)</(p|div|h[1-6])>");
    private static final Pattern BR = Pattern.compile("(?i)<br\\s*/?>");
    private static final Pattern WHITESPACE_RUN = Pattern.compile("[ \\t]+");
    private static final Pattern BLANK_LINE_RUN = Pattern.compile("\\n{3,}");

    /** The real asset host (e.g. {@code https://dev.shumelahire.co.za}), or null when unset —
     *  the same {@code APP_URL} property {@code ReferenceCheckService}/{@code ReportScheduleRunner}
     *  already read for building their own absolute links. Null degrades to a text wordmark rather
     *  than a broken image reference; it is not a second design the hosted logo competes with. */
    private final String assetBaseUrl;

    public EmailBrandKit(String appUrl) {
        this.assetBaseUrl = normalizeBaseUrl(appUrl);
    }

    private static String normalizeBaseUrl(String appUrl) {
        if (appUrl == null || appUrl.isBlank()) {
            return null;
        }
        String trimmed = appUrl.trim();
        return trimmed.endsWith("/") ? trimmed.substring(0, trimmed.length() - 1) : trimmed;
    }

    /**
     * Wraps {@code bodyHtml} (already-built content — see the helpers below) in the full branded
     * shell: accent bar, dual-logo header, eyebrow/title, the body, and the footer. {@code
     * eyebrow} and {@code title} are escaped automatically; {@code bodyHtml} is not, since it is
     * expected to already be real markup built from this class's own escaping helpers.
     */
    public String render(String eyebrow, String title, String bodyHtml) {
        StringBuilder html = new StringBuilder();
        html.append("<!doctype html><html><head><meta charset=\"utf-8\" />")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1.0\" />")
                .append("<title>").append(escape(title)).append("</title></head>")
                .append("<body style=\"margin:0; padding:0; background:#EEF2F6; font-family:").append(FONT_STACK).append(";\">")
                .append("<div style=\"max-width:600px; margin:0 auto; padding:32px 16px;\">")
                .append("<div style=\"background:#FFFFFF; border-radius:10px; overflow:hidden; border:1px solid ")
                .append(GRAY_BORDER).append(";\">")
                .append(accentBar())
                .append(logoHeader())
                .append("<div style=\"height:1px; background:").append(GRAY_BORDER).append("; margin:0 28px;\"></div>")
                .append("<div style=\"padding:28px 28px 8px;\">");

        if (eyebrow != null && !eyebrow.isBlank()) {
            html.append("<p style=\"font-size:11.5px; font-weight:700; letter-spacing:0.06em; text-transform:uppercase; color:")
                    .append(TEAL).append("; margin:0 0 8px;\">")
                    .append(escape(eyebrow.toUpperCase())).append("</p>");
        }
        html.append("<h2 style=\"font-size:21px; font-weight:700; color:").append(TEAL_DEEP).append("; margin:0 0 18px;\">")
                .append(escape(title)).append("</h2>")
                .append(bodyHtml)
                .append("</div>")
                .append(footer())
                .append("</div></div></body></html>");
        return html.toString();
    }

    private String accentBar() {
        return "<div style=\"height:6px; background:" + TEAL + "; line-height:6px; font-size:0;\">&nbsp;</div>";
    }

    private String logoHeader() {
        if (assetBaseUrl == null) {
            return "<div style=\"padding:22px 28px 18px;\">"
                    + "<span style=\"font-size:16px; font-weight:700; color:" + TEAL_DEEP + ";\">Shumela</span>"
                    + "<span style=\"font-size:16px; font-weight:700; color:" + GOLD + ";\">Hire</span>"
                    + "</div>";
        }
        String shumelaHireLogo = assetBaseUrl + SHUMELAHIRE_LOGO_PATH;
        String clientLogo = assetBaseUrl + CLIENT_LOGO_PATH;
        return "<div style=\"padding:22px 28px 18px; width:100%; overflow:hidden;\">"
                + "<div style=\"float:left;\"><img src=\"" + escapeAttribute(shumelaHireLogo) + "\" alt=\"ShumelaHire\" "
                + "height=\"26\" style=\"display:block; height:26px; border:0;\" /></div>"
                + "<div style=\"float:right;\"><img src=\"" + escapeAttribute(clientLogo) + "\" alt=\"IDC\" "
                + "height=\"34\" style=\"display:block; height:34px; border:0;\" /></div>"
                + "</div><div style=\"clear:both;\"></div>";
    }

    private String footer() {
        return "<div style=\"padding:18px 28px 24px; border-top:1px solid " + GRAY_BORDER + ";\">"
                + "<div style=\"font-size:12.5px; font-weight:700; color:" + TEAL_DEEP + ";\">Shumela"
                + "<span style=\"color:" + GOLD + ";\">Hire</span></div>"
                + "<div style=\"font-size:11.5px; color:" + GRAY + "; margin-top:4px;\">Prepared for IDC &middot; Confidential</div>"
                + "<div style=\"font-size:10.5px; color:" + GRAY_LIGHT + "; margin-top:10px; line-height:1.5;\">"
                + POPIA_NOTICE + "</div></div>";
    }

    // ---------------------------------------------------------------------
    // Content-building helpers. Static, and all except `raw` escape dynamic
    // text by default — a candidate-supplied name or job title is untrusted
    // input reaching an HTML body, the same consideration ApplicationService
    // and friends already apply to anything a candidate submits.
    // ---------------------------------------------------------------------

    /** A plain paragraph. {@code text} is escaped — use {@link #bold} for an emphasised span
     *  inside one, not raw HTML. */
    public static String paragraph(String text) {
        return "<p style=\"font-size:15px; line-height:1.65; color:" + CHARCOAL + "; margin:0 0 16px;\">"
                + escape(text) + "</p>";
    }

    /**
     * Converts an existing plain-text message — the {@code "Dear X,\n\n...\n\n..."} shape every
     * composer in {@code NotificationService} already builds — into real paragraph markup,
     * without rewriting a word of the actual copy. A blank line ({@code \n\n}) becomes a new
     * paragraph; a single {@code \n} inside one becomes a line break. Everything is escaped.
     *
     * <p>This is the generic migration path for a message nobody has rebuilt a bespoke layout
     * for yet (most of them) — a handful of composers construct their own richer body directly
     * via {@link #paragraph}/{@link #bold}/{@link #detailsBox} instead, where there was already
     * real, reviewed copy to build from.
     */
    public static String fromPlainText(String plainText) {
        if (plainText == null || plainText.isBlank()) {
            return "";
        }
        StringBuilder html = new StringBuilder();
        for (String para : plainText.split("\n\n")) {
            String trimmed = para.strip();
            if (trimmed.isEmpty()) {
                continue;
            }
            String escaped = escape(trimmed).replace("\n", "<br />");
            html.append("<p style=\"font-size:15px; line-height:1.65; color:").append(CHARCOAL)
                    .append("; margin:0 0 16px;\">").append(escaped).append("</p>");
        }
        return html.toString();
    }

    /** A bold inline span, for a role title or similar inside a {@link #paragraph}. Escapes
     *  {@code text} first — callers never hand-assemble {@code <strong>} themselves. */
    public static String bold(String text) {
        return "<strong>" + escape(text) + "</strong>";
    }

    /** Concatenates already-built fragments (plain escaped strings and/or {@link #bold} spans)
     *  into one paragraph, so a sentence can mix plain and emphasised text safely. */
    public static String paragraphOf(String... parts) {
        StringBuilder sb = new StringBuilder("<p style=\"font-size:15px; line-height:1.65; color:")
                .append(CHARCOAL).append("; margin:0 0 16px;\">");
        for (String part : parts) {
            sb.append(part);
        }
        return sb.append("</p>").toString();
    }

    /** The gold-accented key-facts box every mockup used (date/time, role, division, and so on).
     *  Preserves insertion order; both labels and values are escaped. */
    public static String detailsBox(Map<String, String> rows) {
        StringBuilder sb = new StringBuilder("<div style=\"background:#F8FAFC; border-left:3px solid ")
                .append(GOLD).append("; border-radius:6px; padding:16px 18px; margin:4px 0 22px;\">");
        for (Map.Entry<String, String> row : rows.entrySet()) {
            sb.append("<div style=\"font-size:14px; line-height:1.7;\">")
                    .append("<span style=\"font-weight:600; color:").append(GRAY).append("; display:inline-block; min-width:92px;\">")
                    .append(escape(row.getKey())).append("</span>")
                    .append("<span style=\"color:").append(CHARCOAL).append("; font-weight:600;\">")
                    .append(escape(row.getValue())).append("</span></div>");
        }
        return sb.append("</div>").toString();
    }

    /** Convenience over {@link #detailsBox(Map)} for the common case of a fixed row order —
     *  {@code Map} doesn't guarantee one, {@link LinkedHashMap} does, this keeps call sites from
     *  needing to know that. */
    public static Map<String, String> rows(String... labelValuePairs) {
        if (labelValuePairs.length % 2 != 0) {
            throw new IllegalArgumentException("rows() needs an even number of label/value arguments");
        }
        Map<String, String> rows = new LinkedHashMap<>();
        for (int i = 0; i < labelValuePairs.length; i += 2) {
            rows.put(labelValuePairs[i], labelValuePairs[i + 1]);
        }
        return rows;
    }

    /** A teal pill-style call-to-action link. {@code label} is escaped; {@code href} is escaped
     *  as an attribute value (not validated as a safe scheme — callers pass an internally-built
     *  URL, the same trust level {@code NotificationService}'s existing {@code actionUrl} already
     *  carries). */
    public static String cta(String label, String href) {
        return "<a href=\"" + escapeAttribute(href) + "\" style=\"display:inline-block; background:" + TEAL
                + "; color:#FFFFFF; font-weight:600; font-size:14px; text-decoration:none; padding:11px 24px; "
                + "border-radius:6px; margin:4px 0 26px;\">" + escape(label) + "</a>";
    }

    /** The one consistent sign-off every migrated email uses — replacing "HR Team" (unbranded)
     *  and the occasional unsigned "Kind regards" found in the current composers. */
    public static String signOff() {
        return "<p style=\"font-size:15px; line-height:1.65; color:" + CHARCOAL + "; margin:10px 0 26px;\">"
                + "Best regards,<br />The ShumelaHire Team</p>";
    }

    // ---------------------------------------------------------------------
    // Plain-text alternative. SesEmailService.sendEmail already sends both
    // an HTML and a text body on every email — this is a real block-aware
    // strip (blank line between paragraphs, <br> becomes a line break), not
    // the bare `stripHtml` used elsewhere in this codebase, which runs
    // against markup that was itself just a plain-text string, not real HTML.
    // ---------------------------------------------------------------------

    public static String toPlainText(String html) {
        String withBreaks = BR.matcher(html).replaceAll("\n");
        String withBlankLines = BLOCK_CLOSE.matcher(withBreaks).replaceAll("\n\n");
        String stripped = TAG.matcher(withBlankLines).replaceAll("");
        String unescaped = unescapeEntities(stripped);
        String collapsedSpaces = WHITESPACE_RUN.matcher(unescaped).replaceAll(" ");
        String collapsedBlankLines = BLANK_LINE_RUN.matcher(collapsedSpaces).replaceAll("\n\n");
        return collapsedBlankLines.strip();
    }

    private static String unescapeEntities(String text) {
        return text
                .replace("&middot;", "·")
                .replace("&ndash;", "–")
                .replace("&mdash;", "—")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&#39;", "'")
                .replace("&nbsp;", " ");
    }

    private static String escape(String text) {
        if (text == null) {
            return "";
        }
        return text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private static String escapeAttribute(String text) {
        return escape(text);
    }
}
