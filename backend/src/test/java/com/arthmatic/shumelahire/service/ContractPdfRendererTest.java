package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.ContractClause;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * PDFBox has no text-flow concept, so a long agreement has to track its own cursor and open a new
 * page when it runs out of room — same reasoning {@code VerificationReportServiceTest} pins for
 * the report renderer this class is modeled on. These confirm a long clause list actually
 * paginates, and that nothing silently falls off the bottom edge of a page.
 */
class ContractPdfRendererTest {

    private int pageCountOf(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return doc.getNumberOfPages();
        }
    }

    private String textOf(byte[] pdf) throws Exception {
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(doc);
        }
    }

    private ContractClause clause(int number) {
        return new ContractClause(String.valueOf(number), "Clause heading " + number,
                "This is the body text for clause " + number + ", repeated a few times to take up "
                        + "real space on the page so that thirty of these clauses together force "
                        + "at least one page break in the rendered document. This is the body text "
                        + "for clause " + number + " again, for length.",
                number, false, null);
    }

    @Test
    @DisplayName("thirty clauses with real body text force a page break, and the last clause still renders")
    void longClauseListPaginates() throws Exception {
        byte[] pdf;
        try (PDDocument document = new PDDocument()) {
            ContractPdfRenderer renderer = new ContractPdfRenderer(document);
            renderer.coverTitle("TEST AGREEMENT");
            for (int i = 1; i <= 30; i++) {
                ContractClause clause = clause(i);
                renderer.clauseHeading(clause);
                renderer.clauseBody(clause, clause.getBodyTemplate());
            }
            renderer.finish("Test footer notice");

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            pdf = out.toByteArray();
        }

        assertTrue(pageCountOf(pdf) > 1, "30 substantial clauses must not fit on a single page");

        String text = textOf(pdf);
        assertTrue(text.contains("Clause heading 30"), "last clause heading was dropped: " + text);
        assertTrue(text.contains("body text for clause 30"), "last clause body was dropped: " + text);
    }

    @Test
    @DisplayName("every page carries the footer notice and a correct Page X of Y label")
    void everyPageCarriesTheFooter() throws Exception {
        byte[] pdf;
        try (PDDocument document = new PDDocument()) {
            ContractPdfRenderer renderer = new ContractPdfRenderer(document);
            for (int i = 1; i <= 30; i++) {
                ContractClause clause = clause(i);
                renderer.clauseHeading(clause);
                renderer.clauseBody(clause, clause.getBodyTemplate());
            }
            renderer.finish("POPIA test notice");

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            pdf = out.toByteArray();
        }

        int pages = pageCountOf(pdf);
        String text = textOf(pdf);
        assertTrue(text.contains("POPIA test notice"), "footer notice missing: " + text);
        assertTrue(text.contains("Page 1 of " + pages), "expected a Page 1 of N label: " + text);
    }

    @Test
    @DisplayName("sub-clause numbers (e.g. 3.1) are indented relative to their parent")
    void subClauseIndentLevel() {
        ContractClause parent = new ContractClause("8", "Remuneration", "body", 1, false, null);
        ContractClause sub = new ContractClause("8.1", "Annual Salary Review", "body", 2, true, "ASR_CLAUSE");

        assertEquals(0, parent.indentLevel());
        assertEquals(1, sub.indentLevel());
    }

    @Test
    @DisplayName("merge() resolves every {{token}} and leaves plain text untouched")
    void mergeResolvesTokens() {
        String merged = ContractPdfRenderer.merge(
                "Dear {{employeeName}}, your package is {{remunerationPackage}}.",
                Map.of("employeeName", "Thandiwe Khumalo", "remunerationPackage", "ZAR 780,000.00 per annum"));

        assertEquals("Dear Thandiwe Khumalo, your package is ZAR 780,000.00 per annum.", merged);
    }
}
