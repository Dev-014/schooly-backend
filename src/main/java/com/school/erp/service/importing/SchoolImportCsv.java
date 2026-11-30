package com.school.erp.service.importing;

import com.school.erp.exception.BadRequestException;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.DuplicateHeaderMode;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class SchoolImportCsv {
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_ROWS = 5_000;
    private static final int MAX_CELL_LENGTH = 255;

    record Parsed(String digest, List<Map<String, String>> rows) {}

    static Parsed parse(MultipartFile file, List<String> headers) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_BYTES) {
            throw new BadRequestException("Upload a non-empty CSV file up to 5 MiB.");
        }
        try {
            byte[] bytes = file.getBytes();
            String csv = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes)).toString();
            if (csv.startsWith("\uFEFF")) {
                csv = csv.substring(1);
            }
            var format = CSVFormat.RFC4180.builder()
                    .setHeader()
                    .setSkipHeaderRecord(true)
                    .setIgnoreEmptyLines(true)
                    .setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW)
                    .get();
            List<Map<String, String>> rows = new ArrayList<>();
            try (var parser = format.parse(new java.io.StringReader(csv))) {
                if (!new HashSet<>(parser.getHeaderNames()).equals(new HashSet<>(headers))) {
                    throw new BadRequestException("CSV headers must match the selected template.");
                }
                for (var record : parser) {
                    if (rows.size() >= MAX_ROWS) {
                        throw new BadRequestException("CSV files are limited to 5,000 rows.");
                    }
                    if (!record.isConsistent()) {
                        throw new BadRequestException("CSV data row " + record.getRecordNumber() + " has the wrong number of fields.");
                    }
                    Map<String, String> row = new LinkedHashMap<>();
                    for (String header : headers) {
                        String value = record.get(header).strip();
                        if (value.length() > MAX_CELL_LENGTH || value.chars().anyMatch(Character::isISOControl)) {
                            throw new BadRequestException("CSV data row " + record.getRecordNumber()
                                    + ", field " + header + " exceeds the field length or contains unsupported characters.");
                        }
                        row.put(header, value);
                    }
                    if (row.values().stream().anyMatch(value -> !value.isEmpty())) {
                        row.put("_row", Long.toString(record.getRecordNumber()));
                        rows.add(row);
                    }
                }
            }
            if (rows.isEmpty()) {
                throw new BadRequestException("The CSV has no data rows.");
            }
            return new Parsed(digest(bytes), rows);
        } catch (IOException | IllegalArgumentException | java.io.UncheckedIOException ex) {
            throw new BadRequestException("Upload a valid UTF-8 CSV using the selected template.");
        }
    }

    static String key(String value) {
        return value.strip().toLowerCase(Locale.ROOT);
    }

    static String digest(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 is unavailable", ex);
        }
    }
}
