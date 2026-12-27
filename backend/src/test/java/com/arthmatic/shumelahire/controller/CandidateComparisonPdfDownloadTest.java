package com.arthmatic.shumelahire.controller;

import com.arthmatic.shumelahire.service.ReportingService;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

/**
 * Register #124 (planned): {@link CandidateComparisonController#downloadComparisonPdf} mirrors
 * {@code InterviewController.downloadInterviewReportPdf}'s own error handling exactly — a real
 * not-found for an unknown requisition, a real 500 for a generation failure, never a crash.
 */
@ExtendWith(MockitoExtension.class)
class CandidateComparisonPdfDownloadTest {

    @Mock
    private ReportingService reportingService;

    @InjectMocks
    private CandidateComparisonController controller;

    @Test
    @DisplayName("an unknown requisition id is a 404, not a crash")
    void unknownRequisitionIs404() throws IOException {
        when(reportingService.generateCandidateComparisonPdf("missing"))
                .thenThrow(new IllegalArgumentException("Requisition not found: missing"));

        ResponseEntity<byte[]> response = controller.downloadComparisonPdf("missing");

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
    }

    @Test
    @DisplayName("a PDF generation failure is a 500, not a crash")
    void generationFailureIs500() throws IOException {
        when(reportingService.generateCandidateComparisonPdf("req-1")).thenThrow(new IOException("disk full"));

        ResponseEntity<byte[]> response = controller.downloadComparisonPdf("req-1");

        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, response.getStatusCode());
    }

    @Test
    @DisplayName("success returns the PDF bytes with the right headers")
    void successReturnsPdfWithHeaders() throws IOException {
        byte[] pdfBytes = {1, 2, 3};
        when(reportingService.generateCandidateComparisonPdf("req-1")).thenReturn(pdfBytes);

        ResponseEntity<byte[]> response = controller.downloadComparisonPdf("req-1");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(pdfBytes, response.getBody());
        assertEquals("application/pdf", response.getHeaders().getFirst("Content-Type"));
        assertEquals("attachment; filename=candidate-comparison-req-1.pdf",
                response.getHeaders().getFirst("Content-Disposition"));
    }
}
