package com.arthmatic.shumelahire.service.pdf;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/**
 * Shared ShumelaHire brand treatment for generated PDF reports.
 *
 * <p>Vacancy Summary, Shortlist Pack, Response Handling and the Demographics/EE report all had
 * real, DB-backed data but zero brand presence — plain Helvetica positioned by hand on a blank
 * page, next to a static "sample" PDF (served from {@code public/reports/}) that showed what a
 * properly branded version could look like but was never connected to real per-job data. This
 * class is the one place the fonts, logos, colours and the header/footer every report page shares
 * now live, so the next brand change is one file, not four copy-pasted blocks.
 *
 * <p>The client logo is hardcoded to IDC — ShumelaHire's only live, paying tenant at the time this
 * was written. A genuinely multi-tenant version would need a per-tenant logo on file; flagged
 * rather than built speculatively.
 */
public final class ReportBrandKit {

    public static final Color TEAL = new Color(0x05, 0x52, 0x7E);
    public static final Color GOLD = new Color(0xF1, 0xC5, 0x4B);
    public static final Color NAVY = new Color(0x03, 0x2E, 0x49);
    public static final Color GRAY = new Color(0x64, 0x74, 0x8B);
    public static final Color GRAY_LIGHT = new Color(0x94, 0xA3, 0xB8);
    public static final Color GRAY_BORDER = new Color(0xE2, 0xE8, 0xF0);
    public static final Color BLACK = Color.BLACK;

    private static final float PAGE_WIDTH = PDRectangle.A4.getWidth();
    private static final float PAGE_HEIGHT = PDRectangle.A4.getHeight();
    public static final float MARGIN = 50;
    private static final float ACCENT_BAR_HEIGHT = 6;

    public final PDFont regular;
    public final PDFont medium;
    public final PDFont semibold;
    public final PDFont bold;

    private final PDImageXObject shumelaHireLogo;
    private final PDImageXObject clientLogo;
    private final String preparedFor;

    public ReportBrandKit(PDDocument document, String preparedFor) throws IOException {
        this.regular = loadFont(document, "Manrope-Regular.ttf");
        this.medium = loadFont(document, "Manrope-Medium.ttf");
        this.semibold = loadFont(document, "Manrope-SemiBold.ttf");
        this.bold = loadFont(document, "Manrope-Bold.ttf");
        this.shumelaHireLogo = loadImage(document, "shumelahire-logo.png");
        this.clientLogo = loadImage(document, "idc-logo.png");
        this.preparedFor = preparedFor;
    }

    private static PDFont loadFont(PDDocument document, String filename) throws IOException {
        try (InputStream in = requireResource("/branding/fonts/" + filename)) {
            return PDType0Font.load(document, in);
        }
    }

    private static PDImageXObject loadImage(PDDocument document, String filename) throws IOException {
        try (InputStream in = requireResource("/branding/" + filename)) {
            return PDImageXObject.createFromByteArray(document, in.readAllBytes(), filename);
        }
    }

    private static InputStream requireResource(String path) {
        InputStream in = ReportBrandKit.class.getResourceAsStream(path);
        if (in == null) {
            throw new UncheckedIOException(new IOException("Missing branding resource on classpath: " + path));
        }
        return in;
    }

    /**
     * A new A4 page, added to the document, with the brand header already drawn: top accent bar,
     * ShumelaHire logo top-left, client logo top-right, eyebrow/title/subtitle, and a divider
     * rule. Returns the open content stream (caller owns it and must close it) and the y
     * coordinate body content should start at.
     */
    public Header newPage(PDDocument document, String eyebrow, String title, String subtitle) throws IOException {
        PDPage page = new PDPage(PDRectangle.A4);
        document.addPage(page);
        PDPageContentStream cs = new PDPageContentStream(document, page);

        cs.setNonStrokingColor(TEAL);
        cs.addRect(0, PAGE_HEIGHT - ACCENT_BAR_HEIGHT, PAGE_WIDTH, ACCENT_BAR_HEIGHT);
        cs.fill();

        float logoHeight = 20;
        float shumelaLogoWidth = logoHeight * ((float) shumelaHireLogo.getWidth() / shumelaHireLogo.getHeight());
        float logoTop = PAGE_HEIGHT - ACCENT_BAR_HEIGHT - 28;
        cs.drawImage(shumelaHireLogo, MARGIN, logoTop - logoHeight, shumelaLogoWidth, logoHeight);

        float clientLogoHeight = 26;
        float clientLogoWidth = clientLogoHeight * ((float) clientLogo.getWidth() / clientLogo.getHeight());
        cs.drawImage(clientLogo, PAGE_WIDTH - MARGIN - clientLogoWidth, logoTop - clientLogoHeight + 3,
                clientLogoWidth, clientLogoHeight);

        float y = logoTop - logoHeight - 22;

        if (eyebrow != null && !eyebrow.isBlank()) {
            cs.beginText();
            cs.setFont(semibold, 8.5f);
            cs.setNonStrokingColor(TEAL);
            cs.newLineAtOffset(MARGIN, y);
            cs.showText(eyebrow.toUpperCase());
            cs.endText();
            y -= 18;
        }

        cs.beginText();
        cs.setFont(bold, 17);
        cs.setNonStrokingColor(NAVY);
        cs.newLineAtOffset(MARGIN, y);
        cs.showText(title);
        cs.endText();
        y -= 20;

        if (subtitle != null && !subtitle.isBlank()) {
            cs.beginText();
            cs.setFont(regular, 10.5f);
            cs.setNonStrokingColor(GRAY);
            cs.newLineAtOffset(MARGIN, y);
            cs.showText(subtitle);
            cs.endText();
            y -= 18;
        }

        cs.setStrokingColor(GRAY_BORDER);
        cs.setLineWidth(0.75f);
        cs.moveTo(MARGIN, y);
        cs.lineTo(PAGE_WIDTH - MARGIN, y);
        cs.stroke();
        y -= 22;

        cs.setNonStrokingColor(BLACK);
        return new Header(cs, y);
    }

    /** Section heading in the brand accent colour — call before writing a body section. */
    public void sectionHeading(PDPageContentStream cs, String text, float y) throws IOException {
        cs.beginText();
        cs.setFont(semibold, 12.5f);
        cs.setNonStrokingColor(TEAL);
        cs.newLineAtOffset(MARGIN, y);
        cs.showText(text);
        cs.endText();
        cs.setNonStrokingColor(BLACK);
    }

    /** Footer every page shares: divider rule, small wordmark, confidentiality line, page number,
     *  and the POPIA notice — replacing the previous bare italic POPIA line with no brand mark. */
    public void footer(PDPageContentStream cs, String popiaNotice, int pageNumber, int totalPages) throws IOException {
        float y = 36;
        cs.setStrokingColor(GRAY_BORDER);
        cs.setLineWidth(0.5f);
        cs.moveTo(MARGIN, y + 14);
        cs.lineTo(PAGE_WIDTH - MARGIN, y + 14);
        cs.stroke();

        cs.beginText();
        cs.setFont(semibold, 7.5f);
        cs.setNonStrokingColor(NAVY);
        cs.newLineAtOffset(MARGIN, y);
        cs.showText("ShumelaHire");
        cs.endText();

        cs.beginText();
        cs.setFont(regular, 7.5f);
        cs.setNonStrokingColor(GRAY);
        cs.newLineAtOffset(MARGIN + 58, y);
        cs.showText("| Prepared for " + preparedFor + " | Confidential");
        cs.endText();

        String pageLabel = "Page " + pageNumber + " of " + totalPages;
        float textWidth = regular.getStringWidth(pageLabel) / 1000f * 7.5f;
        cs.beginText();
        cs.setFont(regular, 7.5f);
        cs.setNonStrokingColor(GRAY);
        cs.newLineAtOffset(PAGE_WIDTH - MARGIN - textWidth, y);
        cs.showText(pageLabel);
        cs.endText();

        cs.beginText();
        cs.setFont(regular, 6.5f);
        cs.setNonStrokingColor(GRAY_LIGHT);
        cs.newLineAtOffset(MARGIN, y - 11);
        cs.showText(popiaNotice);
        cs.endText();

        cs.setNonStrokingColor(BLACK);
    }

    /** The result of {@link #newPage}: the open content stream and the y to start body content at. */
    public static final class Header {
        public final PDPageContentStream contentStream;
        public final float y;

        Header(PDPageContentStream contentStream, float y) {
            this.contentStream = contentStream;
            this.y = y;
        }
    }
}
