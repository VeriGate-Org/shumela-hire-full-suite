package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.dto.CandidateComparisonResponse;
import com.arthmatic.shumelahire.service.scoring.CandidateComparisonService;
import com.arthmatic.shumelahire.service.scoring.RequisitionBand;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.when;

/**
 * Register #124 (planned): {@code generateCandidateComparisonPdf} reuses {@code
 * CandidateComparisonService.getComparison} directly rather than re-deriving the weighted scores
 * — this pins that reuse, and that an unknown requisition id surfaces as the same {@code
 * IllegalArgumentException} {@code getComparison} itself already throws, not a crash.
 */
@ExtendWith(MockitoExtension.class)
class ReportingServiceCandidateComparisonPdfTest {

    @Mock
    private CandidateComparisonService candidateComparisonService;

    @InjectMocks
    private ReportingService service;

    @Test
    @DisplayName("renders the PDF from exactly what getComparison returns")
    void rendersFromComparisonServiceResponse() throws Exception {
        CandidateComparisonResponse response = new CandidateComparisonResponse();
        response.setRequisitionId("req-1");
        response.setJobTitle("Investment Analyst");
        response.setBand(RequisitionBand.STANDARD);
        response.setCandidates(List.of());
        when(candidateComparisonService.getComparison("req-1")).thenReturn(response);

        byte[] pdf = service.generateCandidateComparisonPdf("req-1");

        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            assertThat(text).contains("Investment Analyst");
        }
    }

    @Test
    @DisplayName("an unknown requisition id surfaces getComparison's own IllegalArgumentException, not a crash")
    void rejectsUnknownRequisition() {
        when(candidateComparisonService.getComparison("missing"))
                .thenThrow(new IllegalArgumentException("Requisition not found: missing"));

        assertThrows(IllegalArgumentException.class, () -> service.generateCandidateComparisonPdf("missing"));
    }
}
