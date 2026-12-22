package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.ContractClause;
import com.arthmatic.shumelahire.entity.JobProfileVersion;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Minimal flowing-text writer for a numbered legal agreement — structurally copied from
 * {@code VerificationReportService}'s inner {@code Renderer} class (cursor/{@code ensure()}/
 * {@code wrap()}/footer-on-every-page), extended with what a contract needs beyond a verification
 * report: a cover/parties block, numbered-clause headings with sub-clause indentation, a
 * signature block, and an Annexure A section.
 *
 * <p>Deliberately plain Helvetica, no logo or letterhead — matching the HCBP pipeline's visual
 * polish (running header, vector logo, numbered table of contents) would mean reproducing a CSS
 * layout engine's output by hand in PDFBox's absolute-position drawing model. That's a real,
 * separately-scoped follow-on, not something this first pass assumes for free.
 */
public final class ContractPdfRenderer {

    private static final float PAGE_TOP = 780f;
    private static final float BODY_BOTTOM = 70f;
    private static final float MARGIN = 55f;

    private final PDDocument document;
    private PDPageContentStream cs;
    private float y;

    private final PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
    private final PDType1Font regular = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    private final PDType1Font italic = new PDType1Font(Standard14Fonts.FontName.HELVETICA_OBLIQUE);

    public ContractPdfRenderer(PDDocument document) throws IOException {
        this.document = document;
        newPage();
    }

    private void newPage() throws IOException {
        if (cs != null) cs.close();
        PDPage page = new PDPage(PDRectangle.A4);
        document.addPage(page);
        cs = new PDPageContentStream(document, page);
        y = PAGE_TOP;
    }

    /** Forces the next write onto a fresh page — used to separate distinct documents (letter, agreement). */
    public void startNewPage() throws IOException {
        newPage();
    }

    private void ensure(float needed) throws IOException {
        if (y - needed < BODY_BOTTOM) newPage();
    }

    private void write(PDType1Font font, float size, float indent, String text) throws IOException {
        cs.beginText();
        cs.setFont(font, size);
        cs.newLineAtOffset(MARGIN + indent, y);
        cs.showText(sanitise(text));
        cs.endText();
    }

    // ── Cover ────────────────────────────────────────

    public void coverTitle(String text) throws IOException {
        ensure(26);
        write(bold, 16, 0, text);
        y -= 10;
        ensure(16);
        write(regular, 10, 0, "between");
        y -= 16;
    }

    public void coverParty(String text) throws IOException {
        ensure(20);
        write(bold, 11, 0, text);
        y -= 18;
    }

    // ── Clauses ──────────────────────────────────────

    /** Numbered heading for one clause, indented one level per '.' in its clause number. */
    public void clauseHeading(ContractClause clause) throws IOException {
        y -= 10;
        ensure(22);
        float indent = clause.indentLevel() * 14f;
        write(bold, clause.indentLevel() == 0 ? 11.5f : 10.5f, indent,
                clause.getClauseNumber() + ".  " + clause.getHeading());
        y -= 18;
    }

    /** The clause's merged body text, word-wrapped and indented to match its heading. */
    public void clauseBody(ContractClause clause, String mergedText) throws IOException {
        float indent = clause.indentLevel() * 14f + 10f;
        for (String line : wrap(mergedText, 98)) {
            ensure(14);
            write(regular, 10, indent, line);
            y -= 14;
        }
    }

    public void sectionHeading(String text) throws IOException {
        y -= 8;
        ensure(20);
        write(bold, 13, 0, text);
        y -= 18;
    }

    public void paragraph(String text) throws IOException {
        for (String line : wrap(text, 100)) {
            ensure(14);
            write(regular, 10, 0, line);
            y -= 14;
        }
    }

    public void field(String label, String value) throws IOException {
        ensure(16);
        write(bold, 10, 0, label + ": ");
        float labelWidth;
        try {
            labelWidth = bold.getStringWidth(label + ": ") / 1000f * 10f;
        } catch (IOException e) {
            labelWidth = 0;
        }
        write(regular, 10, labelWidth, value);
        y -= 16;
    }

    public void gap(float amount) {
        y -= amount;
    }

    // ── Signature block ─────────────────────────────

    public void signatureBlock(String signatoryName, String signatoryTitle, String employeeName) throws IOException {
        ensure(140);
        write(regular, 10, 0, "SIGNED AT SANDTON ON ................................. IN THE YEAR 20.............");
        y -= 30;
        write(bold, 10, 0, "INDUSTRIAL DEVELOPMENT CORPORATION OF SOUTH AFRICA LIMITED");
        y -= 20;
        write(regular, 10, 0, "Signature: .......................................................     Date: .......................................");
        y -= 14;
        write(regular, 9, 0, signatoryName + ", " + signatoryTitle);
        y -= 34;
        write(bold, 10, 0, "EMPLOYEE");
        y -= 20;
        write(regular, 10, 0, "Signature: .......................................................     Date: .......................................");
        y -= 14;
        write(regular, 9, 0, employeeName);
        y -= 14;
    }

    // ── Annexure A ───────────────────────────────────

    public void annexureRoleProfile(JobProfileVersion version) throws IOException {
        newPage();
        write(bold, 15, 0, "ANNEXURE A — ROLE PROFILE");
        y -= 24;

        if (version == null) {
            write(italic, 10, 0, "Role profile to be attached separately.");
            y -= 14;
            return;
        }
        if (version.getDescription() != null && !version.getDescription().isBlank()) {
            sectionHeading("Role Description");
            paragraph(version.getDescription());
            gap(10);
        }
        if (version.getResponsibilities() != null && !version.getResponsibilities().isBlank()) {
            sectionHeading("Responsibilities");
            paragraph(version.getResponsibilities());
            gap(10);
        }
        if (version.getRequirements() != null && !version.getRequirements().isBlank()) {
            sectionHeading("Requirements");
            paragraph(version.getRequirements());
        }
    }

    // ── Finish ───────────────────────────────────────

    /** Page "X of Y" and the POPIA notice, stamped on every page once the document is complete. */
    public void finish(String popiaNotice) throws IOException {
        cs.close();
        cs = null;
        List<PDPage> pages = new ArrayList<>();
        document.getPages().forEach(pages::add);
        int total = pages.size();
        for (int i = 0; i < total; i++) {
            try (PDPageContentStream footer = new PDPageContentStream(
                    document, pages.get(i), PDPageContentStream.AppendMode.APPEND, true)) {
                String pageLabel = "Page " + (i + 1) + " of " + total;
                footer.beginText();
                footer.setFont(italic, 7);
                footer.newLineAtOffset(PDRectangle.A4.getWidth() - MARGIN - (pageLabel.length() * 3.3f), 40);
                footer.showText(pageLabel);
                footer.endText();

                footer.beginText();
                footer.setFont(italic, 7);
                footer.newLineAtOffset(MARGIN, 40);
                footer.showText(sanitise(popiaNotice));
                footer.endText();
            }
        }
    }

    // ── Shared helpers ───────────────────────────────

    /** The Standard 14 fonts use WinAnsi encoding; a character outside it makes showText throw. */
    private String sanitise(String text) {
        if (text == null) return "";
        return text.replaceAll("[^\\x20-\\x7E\\u00A0-\\u00FF\\u2022]", " ");
    }

    private List<String> wrap(String text, int width) {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isBlank()) return lines;
        StringBuilder line = new StringBuilder();
        for (String word : text.trim().split("\\s+")) {
            if (line.length() > 0 && line.length() + 1 + word.length() > width) {
                lines.add(line.toString());
                line.setLength(0);
            }
            if (line.length() > 0) line.append(' ');
            line.append(word);
        }
        if (line.length() > 0) lines.add(line.toString());
        return lines;
    }

    /** Merges {@code {{tokenName}}} placeholders in a clause's body template against a field map,
     *  leaving unresolved tokens visible rather than silently blank — a missing merge field should
     *  be an obvious review flag in the preview, not an invisible gap. */
    public static String merge(String bodyTemplate, Map<String, String> fields) {
        if (bodyTemplate == null) return "";
        String result = bodyTemplate;
        for (Map.Entry<String, String> entry : fields.entrySet()) {
            String value = entry.getValue() != null ? entry.getValue() : "";
            result = result.replace("{{" + entry.getKey() + "}}", value);
        }
        return result;
    }
}
