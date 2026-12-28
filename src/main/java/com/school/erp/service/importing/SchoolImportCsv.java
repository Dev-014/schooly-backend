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
import java.util.Set;
import java.util.regex.Pattern;

final class SchoolImportCsv {
    private static final int MAX_BYTES = 5 * 1024 * 1024;
    private static final int MAX_ROWS = 5_000;
    private static final int MAX_CELL_LENGTH = 255;
    private static final int MAX_LONG_TEXT_LENGTH = 1_000;
    private static final Set<String> TEXT_COLUMNS = Set.of("first_name", "last_name", "guardian_name", "relationship",
            "address", "permanent_address", "detailed_notes", "description");
    private static final Set<String> LONG_TEXT_COLUMNS = Set.of("detailed_notes", "description");
    private static final Set<String> IDENTIFIER_COLUMNS = Set.of("admission_no", "staff_code",
            "source_guardian_id", "student_admission_no", "roll_number",
            "enquiry_number", "book_number", "isbn");
    private static final Pattern SCIENTIFIC_NOTATION = Pattern.compile("[+-]?(?:[0-9]+(?:[.][0-9]*)?|[.][0-9]+)[eE][+-]?[0-9]+");

    record Parsed(String digest, List<Map<String, String>> rows) {}

    static Parsed parse(MultipartFile file, List<String> headers) {
        return parse(file, headers, List.of());
    }

    static Parsed parse(MultipartFile file, List<String> headers, List<String> optionalHeaders) {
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
                var actualHeaders = new HashSet<>(parser.getHeaderNames());
                var requiredHeaders = new HashSet<>(headers);
                var allowedHeaders = new HashSet<>(headers);
                allowedHeaders.addAll(optionalHeaders);
                if (!actualHeaders.containsAll(requiredHeaders) || !allowedHeaders.containsAll(actualHeaders)) {
                    throw new BadRequestException("CSV headers must match the selected template.");
                }
                List<String> presentOptionalHeaders = optionalHeaders.stream()
                        .filter(actualHeaders::contains)
                        .toList();
                List<String> headersToRead = new ArrayList<>(headers);
                headersToRead.addAll(presentOptionalHeaders);
                for (var record : parser) {
                    if (!record.isConsistent()) {
                        throw new BadRequestException("CSV data row " + record.getRecordNumber() + " has the wrong number of fields.");
                    }
                    Map<String, String> row = new LinkedHashMap<>();
                    for (String header : headersToRead) {
                        String raw = record.get(header);
                        boolean multiline = TEXT_COLUMNS.contains(header);
                        int maxLen = LONG_TEXT_COLUMNS.contains(header) ? MAX_LONG_TEXT_LENGTH : MAX_CELL_LENGTH;
                        if (raw.length() > maxLen || raw.chars().anyMatch(character ->
                                Character.isISOControl(character) && !(multiline && (character == '\r' || character == '\n')))) {
                            throw new BadRequestException("CSV data row " + record.getRecordNumber()
                                    + ", field " + header + " exceeds the field length or contains unsupported characters.");
                        }
                        String value = raw.replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').strip();
                        if (IDENTIFIER_COLUMNS.contains(header) && SCIENTIFIC_NOTATION.matcher(value).matches()) {
                            throw new BadRequestException("CSV data row " + record.getRecordNumber()
                                    + ", field " + header + " uses scientific notation. Export identifiers as text.");
                        }
                        row.put(header, value);
                    }
                    for (String missingOptional : optionalHeaders) {
                        row.putIfAbsent(missingOptional, "");
                    }
                    if (row.values().stream().anyMatch(value -> !value.isEmpty())) {
                        if (rows.size() >= MAX_ROWS) {
                            throw new BadRequestException("CSV files are limited to 5,000 rows.");
                        }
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
