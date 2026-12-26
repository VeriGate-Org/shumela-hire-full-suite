package com.arthmatic.shumelahire.service.pdf;

import com.arthmatic.shumelahire.entity.InterviewQuestionCategory;
import com.arthmatic.shumelahire.service.InterviewScoringService.SectionAverage;
import com.arthmatic.shumelahire.service.ReportingService.InterviewReportRow;
import com.arthmatic.shumelahire.service.ReportingService.QuestionScoreDetail;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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

    // Register #114: the per-question detail section on the single-interview PDF.
    private static final float DETAIL_GAP_BEFORE_SECTION = 16f;
    private static final float DETAIL_SECTION_HEADING_RESERVE = 20f;
    private static final float DETAIL_TEXT_WIDTH = 495f;
    private static final float DETAIL_NOTE_INDENT = 10f;

    // Register #118: the single-interview summary as a vertical field list instead of the bulk
    // table's one-row layout — see SUMMARY_FIELD_COUNT's own note.
    private static final float SUMMARY_FIELD_HEIGHT = 16f;
    private static final float SUMMARY_LABEL_WIDTH = 100f;
    private static final int SUMMARY_FIELD_COUNT = 5;
    private static final float SUMMARY_HEIGHT = SUMMARY_FIELD_HEIGHT * SUMMARY_FIELD_COUNT;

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

    /**
     * Single interview, with its own per-question write-ups and scores below the summary row —
     * register #114. The bulk table's fixed row height can't hold this (a panel of 2-3 scoring 13
     * questions each is 26-39+ variable-length rows per interview, since notes are free text), but
     * this document is already scoped to one interview, so there's no shape conflict: grouped by
     * panelist, then category, then question, right under the one summary row {@link
     * #render(List, String)} alone would have shown.
     *
     * <p>Page count can still be computed upfront, the same trick the bulk table uses, just with
     * one more step: {@code buildDetailLines} wraps every question/note into fixed-height lines
     * using font metrics alone (no page needed to measure text width), so {@code countDetailPages}
     * can walk that same list once to find how many pages it needs, before a single real page is
     * drawn — not a second render pass, just a dry layout pass over already-wrapped lines.
     *
     * <p>Register #118: the summary above Per-Question Detail is its own vertical field list
     * ({@link #drawSummaryFields}), not the bulk table's one compressed row — "Interviewer" and
     * "Scores" are dropped entirely here, since Per-Question Detail right below already names
     * every real panelist and shows every raw score; a document about exactly one interview has no
     * need for either a fixed-width column or a field that can only show one of several panelists.
     */
    public static byte[] renderSingleInterviewWithDetail(InterviewReportRow row, String subtitle,
                                                          List<QuestionScoreDetail> questionScores) throws IOException {
        try (PDDocument document = new PDDocument()) {
            ReportBrandKit brand = new ReportBrandKit(document, "IDC");
            List<List<DetailLine>> blocks = buildDetailBlocks(questionScores, brand);

            ReportBrandKit.Header probeHeader = brand.newPage(document, "Recruitment Report", "Interviews Report", subtitle);
            float page1DetailStartY = probeHeader.y - SUMMARY_HEIGHT
                    - DETAIL_GAP_BEFORE_SECTION - DETAIL_SECTION_HEADING_RESERVE;
            float continuationDetailStartY = probeHeader.y - DETAIL_SECTION_HEADING_RESERVE;
            int totalPages = blocks.isEmpty() ? 1
                    : countDetailPages(blocks, page1DetailStartY, continuationDetailStartY, BODY_BOTTOM);

            PDPageContentStream cs = probeHeader.contentStream;
            float y = drawSummaryFields(cs, brand, row, probeHeader.y);

            int pageNumber = 1;
            if (!blocks.isEmpty()) {
                y -= DETAIL_GAP_BEFORE_SECTION;
                brand.sectionHeading(cs, "Per-Question Detail", y);
                y -= DETAIL_SECTION_HEADING_RESERVE;
                boolean freshPage = true;

                for (List<DetailLine> block : blocks) {
                    float blockHeight = blockHeight(block);
                    // freshPage guards against looping forever on a single block taller than a
                    // whole page's available height (an implausibly long note) — it draws anyway,
                    // overflowing the footer, rather than opening page after page for the same
                    // block that will never fit.
                    if (!freshPage && y - blockHeight < BODY_BOTTOM) {
                        brand.footer(cs, POPIA_NOTICE, pageNumber, totalPages);
                        cs.close();
                        pageNumber++;
                        ReportBrandKit.Header header = brand.newPage(document, "Recruitment Report", "Interviews Report", subtitle);
                        cs = header.contentStream;
                        y = header.y;
                        brand.sectionHeading(cs, "Per-Question Detail (continued)", y);
                        y -= DETAIL_SECTION_HEADING_RESERVE;
                        freshPage = true;
                    }
                    for (DetailLine line : block) {
                        y -= line.gapBefore();
                        drawDetailLine(cs, line, y);
                        y -= line.lineHeight();
                    }
                    freshPage = false;
                }
            }

            brand.footer(cs, POPIA_NOTICE, pageNumber, totalPages);
            cs.close();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    /** One line of already-wrapped, already-measured text for the detail section — built once by
     *  {@link #buildDetailBlocks} and walked twice: once by {@link #countDetailPages} to find the
     *  page count, once for real to draw it, so the two can never disagree with each other. */
    private record DetailLine(String text, PDFont font, float fontSize, Color color, float lineHeight,
                               float gapBefore, float indent, String trailingScore) {}

    /**
     * One question — its lines, score and note — stays together as a single block that a page
     * break can never land inside. A panelist or category heading that just started is folded
     * into the same block as the question right after it, so a heading can never end up alone at
     * the bottom of a page with its content orphaned onto the next one — the exact defect a first
     * version of this (one flat list, breaking wherever a page happened to run out) produced: a
     * question's own note landed on the following page with no question above it to explain it.
     */
    private static List<List<DetailLine>> buildDetailBlocks(List<QuestionScoreDetail> scores, ReportBrandKit brand) throws IOException {
        List<List<DetailLine>> blocks = new ArrayList<>();
        if (scores.isEmpty()) return blocks;

        // Grouped by panelist first — a reader wants "what did each person actually say", not
        // every panelist's take on one question interleaved together.
        Map<String, List<QuestionScoreDetail>> byPanelist = new LinkedHashMap<>();
        for (QuestionScoreDetail s : scores) {
            byPanelist.computeIfAbsent(s.panelistName, k -> new ArrayList<>()).add(s);
        }

        boolean firstPanelist = true;
        for (Map.Entry<String, List<QuestionScoreDetail>> panelistEntry : byPanelist.entrySet()) {
            List<DetailLine> leadingLines = new ArrayList<>();
            leadingLines.add(new DetailLine(panelistEntry.getKey(), brand.semibold, 10.5f, ReportBrandKit.TEAL, 14f,
                    firstPanelist ? 0f : 18f, 0f, null));
            firstPanelist = false;

            Map<InterviewQuestionCategory, List<QuestionScoreDetail>> byCategory = new EnumMap<>(InterviewQuestionCategory.class);
            for (QuestionScoreDetail s : panelistEntry.getValue()) {
                byCategory.computeIfAbsent(s.category, k -> new ArrayList<>()).add(s);
            }

            boolean firstCategory = true;
            for (InterviewQuestionCategory category : InterviewQuestionCategory.values()) {
                List<QuestionScoreDetail> inCategory = byCategory.get(category);
                if (inCategory == null || inCategory.isEmpty()) continue;

                leadingLines.add(new DetailLine(categoryLabel(category), brand.semibold, 8f, ReportBrandKit.GRAY, 12f,
                        firstCategory ? 6f : 12f, 0f, null));
                firstCategory = false;

                for (QuestionScoreDetail s : inCategory) {
                    List<DetailLine> block = new ArrayList<>(leadingLines);
                    leadingLines = new ArrayList<>(); // only the first question after a heading carries it

                    List<String> questionLines = wrapText(brand.medium, s.questionText != null ? s.questionText : "",
                            DETAIL_TEXT_WIDTH, 8.5f);
                    String scoreLabel = s.score != null ? s.score + " / 5" : "— / 5";
                    for (int i = 0; i < questionLines.size(); i++) {
                        block.add(new DetailLine(questionLines.get(i), brand.medium, 8.5f, ReportBrandKit.BLACK, 12f,
                                i == 0 ? 7f : 0f, 0f, i == 0 ? scoreLabel : null));
                    }
                    if (s.note != null && !s.note.isBlank()) {
                        List<String> noteLines = wrapText(brand.regular, s.note, DETAIL_TEXT_WIDTH - DETAIL_NOTE_INDENT, 7.5f);
                        for (String noteLine : noteLines) {
                            block.add(new DetailLine(noteLine, brand.regular, 7.5f, ReportBrandKit.GRAY, 10.5f,
                                    2f, DETAIL_NOTE_INDENT, null));
                        }
                    }
                    blocks.add(block);
                }
            }
        }
        return blocks;
    }

    private static float blockHeight(List<DetailLine> block) {
        float height = 0f;
        for (DetailLine line : block) {
            height += line.gapBefore() + line.lineHeight();
        }
        return height;
    }

    /** Mirrors the real draw loop's own page-break decision exactly — same starting y constants,
     *  same branch condition (block-at-a-time, with the same fresh-page guard), same list — so
     *  the count it returns can never drift from what the draw loop actually does with the same
     *  input. */
    private static int countDetailPages(List<List<DetailLine>> blocks, float page1StartY, float continuationStartY, float bodyBottom) {
        float y = page1StartY;
        int pages = 1;
        boolean freshPage = true;
        for (List<DetailLine> block : blocks) {
            float needed = blockHeight(block);
            if (!freshPage && y - needed < bodyBottom) {
                pages++;
                y = continuationStartY;
                freshPage = true;
            }
            y -= needed;
            freshPage = false;
        }
        return pages;
    }

    private static void drawDetailLine(PDPageContentStream cs, DetailLine line, float y) throws IOException {
        cs.beginText();
        cs.setFont(line.font(), line.fontSize());
        cs.setNonStrokingColor(line.color());
        cs.newLineAtOffset(ReportBrandKit.MARGIN + line.indent(), y);
        cs.showText(line.text());
        cs.endText();

        if (line.trailingScore() != null) {
            float width = line.font().getStringWidth(line.trailingScore()) / 1000f * line.fontSize();
            cs.beginText();
            cs.setFont(line.font(), line.fontSize());
            cs.setNonStrokingColor(ReportBrandKit.TEAL);
            cs.newLineAtOffset(ReportBrandKit.MARGIN + DETAIL_TEXT_WIDTH - width, y);
            cs.showText(line.trailingScore());
            cs.endText();
        }
        cs.setNonStrokingColor(ReportBrandKit.BLACK);
    }

    private static String categoryLabel(InterviewQuestionCategory category) {
        return switch (category) {
            case TECHNICAL -> "Technical";
            case BEHAVIOURAL -> "Behavioural";
            case MOTIVATIONAL -> "Motivational Fit";
        };
    }

    /** Word-wraps on whitespace, breaking a line only once the next word would overflow
     *  {@code maxWidth} — unlike {@link #truncate}, nothing is ever cut short, since a note is the
     *  one thing in this report the reader actually came for. */
    private static List<String> wrapText(PDFont font, String text, float maxWidth, float fontSize) throws IOException {
        List<String> lines = new ArrayList<>();
        if (text == null || text.isBlank()) return lines;
        StringBuilder current = new StringBuilder();
        for (String word : text.trim().split("\\s+")) {
            String candidate = current.length() == 0 ? word : current + " " + word;
            if (current.length() > 0 && font.getStringWidth(candidate) / 1000f * fontSize > maxWidth) {
                lines.add(current.toString());
                current = new StringBuilder(word);
            } else {
                current = new StringBuilder(candidate);
            }
        }
        if (current.length() > 0) lines.add(current.toString());
        return lines;
    }

    /** Register #118: Applicant/Job Title/Type/Date/Recommendation, one per line — label in the
     *  same uppercase gray semibold the bulk table's column headers use, value beside it in black.
     *  Keep {@link #SUMMARY_FIELD_COUNT} in sync with the number of fields drawn here; it drives
     *  {@link #SUMMARY_HEIGHT}, which the page-count pre-calculation depends on. */
    private static float drawSummaryFields(PDPageContentStream cs, ReportBrandKit brand, InterviewReportRow row, float y) throws IOException {
        String[][] fields = {
                {"Applicant", row.applicantName == null || row.applicantName.isBlank() ? "—" : row.applicantName},
                {"Job Title", row.jobTitle == null || row.jobTitle.isBlank() ? "—" : row.jobTitle},
                {"Type", row.interviewType == null || row.interviewType.isBlank() ? "—" : row.interviewType},
                {"Date", row.scheduledDate != null ? row.scheduledDate.format(DATE_FMT) : "—"},
                {"Recommendation", row.recommendation == null || row.recommendation.isBlank() ? "—" : row.recommendation},
        };
        for (String[] field : fields) {
            cs.beginText();
            cs.setFont(brand.semibold, 7.5f);
            cs.setNonStrokingColor(ReportBrandKit.GRAY);
            cs.newLineAtOffset(ReportBrandKit.MARGIN, y);
            cs.showText(field[0].toUpperCase(Locale.ENGLISH));
            cs.endText();

            cs.beginText();
            cs.setFont(brand.regular, 10f);
            cs.setNonStrokingColor(ReportBrandKit.BLACK);
            cs.newLineAtOffset(ReportBrandKit.MARGIN + SUMMARY_LABEL_WIDTH, y);
            cs.showText(field[1]);
            cs.endText();

            y -= SUMMARY_FIELD_HEIGHT;
        }
        return y;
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
                row.applicantName == null || row.applicantName.isBlank() ? "—" : row.applicantName,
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
