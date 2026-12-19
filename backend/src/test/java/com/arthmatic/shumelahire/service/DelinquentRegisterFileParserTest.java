package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.DelinquentRegisterEntry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Register #17: isolates the CSV-parsing logic from the replace/audit transaction in
 * {@link DelinquentRegisterService}, so the format can change without touching that logic.
 */
class DelinquentRegisterFileParserTest {

    private final DelinquentRegisterFileParser parser = new DelinquentRegisterFileParser();

    private MockMultipartFile csv(String content) {
        return new MockMultipartFile("file", "register.csv", "text/csv",
                content.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    @DisplayName("A valid CSV round-trips every column")
    void validCsvRoundTrips() throws Exception {
        String content = "idNumber,name,category,reason,source\n"
                + "8001015800088,Jane Doe,Fraud,\"Invoiced for work not done, twice\",Case 2024-11\n"
                + "9002026800080,John Smith,Non-delivery,Late on three contracts,Case 2024-14\n";

        List<DelinquentRegisterEntry> entries = parser.parse(csv(content));

        assertEquals(2, entries.size());
        assertEquals("8001015800088", entries.get(0).getIdNumber());
        assertEquals("Jane Doe", entries.get(0).getName());
        assertEquals("Fraud", entries.get(0).getCategory());
        assertEquals("Invoiced for work not done, twice", entries.get(0).getReason());
        assertEquals("Case 2024-11", entries.get(0).getSource());
    }

    @Test
    @DisplayName("A header-only file is zero entries, not an error")
    void headerOnlyFileIsEmpty() throws Exception {
        List<DelinquentRegisterEntry> entries = parser.parse(csv("idNumber,name,category,reason,source\n"));

        assertTrue(entries.isEmpty());
    }

    @Test
    @DisplayName("A completely empty file is zero entries, not an error")
    void emptyFileIsEmpty() throws Exception {
        List<DelinquentRegisterEntry> entries = parser.parse(csv(""));

        assertTrue(entries.isEmpty());
    }

    @Test
    @DisplayName("A row missing the ID number is rejected rather than silently skipped")
    void rowMissingIdNumberIsRejected() {
        String content = "idNumber,name\n,Jane Doe\n";

        assertThrows(IllegalArgumentException.class, () -> parser.parse(csv(content)));
    }

    @Test
    @DisplayName("A header with no idNumber column is rejected up front")
    void headerWithoutIdNumberColumnIsRejected() {
        String content = "name,category\nJane Doe,Fraud\n";

        assertThrows(IllegalArgumentException.class, () -> parser.parse(csv(content)));
    }

    @Test
    @DisplayName("The idNumber header is matched case-insensitively and tolerates \"ID Number\"")
    void idNumberHeaderIsCaseInsensitive() throws Exception {
        String content = "ID Number,Name\n7001015800088,Someone\n";

        List<DelinquentRegisterEntry> entries = parser.parse(csv(content));

        assertEquals(1, entries.size());
        assertEquals("7001015800088", entries.get(0).getIdNumber());
    }
}
