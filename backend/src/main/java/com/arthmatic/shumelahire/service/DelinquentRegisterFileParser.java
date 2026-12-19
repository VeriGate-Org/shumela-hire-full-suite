package com.arthmatic.shumelahire.service;

import com.arthmatic.shumelahire.entity.DelinquentRegisterEntry;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Parses CompSec's delinquent-register export into {@link DelinquentRegisterEntry} rows —
 * register #17. Isolated from {@link DelinquentRegisterService} so the format can change (or get
 * confirmed against CompSec's real column set) without touching the replace/audit transaction
 * logic.
 *
 * <p>CSV only, for now — the plan's lower-risk default, and needs no new dependency. The expected
 * header is {@code idNumber,name,category,reason,source} (case-insensitive, any order); only
 * {@code idNumber} is required, the rest are optional text.
 */
@Component
public class DelinquentRegisterFileParser {

    public List<DelinquentRegisterEntry> parse(MultipartFile file) throws IOException {
        List<DelinquentRegisterEntry> entries = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(file.getInputStream(), StandardCharsets.UTF_8))) {
            String headerLine = reader.readLine();
            if (headerLine == null) {
                // An empty file is zero entries, not an error — the same as a header-only file.
                return entries;
            }

            List<String> headers = splitCsvLine(headerLine);
            Map<String, Integer> columnIndex = new LinkedHashMap<>();
            for (int i = 0; i < headers.size(); i++) {
                columnIndex.put(headers.get(i).trim().toLowerCase(), i);
            }

            Integer idNumberCol = columnIndex.get("idnumber");
            if (idNumberCol == null) {
                idNumberCol = columnIndex.get("id number");
            }
            if (idNumberCol == null) {
                idNumberCol = columnIndex.get("id");
            }
            if (idNumberCol == null) {
                throw new IllegalArgumentException(
                        "No idNumber column found in header — expected a column named idNumber, "
                                + "\"ID Number\", or id");
            }

            Integer nameCol = columnIndex.get("name");
            Integer categoryCol = columnIndex.get("category");
            Integer reasonCol = columnIndex.get("reason");
            Integer sourceCol = columnIndex.get("source");

            int rowNumber = 1;
            String line;
            while ((line = reader.readLine()) != null) {
                rowNumber++;
                if (line.isBlank()) {
                    continue;
                }

                List<String> row = splitCsvLine(line);
                String idNumber = valueAt(row, idNumberCol);
                if (idNumber == null || idNumber.isBlank()) {
                    throw new IllegalArgumentException("Row " + rowNumber + " is missing an ID number");
                }

                DelinquentRegisterEntry entry = new DelinquentRegisterEntry();
                entry.setIdNumber(idNumber.trim());
                entry.setName(valueAt(row, nameCol));
                entry.setCategory(valueAt(row, categoryCol));
                entry.setReason(valueAt(row, reasonCol));
                entry.setSource(valueAt(row, sourceCol));
                entries.add(entry);
            }
        }

        return entries;
    }

    private String valueAt(List<String> row, Integer column) {
        if (column == null || column >= row.size()) {
            return null;
        }
        String value = row.get(column).trim();
        return value.isEmpty() ? null : value;
    }

    /** Minimal RFC4180-style split: handles quoted fields containing commas, not escaped quotes. */
    private List<String> splitCsvLine(String line) {
        List<String> fields = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inQuotes = false;

        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"') {
                inQuotes = !inQuotes;
            } else if (c == ',' && !inQuotes) {
                fields.add(current.toString());
                current = new StringBuilder();
            } else {
                current.append(c);
            }
        }
        fields.add(current.toString());
        return fields;
    }
}
