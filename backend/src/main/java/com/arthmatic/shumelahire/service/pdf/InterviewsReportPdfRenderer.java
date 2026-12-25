package com.arthmatic.shumelahire.service.pdf;

import com.arthmatic.shumelahire.entity.InterviewQuestionCategory;
import com.arthmatic.shumelahire.service.InterviewScoringService.SectionAverage;
import com.arthmatic.shumelahire.service.ReportingService.InterviewReportRow;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/**
 * Register #103: a branded, paginated PDF counterpart to {@code ReportingService}'s Interviews
 * CSV — same {@link InterviewReportRow} data, same {@link ReportBrandKit} every other ShumelaHire
 * report uses, but no table-drawing precedent existed anywhere in the codebase to build this on.
 * {@code VacancyReportService}'s reports are single-job narrative layouts; this is the first
 * genuinely tabular, many-row report.
 *
 * <p>A4 portrait leaves ~495pt of usable width — not enough to repeat every CSV column at a
 * readable size, so the two legacy skill columns (Technical/Communication/Cultural) and the three
 * structured category columns are deliberately consolidated into one "Scores" column here. The
 * CSV stays the complete, uncompressed data; this is the readable summary.
 */
public final class InterviewsReportPdfRenderer {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy HH:mm", Locale.ENGLISH);
    private static final String POPIA_NOTICE =
            "This report contains personal information protected under POPIA. Handle and store accordingly.";

    private static final float ROW_HEIGHT = 26f;
    private static final float HEADER_ROW_HEIGHT = 20f;
    private static final float BODY_BOTTOM = 70f;

    private record Column(String label, float x, float width) {}

    // x is relative to ReportBrandKit.MARGIN; widths sum to ~495pt, the A4 usable width.
    private static final List<Column> COLUMNS = List.of(
            new Column("Applicant", 0, 95),
            new Column("Job Title", 95, 90),
            new Column("Type", 185, 55),
            new Column("Date", 240, 75),
            new Column("Interviewer", 315, 85),
            new Column("Scores", 400, 60),
            new Column("Recommendation", 460, 85)
    );

    private InterviewsReportPdfRenderer() {}

    /** Bulk, date-range report — register #103. */
    public static byte[] render(List<InterviewReportRow> rows, LocalDateTime startDate, LocalDateTime endDate) throws IOException {
        String subtitle = "Scheduled " + startDate.toLocalDate() + " to " + endDate.toLocalDate()
                + " · " + rows.size() + " interview" + (rows.size() == 1 ? "" : "s");
        return render(rows, subtitle);
    }

    /** Single interview, from its own Application page — register #104. Same renderer, a
     *  candidate-focused subtitle instead of a date range, since "Scheduled X to X · 1 interview"
     *  reads oddly for a document that's already about one specific interview. */
    public static byte[] render(List<InterviewReportRow> rows, String subtitle) throws IOException {
        try (PDDocument document = new PDDocument()) {
            ReportBrandKit brand = new ReportBrandKit(document, "IDC");

            // Row height is fixed, so — the same trick VacancyReportService's Shortlist Pack
            // already uses for its own one-page-per-candidate layout — the total page count is
            // computable upfront from the row count, with no second render pass needed to learn
            // "Page X of Y" before it's drawn.
            ReportBrandKit.Header probeHeader = brand.newPage(document, "Recruitment Report", "Interviews Report", subtitle);
            float bodyTop = probeHeader.y - HEADER_ROW_HEIGHT;
            int rowsPerPage = Math.max(1, (int) ((bodyTop - BODY_BOTTOM) / ROW_HEIGHT));
            int totalPages = rows.isEmpty() ? 1 : (int) Math.ceil(rows.size() / (double) rowsPerPage);

            PDPageContentStream cs = probeHeader.contentStream;
            float y = drawColumnHeaders(cs, brand, probeHeader.y);
            int pageNumber = 1;
            int rowsOnCurrentPage = 0;

            if (rows.isEmpty()) {
                cs.beginText();
                cs.setFont(brand.regular, 10);
                cs.newLineAtOffset(ReportBrandKit.MARGIN, y - 14);
                cs.showText("No interviews were scheduled in this period.");
                cs.endText();
            }

            for (InterviewReportRow row : rows) {
                if (rowsOnCurrentPage >= rowsPerPage) {
                    brand.footer(cs, POPIA_NOTICE, pageNumber, totalPages);
                    cs.close();
                    pageNumber++;
                    ReportBrandKit.Header header = brand.newPage(document, "Recruitment Report", "Interviews Report", subtitle);
                    cs = header.contentStream;
                    y = drawColumnHeaders(cs, brand, header.y);
                    rowsOnCurrentPage = 0;
                }
                drawRow(cs, brand, row, y);
                y -= ROW_HEIGHT;
                rowsOnCurrentPage++;
            }

            brand.footer(cs, POPIA_NOTICE, pageNumber, totalPages);
            cs.close();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    private static float drawColumnHeaders(PDPageContentStream cs, ReportBrandKit brand, float y) throws IOException {
        for (Column column : COLUMNS) {
            cs.beginText();
            cs.setFont(brand.semibold, 7.5f);
            cs.setNonStrokingColor(ReportBrandKit.GRAY);
            cs.newLineAtOffset(ReportBrandKit.MARGIN + column.x(), y);
            cs.showText(column.label().toUpperCase(Locale.ENGLISH));
            cs.endText();
        }
        cs.setNonStrokingColor(ReportBrandKit.BLACK);
        float ruleY = y - 6;
        cs.setStrokingColor(ReportBrandKit.GRAY_BORDER);
        cs.setLineWidth(0.5f);
        cs.moveTo(ReportBrandKit.MARGIN, ruleY);
        cs.lineTo(ReportBrandKit.MARGIN + 495, ruleY);
        cs.stroke();
        return y - HEADER_ROW_HEIGHT;
    }

    private static void drawRow(PDPageContentStream cs, ReportBrandKit brand, InterviewReportRow row, float y) throws IOException {
        String scores = scoresLabel(row);
        String[] values = {
                row.applicantName,
                row.jobTitle,
                row.interviewType,
                row.scheduledDate != null ? row.scheduledDate.format(DATE_FMT) : "",
                row.interviewerName == null || row.interviewerName.isBlank() ? "—" : row.interviewerName,
                scores,
                row.recommendation,
        };
        for (int i = 0; i < COLUMNS.size(); i++) {
            Column column = COLUMNS.get(i);
            String text = truncate(brand.regular, values[i] != null ? values[i] : "", column.width() - 4, 7.5f);
            cs.beginText();
            cs.setFont(brand.regular, 7.5f);
            cs.newLineAtOffset(ReportBrandKit.MARGIN + column.x(), y);
            cs.showText(text);
            cs.endText();
        }
    }

    /** Legacy (Technical/Communication/Cultural, from InterviewFeedbackForm submissions) and
     *  structured (Technical/Behavioural/Motivational, register #90) scores are two different
     *  scoring regimes an interview is scored under one or the other of, never both — shown
     *  compactly rather than as six near-always-half-empty columns. */
    private static String scoresLabel(InterviewReportRow row) {
        StringBuilder sb = new StringBuilder();
        if (row.technicalScore != null || row.communicationScore != null || row.culturalScore != null) {
            sb.append("T").append(fmt(row.technicalScore))
              .append(" C").append(fmt(row.communicationScore))
              .append(" Cu").append(fmt(row.culturalScore));
        }
        SectionAverage technical = row.structuredScores.get(InterviewQuestionCategory.TECHNICAL);
        SectionAverage behavioural = row.structuredScores.get(InterviewQuestionCategory.BEHAVIOURAL);
        SectionAverage motivational = row.structuredScores.get(InterviewQuestionCategory.MOTIVATIONAL);
        if (technical != null || behavioural != null || motivational != null) {
            if (sb.length() > 0) sb.append(" / ");
            sb.append("T").append(fmt(technical)).append(" B").append(fmt(behavioural)).append(" M").append(fmt(motivational));
        }
        return sb.length() > 0 ? sb.toString() : "—";
    }

    private static String fmt(Double value) {
        return value != null ? String.format(Locale.ENGLISH, "%.1f", value) : "-";
    }

    private static String fmt(SectionAverage average) {
        return fmt(average != null ? average.average() : null);
    }

    private static String truncate(PDFont font, String text, float maxWidth, float fontSize) throws IOException {
        if (font.getStringWidth(text) / 1000f * fontSize <= maxWidth) return text;
        String ellipsis = "…";
        StringBuilder sb = new StringBuilder();
        for (char c : text.toCharArray()) {
            String candidate = sb.toString() + c + ellipsis;
            if (font.getStringWidth(candidate) / 1000f * fontSize > maxWidth) break;
            sb.append(c);
        }
        return sb + ellipsis;
    }
}
