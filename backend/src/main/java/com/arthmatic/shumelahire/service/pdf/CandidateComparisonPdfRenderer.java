package com.arthmatic.shumelahire.service.pdf;

import com.arthmatic.shumelahire.dto.CandidateComparisonResponse;
import com.arthmatic.shumelahire.dto.CandidateComparisonResponse.CandidateRow;
import com.arthmatic.shumelahire.dto.CandidateComparisonResponse.CategoryScore;
import com.arthmatic.shumelahire.service.scoring.RecommendationBand;
import com.arthmatic.shumelahire.service.scoring.RequisitionBand;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDFont;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A branded PDF export of the candidate comparison screen (register #115) — the real IDC "TA
 * Integrated Matrix" template's "Totals" sheet. Landscape, not the portrait every other {@link
 * ReportBrandKit} report uses: this table is a matrix (candidates as columns, not one row per
 * entity), and A4 portrait's ~495pt usable width can't fit more than two or three columns at a
 * legible size.
 *
 * <p>Unlike {@link InterviewsReportPdfRenderer}'s own pagination (rows overflow unpredictably,
 * since note text is variable-length), every page here has the exact same fixed vertical shape —
 * one row per metric, always the same nine metrics. Only the number of <em>candidates</em> varies,
 * bounded by how many columns fit across the page's width, so pagination here splits candidates
 * into fixed-size groups instead of budgeting row height — closer to {@code
 * VacancyReportService.generateShortlistPackPdf}'s "page count follows directly from the entity
 * count" trick than to this package's own row-overflow logic.
 *
 * <p>Deliberately carries only what {@link CandidateComparisonResponse} already has — the table
 * plus the preferred-candidate decision. The formal sign-off chain's status (register #122/#123)
 * is live state that would go stale the moment someone acts on it after downloading, so it's left
 * out rather than pulling in a second service for a snapshot that can't stay accurate.
 */
public final class CandidateComparisonPdfRenderer {

    private static final String POPIA_NOTICE =
            "This report contains personal information protected under POPIA. Handle and store accordingly.";
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH);

    private static final float LABEL_COLUMN_WIDTH = 140f;
    private static final float MIN_CANDIDATE_COLUMN_WIDTH = 110f;
    private static final float CANDIDATE_HEADER_ROW_HEIGHT = 32f;
    private static final float ROW_HEIGHT = 22f;
    private static final float OVERALL_ROW_HEIGHT = 32f;
    private static final float NOTE_LINE_HEIGHT = 13f;
    private static final float NOTE_MAX_WIDTH_FONT_SIZE = 8.5f;

    private enum RowKind { GENDER, RACE, DISABILITY, QUALIFICATIONS, EXPERIENCE, ASSESSMENTS, INTERVIEW, OVERALL, RECOMMENDATION }

    private record MetricRow(String label, RowKind kind) {}

    private static final List<MetricRow> METRIC_ROWS = List.of(
            new MetricRow("Gender", RowKind.GENDER),
            new MetricRow("Race", RowKind.RACE),
            new MetricRow("Disability status", RowKind.DISABILITY),
            new MetricRow("Qualifications", RowKind.QUALIFICATIONS),
            new MetricRow("Experience", RowKind.EXPERIENCE),
            new MetricRow("Assessments", RowKind.ASSESSMENTS),
            new MetricRow("Interview", RowKind.INTERVIEW),
            new MetricRow("Overall Score", RowKind.OVERALL),
            new MetricRow("Recommendation", RowKind.RECOMMENDATION)
    );

    private CandidateComparisonPdfRenderer() {}

    public static byte[] render(CandidateComparisonResponse response) throws IOException {
        try (PDDocument document = new PDDocument()) {
            ReportBrandKit brand = new ReportBrandKit(document, "IDC");
            List<CandidateRow> candidates = response.getCandidates() != null ? response.getCandidates() : List.of();

            String subtitle = bandLabel(response.getBand()) + " band weighting · "
                    + candidates.size() + " candidate" + (candidates.size() == 1 ? "" : "s");
            String title = response.getJobTitle() != null && !response.getJobTitle().isBlank()
                    ? response.getJobTitle() : "Requisition";

            ReportBrandKit.Header probe = brand.newPage(document, "Candidate comparison", title, subtitle, true);
            float usableWidth = probe.pageWidth - 2 * ReportBrandKit.MARGIN - LABEL_COLUMN_WIDTH;
            int candidatesPerPage = Math.max(1, (int) (usableWidth / MIN_CANDIDATE_COLUMN_WIDTH));
            float columnWidth = usableWidth / candidatesPerPage;
            int totalPages = candidates.isEmpty() ? 1
                    : (int) Math.ceil(candidates.size() / (double) candidatesPerPage);

            PDPageContentStream cs = probe.contentStream;
            float pageWidth = probe.pageWidth;
            float y = probe.y;

            if (response.isBandWeightingDefaulted()) {
                y = drawNote(cs, brand, pageWidth, y,
                        "This requisition has no occupational level on file, so category weighting defaulted to the Standard band.");
            }
            if (response.getPreferredApplicationId() != null) {
                y = drawPreferredNote(cs, brand, pageWidth, response, y);
            }

            int pageNumber = 1;
            if (candidates.isEmpty()) {
                cs.beginText();
                cs.setFont(brand.regular, 10);
                cs.newLineAtOffset(ReportBrandKit.MARGIN, y - 14);
                cs.showText("No candidates have been interviewed for this requisition yet.");
                cs.endText();
            } else {
                for (int start = 0; start < candidates.size(); start += candidatesPerPage) {
                    List<CandidateRow> pageCandidates =
                            candidates.subList(start, Math.min(start + candidatesPerPage, candidates.size()));
                    if (start > 0) {
                        brand.footer(cs, pageWidth, POPIA_NOTICE, pageNumber, totalPages);
                        cs.close();
                        pageNumber++;
                        ReportBrandKit.Header header = brand.newPage(document, "Candidate comparison", title, subtitle, true);
                        cs = header.contentStream;
                        pageWidth = header.pageWidth;
                        y = header.y;
                    }
                    drawTable(cs, brand, response, pageCandidates, y, columnWidth);
                }
            }

            brand.footer(cs, pageWidth, POPIA_NOTICE, pageNumber, totalPages);
            cs.close();

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    private static void drawTable(PDPageContentStream cs, ReportBrandKit brand, CandidateComparisonResponse response,
                                   List<CandidateRow> pageCandidates, float startY, float columnWidth) throws IOException {
        float y = startY;
        float firstColumnX = ReportBrandKit.MARGIN + LABEL_COLUMN_WIDTH;

        for (int i = 0; i < pageCandidates.size(); i++) {
            CandidateRow candidate = pageCandidates.get(i);
            float x = firstColumnX + i * columnWidth;
            String name = candidate.candidateName() != null && !candidate.candidateName().isBlank()
                    ? candidate.candidateName() : "Candidate";
            drawText(cs, brand.semibold, 9.5f, ReportBrandKit.NAVY, x, y, name, columnWidth - 8);
            if (candidate.preferred()) {
                drawText(cs, brand.semibold, 7f, ReportBrandKit.TEAL, x, y - 11, "PREFERRED", columnWidth - 8);
            }
        }
        y -= CANDIDATE_HEADER_ROW_HEIGHT - 8;

        cs.setStrokingColor(ReportBrandKit.GRAY_BORDER);
        cs.setLineWidth(0.5f);
        cs.moveTo(ReportBrandKit.MARGIN, y);
        cs.lineTo(firstColumnX + pageCandidates.size() * columnWidth, y);
        cs.stroke();
        y -= 12;

        for (MetricRow metric : METRIC_ROWS) {
            float rowHeight = metric.kind() == RowKind.OVERALL ? OVERALL_ROW_HEIGHT : ROW_HEIGHT;

            drawText(cs, brand.semibold, 8f, ReportBrandKit.GRAY, ReportBrandKit.MARGIN, y,
                    metric.label().toUpperCase(Locale.ENGLISH), LABEL_COLUMN_WIDTH - 4);
            String weightSuffix = weightSuffixFor(metric.kind(), response);
            if (weightSuffix != null) {
                drawText(cs, brand.regular, 7f, ReportBrandKit.GRAY_LIGHT, ReportBrandKit.MARGIN, y - 10,
                        weightSuffix, LABEL_COLUMN_WIDTH - 4);
            }

            for (int i = 0; i < pageCandidates.size(); i++) {
                float x = firstColumnX + i * columnWidth;
                drawCell(cs, brand, metric.kind(), pageCandidates.get(i), x, y, columnWidth - 8);
            }

            y -= rowHeight;
        }
        cs.setNonStrokingColor(ReportBrandKit.BLACK);
    }

    private static void drawCell(PDPageContentStream cs, ReportBrandKit brand, RowKind kind, CandidateRow candidate,
                                  float x, float y, float maxWidth) throws IOException {
        switch (kind) {
            case GENDER -> drawText(cs, brand.regular, 8.5f, ReportBrandKit.BLACK, x, y, demographic(candidate.gender()), maxWidth);
            case RACE -> drawText(cs, brand.regular, 8.5f, ReportBrandKit.BLACK, x, y, demographic(candidate.race()), maxWidth);
            case DISABILITY -> drawText(cs, brand.regular, 8.5f, ReportBrandKit.BLACK, x, y, demographic(candidate.disabilityStatus()), maxWidth);
            case QUALIFICATIONS -> drawCategory(cs, brand, candidate.qualifications(), x, y, maxWidth);
            case EXPERIENCE -> drawCategory(cs, brand, candidate.experience(), x, y, maxWidth);
            case ASSESSMENTS -> drawCategory(cs, brand, candidate.assessments(), x, y, maxWidth);
            case INTERVIEW -> drawCategory(cs, brand, candidate.interview(), x, y, maxWidth);
            case OVERALL -> drawOverall(cs, brand, candidate, x, y, maxWidth);
            case RECOMMENDATION -> drawRecommendation(cs, brand, candidate.recommendationBand(), x, y, maxWidth);
        }
    }

    /** The longest band label ("Recommended with Reservation") doesn't fit a single candidate
     *  column at the table's own body font size — found by actually rendering a sample and
     *  looking at it, not by text-extraction assertions alone, which can't catch a silent ellipsis
     *  truncation. Wrapped onto up to two lines instead, same discipline register #114's own build
     *  already established for exactly this kind of defect. */
    private static void drawRecommendation(PDPageContentStream cs, ReportBrandKit brand, RecommendationBand band,
                                            float x, float y, float maxWidth) throws IOException {
        String text = band != null ? band.getDisplayName() : "—";
        float fontSize = 7.5f;
        List<String> lines = wrapText(brand.regular, text, maxWidth, fontSize);
        float lineY = y;
        for (String line : lines) {
            cs.beginText();
            cs.setFont(brand.regular, fontSize);
            cs.setNonStrokingColor(ReportBrandKit.BLACK);
            cs.newLineAtOffset(x, lineY);
            cs.showText(line);
            cs.endText();
            lineY -= 9f;
        }
    }

    private static void drawCategory(PDPageContentStream cs, ReportBrandKit brand, CategoryScore score,
                                       float x, float y, float maxWidth) throws IOException {
        String text;
        if (score == null || !score.available()) {
            text = "—";
        } else if ("0-100".equals(score.rawScale())) {
            text = String.valueOf(Math.round(score.rawValue()));
        } else {
            text = String.format(Locale.ENGLISH, "%.1f / 5", score.rawValue());
        }
        drawText(cs, brand.regular, 8.5f, ReportBrandKit.BLACK, x, y, text, maxWidth);
    }

    private static void drawOverall(PDPageContentStream cs, ReportBrandKit brand, CandidateRow candidate,
                                      float x, float y, float maxWidth) throws IOException {
        String text = candidate.overallScorePercent() != null
                ? Math.round(candidate.overallScorePercent()) + "%" : "Not yet scorable";
        drawText(cs, brand.semibold, 9f, ReportBrandKit.NAVY, x, y, text, maxWidth);
        if (candidate.overallScorePercent() != null && candidate.scoredWeightFraction() < 1.0) {
            String note = "based on " + Math.round(candidate.scoredWeightFraction() * 100) + "% of model";
            drawText(cs, brand.regular, 6.5f, ReportBrandKit.GRAY, x, y - 11, note, maxWidth);
        }
    }

    private static String weightSuffixFor(RowKind kind, CandidateComparisonResponse response) {
        double weight = switch (kind) {
            case QUALIFICATIONS -> response.getQualificationsWeight();
            case EXPERIENCE -> response.getExperienceWeight();
            case ASSESSMENTS -> response.getAssessmentsWeight();
            case INTERVIEW -> response.getInterviewWeight();
            default -> -1;
        };
        return weight >= 0 ? Math.round(weight * 100) + "% weight" : null;
    }

    private static String demographic(String value) {
        return value != null && !value.isBlank() ? value : "Not captured";
    }

    private static String bandLabel(RequisitionBand band) {
        if (band == null) return "Standard";
        return switch (band) {
            case STANDARD -> "Standard";
            case MANAGEMENT -> "Management";
            case EXECUTIVE -> "Executive";
        };
    }

    private static String preferredCandidateName(CandidateComparisonResponse response) {
        if (response.getCandidates() == null) return "Candidate";
        return response.getCandidates().stream()
                .filter(c -> c.applicationId().equals(response.getPreferredApplicationId()))
                .map(CandidateRow::candidateName)
                .filter(n -> n != null && !n.isBlank())
                .findFirst()
                .orElse("Candidate");
    }

    private static float drawPreferredNote(PDPageContentStream cs, ReportBrandKit brand, float pageWidth,
                                            CandidateComparisonResponse response, float y) throws IOException {
        StringBuilder sb = new StringBuilder(preferredCandidateName(response)).append(" marked as preferred");
        if (response.getPreferredCandidateMarkedBy() != null && !response.getPreferredCandidateMarkedBy().isBlank()) {
            sb.append(" by ").append(response.getPreferredCandidateMarkedBy());
        }
        if (response.getPreferredCandidateMarkedAt() != null) {
            sb.append(" on ").append(response.getPreferredCandidateMarkedAt().toLocalDate().format(DATE_FMT));
        }
        if (response.getPreferredCandidateJustification() != null && !response.getPreferredCandidateJustification().isBlank()) {
            sb.append(": “").append(response.getPreferredCandidateJustification()).append("”");
        }
        return drawNote(cs, brand, pageWidth, y, sb.toString());
    }

    private static float drawNote(PDPageContentStream cs, ReportBrandKit brand, float pageWidth, float y, String text)
            throws IOException {
        float maxWidth = pageWidth - 2 * ReportBrandKit.MARGIN;
        List<String> lines = wrapText(brand.regular, text, maxWidth, NOTE_MAX_WIDTH_FONT_SIZE);
        for (String line : lines) {
            cs.beginText();
            cs.setFont(brand.regular, NOTE_MAX_WIDTH_FONT_SIZE);
            cs.setNonStrokingColor(ReportBrandKit.GRAY);
            cs.newLineAtOffset(ReportBrandKit.MARGIN, y);
            cs.showText(line);
            cs.endText();
            y -= NOTE_LINE_HEIGHT;
        }
        cs.setNonStrokingColor(ReportBrandKit.BLACK);
        return y - 6;
    }

    private static void drawText(PDPageContentStream cs, PDFont font, float fontSize, Color color,
                                  float x, float y, String text, float maxWidth) throws IOException {
        cs.beginText();
        cs.setFont(font, fontSize);
        cs.setNonStrokingColor(color);
        cs.newLineAtOffset(x, y);
        cs.showText(truncate(font, text, maxWidth, fontSize));
        cs.endText();
        cs.setNonStrokingColor(ReportBrandKit.BLACK);
    }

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
