package com.school.erp.service.importing;

import com.school.erp.service.importing.SchoolImportService.Plan;
import com.school.erp.service.importing.SchoolImportService.Preview;
import com.school.erp.service.importing.SchoolImportService.RowResult;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;

final class ImportReview {
    private final List<RowResult> rows = new ArrayList<>();
    private int creates;
    private final StringBuilder effects;
    private final Map<String, Integer> records = new LinkedHashMap<>();
    private int matches;

    ImportReview(String digest) {
        effects = new StringBuilder(digest);
    }

    void create(Map<String, String> row, String message, Object resolution, String... entityTypes) {
        for (String entity : entityTypes) {
            records.merge(entity, 1, Integer::sum);
        }
        creates++;
        add(row, "CREATE", null, message);
        effects.append('|').append(resolution);
    }

    void match(Map<String, String> row, String message, Object resolution) {
        matches++;
        add(row, "MATCH", null, message);
        effects.append('|').append(resolution);
    }

    void block(Map<String, String> row, Invalid error) {
        add(row, "BLOCK", error.field, error.getMessage());
    }

    private void add(Map<String, String> row, String action, String field, String message) {
        var result = new RowResult(Long.parseLong(row.get("_row")), action, field, message);
        rows.add(result);
        effects.append('|').append(result);
    }

    Plan build(Runnable apply) {
        String revision = SchoolImportCsv.digest(effects.toString().getBytes(StandardCharsets.UTF_8));
        return new Plan(new Preview(revision, rows.size(), creates, matches, rows.size() - creates - matches, Map.copyOf(records)),
                List.copyOf(rows), apply);
    }

    static String field(Map<String, String> row, String name, int maximum, boolean required) {
        String value = row.get(name);
        if (value.isEmpty() && required) {
            throw new Invalid(name, "This field is required.");
        }
        if (value.length() > maximum) {
            throw new Invalid(name, "Value exceeds the allowed length.");
        }
        return value;
    }

    static String key(String value) {
        return SchoolImportCsv.key(value);
    }

    static String blank(String value) {
        return value == null ? "" : value;
    }

    static boolean optional(String supplied, String stored) {
        return supplied.isEmpty() || supplied.equals(blank(stored));
    }

    static LocalDate date(Map<String, String> row, String field) {
        String value = row.get(field);
        if (value.isEmpty()) {
            return null;
        }
        try {
            if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
                throw new Invalid(field, "Use an ISO date in YYYY-MM-DD format.");
            }
            return LocalDate.parse(value);
        } catch (DateTimeParseException ex) {
            throw new Invalid(field, "Use a valid calendar date in YYYY-MM-DD format.");
        }
    }

    static Integer number(Map<String, String> row, String field, int minimum) {
        String value = row.get(field);
        if (value.isEmpty()) {
            return null;
        }
        try {
            int result = Integer.parseInt(value);
            if (result >= minimum) {
                return result;
            }
        } catch (NumberFormatException ignored) {
            // Return the same guidance for malformed and out-of-range numbers.
        }
        throw new Invalid(field, "Enter a whole number of at least " + minimum + ".");
    }

    static final class Invalid extends RuntimeException {
        private final String field;

        Invalid(String field, String message) {
            super(message);
            this.field = field;
        }
    }
}
