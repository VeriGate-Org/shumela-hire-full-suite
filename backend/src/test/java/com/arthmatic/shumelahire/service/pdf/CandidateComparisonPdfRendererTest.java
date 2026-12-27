package com.arthmatic.shumelahire.service.pdf;

import com.arthmatic.shumelahire.dto.CandidateComparisonResponse;
import com.arthmatic.shumelahire.dto.CandidateComparisonResponse.CandidateRow;
import com.arthmatic.shumelahire.dto.CandidateComparisonResponse.CategoryScore;
import com.arthmatic.shumelahire.service.scoring.RecommendationBand;
import com.arthmatic.shumelahire.service.scoring.RequisitionBand;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Register #124 (planned): the landscape PDF export of the candidate comparison screen (register
 * #115). Pins that the table's real data actually renders, and that the upfront page-count
 * computation matches what the renderer actually draws once candidates overflow one page's width
 * — the same self-consistency discipline {@code InterviewsReportPdfRenderer}'s own pagination
 * already relies on.
 */
class CandidateComparisonPdfRendererTest {

    private CategoryScore available(double rawValue, String scale, double weight) {
        return new CategoryScore(rawValue, scale, weight, true, null);
    }

    private CategoryScore unavailable(double weight) {
        return new CategoryScore(null, "0-100", weight, false, "No shortlist score yet");
    }

    private CandidateRow candidate(String id, String name, boolean preferred, double overallScorePercent,
                                    RecommendationBand band, double scoredWeightFraction) {
        return new CandidateRow(id, name, "Female", "African", "None",
                available(80, "0-100", 0.10), available(60, "0-100", 0.25),
                available(4, "1-5", 0.20), available(4, "1-5", 0.45),
                overallScorePercent, band, scoredWeightFraction, preferred);
    }

    private CandidateComparisonResponse baseResponse(List<CandidateRow> candidates) {
        CandidateComparisonResponse response = new CandidateComparisonResponse();
        response.setRequisitionId("req-1");
        response.setJobTitle("Investment Analyst");
        response.setBand(RequisitionBand.STANDARD);
        response.setQualificationsWeight(0.10);
        response.setExperienceWeight(0.25);
        response.setAssessmentsWeight(0.20);
        response.setInterviewWeight(0.45);
        response.setBandWeightingDefaulted(false);
        response.setCandidates(candidates);
        return response;
    }

    private String textOf(byte[] pdf) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    private int pageCountOf(byte[] pdf) throws Exception {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return document.getNumberOfPages();
        }
    }

    @Test
    @DisplayName("renders candidate names, weight percentages, Overall Score and Recommendation")
    void rendersCoreTableData() throws Exception {
        CandidateComparisonResponse response = baseResponse(List.of(
                candidate("app-1", "Thandiwe Mokoena", false, 75.0, RecommendationBand.RECOMMENDED, 1.0)
        ));

        String text = textOf(CandidateComparisonPdfRenderer.render(response));

        assertThat(text).contains("Thandiwe Mokoena");
        assertThat(text).contains("10% weight");
        assertThat(text).contains("25% weight");
        assertThat(text).contains("20% weight");
        assertThat(text).contains("45% weight");
        assertThat(text).contains("75%");
        assertThat(text).contains("Recommended");
    }

    @Test
    @DisplayName("renders the preferred-candidate decision line with name, marker and justification")
    void rendersPreferredCandidateLine() throws Exception {
        CandidateComparisonResponse response = baseResponse(List.of(
                candidate("app-1", "Thandiwe Mokoena", true, 75.0, RecommendationBand.RECOMMENDED, 1.0)
        ));
        response.setPreferredApplicationId("app-1");
        response.setPreferredCandidateJustification("Strongest technical interview");
        response.setPreferredCandidateMarkedBy("Jane HR");
        response.setPreferredCandidateMarkedAt(LocalDateTime.of(2026, 12, 1, 10, 0));

        String text = textOf(CandidateComparisonPdfRenderer.render(response));

        assertThat(text).contains("PREFERRED");
        assertThat(text).contains("Thandiwe Mokoena marked as preferred by Jane HR on 01 Dec 2026");
        assertThat(text).contains("Strongest technical interview");
    }

    @Test
    @DisplayName("renders a partial-data candidate honestly, not as a fabricated score")
    void rendersPartialDataHonestly() throws Exception {
        CandidateComparisonResponse response = baseResponse(List.of(
                new CandidateRow("app-1", "Sipho Dlamini", "Male", "Coloured", "None",
                        unavailable(0.10), unavailable(0.25),
                        unavailable(0.20), available(4, "1-5", 0.45),
                        100.0, RecommendationBand.STRONGLY_RECOMMENDED, 0.45, false)
        ));

        String text = textOf(CandidateComparisonPdfRenderer.render(response));

        assertThat(text).contains("based on 45% of model");
    }

    @Test
    @DisplayName("shows the band-defaulted caveat when occupational level is unset")
    void showsBandDefaultedCaveat() throws Exception {
        CandidateComparisonResponse response = baseResponse(List.of(
                candidate("app-1", "Thandiwe Mokoena", false, 75.0, RecommendationBand.RECOMMENDED, 1.0)
        ));
        response.setBandWeightingDefaulted(true);

        String text = textOf(CandidateComparisonPdfRenderer.render(response));

        assertThat(text).contains("defaulted to the Standard band");
    }

    @Test
    @DisplayName("shows the empty state when no candidates have been interviewed")
    void showsEmptyState() throws Exception {
        CandidateComparisonResponse response = baseResponse(List.of());

        String text = textOf(CandidateComparisonPdfRenderer.render(response));
        int pages = pageCountOf(CandidateComparisonPdfRenderer.render(response));

        assertThat(text).contains("No candidates have been interviewed for this requisition yet.");
        assertThat(pages).isEqualTo(1);
    }

    @Test
    @DisplayName("more candidates than fit one page's width produce a continuation page, matching the upfront page count")
    void overflowsToContinuationPage() throws Exception {
        List<CandidateRow> candidates = new ArrayList<>();
        for (int i = 1; i <= 7; i++) {
            candidates.add(candidate("app-" + i, "Candidate " + i, false, 50.0 + i, RecommendationBand.RECOMMENDED, 1.0));
        }
        CandidateComparisonResponse response = baseResponse(candidates);

        byte[] pdf = CandidateComparisonPdfRenderer.render(response);
        int pages = pageCountOf(pdf);
        String text = textOf(pdf);

        assertThat(pages).isGreaterThan(1);
        assertThat(text).contains("Page 1 of " + pages);
        assertThat(text).contains("Candidate 1");
        assertThat(text).contains("Candidate 7");
    }
}
