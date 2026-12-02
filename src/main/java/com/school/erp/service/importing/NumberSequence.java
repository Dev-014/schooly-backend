package com.school.erp.service.importing;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Issues per-school admission numbers and staff codes. Must run inside the confirming transaction. */
@Component
@RequiredArgsConstructor
class NumberSequence {
    static final String ADMISSION = "ADMISSION";
    static final String STAFF = "STAFF";

    private final JdbcTemplate jdbc;

    /**
     * Returns {@code count} unused numbers, in order. The sequence row is locked until the transaction ends,
     * so concurrent imports for one school cannot receive the same number.
     * {@code taken} holds lower-cased existing numbers; numbers already used by hand are skipped.
     */
    List<String> allocate(long schoolId, String kind, int count, Set<String> taken) {
        if (count <= 0) {
            return List.of();
        }
        String defaultPrefix = ADMISSION.equals(kind) ? "ADM-" : "EMP-";
        jdbc.update("""
                INSERT INTO school_number_sequences (school_id, kind, prefix) VALUES (?, ?, ?)
                ON CONFLICT (school_id, kind) DO NOTHING
                """, schoolId, kind, defaultPrefix);
        var row = jdbc.queryForMap("""
                SELECT prefix, padding, next_value FROM school_number_sequences
                WHERE school_id = ? AND kind = ? FOR UPDATE
                """, schoolId, kind);
        String prefix = (String) row.get("prefix");
        int padding = ((Number) row.get("padding")).intValue();
        long next = ((Number) row.get("next_value")).longValue();
        var issued = new ArrayList<String>(count);
        while (issued.size() < count) {
            String candidate = prefix + String.format("%0" + padding + "d", next++);
            if (!taken.contains(SchoolImportCsv.key(candidate))) {
                issued.add(candidate);
            }
        }
        jdbc.update("UPDATE school_number_sequences SET next_value = ? WHERE school_id = ? AND kind = ?",
                next, schoolId, kind);
        return issued;
    }
}
