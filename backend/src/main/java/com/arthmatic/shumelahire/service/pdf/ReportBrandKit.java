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
        return newPage(document, eyebrow, title, subtitle, false);
    }

    /**
     * Same brand header as {@link #newPage(PDDocument, String, String, String)}, on a landscape
     * page when {@code landscape} is true — the comparison matrix (candidates as columns) needs
     * the extra width portrait can't give it, unlike every other report's one-row-per-entity
     * table. {@link Header#pageWidth} tells the caller how much width it actually has to lay out.
     */
    public Header newPage(PDDocument document, String eyebrow, String title, String subtitle, boolean landscape) throws IOException {
        PDRectangle size = landscape ? new PDRectangle(PAGE_HEIGHT, PAGE_WIDTH) : PDRectangle.A4;
        float pageWidth = size.getWidth();
        float pageHeight = size.getHeight();

        PDPage page = new PDPage(size);
        document.addPage(page);
        PDPageContentStream cs = new PDPageContentStream(document, page);

        cs.setNonStrokingColor(TEAL);
        cs.addRect(0, pageHeight - ACCENT_BAR_HEIGHT, pageWidth, ACCENT_BAR_HEIGHT);
        cs.fill();

        float logoHeight = 20;
        float shumelaLogoWidth = logoHeight * ((float) shumelaHireLogo.getWidth() / shumelaHireLogo.getHeight());
        float logoTop = pageHeight - ACCENT_BAR_HEIGHT - 28;
        cs.drawImage(shumelaHireLogo, MARGIN, logoTop - logoHeight, shumelaLogoWidth, logoHeight);

        float clientLogoHeight = 26;
        float clientLogoWidth = clientLogoHeight * ((float) clientLogo.getWidth() / clientLogo.getHeight());
        cs.drawImage(clientLogo, pageWidth - MARGIN - clientLogoWidth, logoTop - clientLogoHeight + 3,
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
        cs.lineTo(pageWidth - MARGIN, y);
        cs.stroke();
        y -= 22;

        cs.setNonStrokingColor(BLACK);
        return new Header(cs, y, pageWidth);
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
        footer(cs, PAGE_WIDTH, popiaNotice, pageNumber, totalPages);
    }

    /** Same footer, for a page whose width isn't the portrait default — read {@code pageWidth}
     *  off the {@link Header} the matching {@link #newPage} call returned. */
    public void footer(PDPageContentStream cs, float pageWidth, String popiaNotice, int pageNumber, int totalPages) throws IOException {
        float y = 36;
        cs.setStrokingColor(GRAY_BORDER);
        cs.setLineWidth(0.5f);
        cs.moveTo(MARGIN, y + 14);
        cs.lineTo(pageWidth - MARGIN, y + 14);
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
        cs.newLineAtOffset(pageWidth - MARGIN - textWidth, y);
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

    /** The result of {@link #newPage}: the open content stream, the y to start body content at,
     *  and the page's actual width (portrait or landscape) for the caller's own layout math. */
    public static final class Header {
        public final PDPageContentStream contentStream;
        public final float y;
        public final float pageWidth;

        Header(PDPageContentStream contentStream, float y, float pageWidth) {
            this.contentStream = contentStream;
            this.y = y;
            this.pageWidth = pageWidth;
        }
    }
}
