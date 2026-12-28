package com.school.erp.service.importing;

import com.school.erp.exception.BadRequestException;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class SchoolImportCsvTest {
    private static final List<String> HEADERS = List.of("admission_no", "first_name");

    @Test
    void readsQuotedFieldsAndPreservesLeadingZerosWithBom() {
        var parsed = parse("\uFEFFfirst_name,admission_no\r\n\"Asha, Devi\",0007\r\n");
        assertEquals("0007", parsed.rows().get(0).get("admission_no"));
        assertEquals("Asha, Devi", parsed.rows().get(0).get("first_name"));
        assertEquals("1", parsed.rows().get(0).get("_row"));
        assertEquals(64, parsed.digest().length());
    }

    @Test
    void rejectsDuplicateUnexpectedAndMissingHeadersAndInconsistentRows() {
        for (String invalid : List.of("admission_no,admission_no\n1,2", "name,admission_no\nAsha,1",
                "admission_no\n1", "admission_no,first_name\n1")) {
            assertThrows(BadRequestException.class, () -> parse(invalid));
        }
    }

    @Test
    void acceptsQuotedNewlinesInNamesButRejectsMultilineOrNumericExcelIdentifiers() {
        var parsed = parse("admission_no,first_name\r\n0007,\"Asha\r\nDevi\"\r\n");
        assertEquals("Asha Devi", parsed.rows().get(0).get("first_name"));
        assertThrows(BadRequestException.class, () -> parse("admission_no,first_name\n1.45E+12,Asha"));
        assertThrows(BadRequestException.class, () -> parse("admission_no,first_name\n\"100\n007\",Asha"));
        assertThrows(BadRequestException.class, () -> parse("admission_no,first_name\n7,\"Asha"));
    }

    @Test
    void rejectsEmptyInputAndEnforcesFileRowAndCellLimits() {
        assertThrows(BadRequestException.class, () -> parse(""));
        assertThrows(BadRequestException.class, () -> parse("admission_no,first_name\n"));
        assertThrows(BadRequestException.class, () -> parse("admission_no,first_name\n0007," + "A".repeat(256)));
        assertThrows(BadRequestException.class, () -> parse("admission_no,first_name\n" + "7,Asha\n".repeat(5_001)));
        var oversized = new MockMultipartFile("file", "students.csv", "text/csv", new byte[5 * 1024 * 1024 + 1]);
        assertThrows(BadRequestException.class, () -> SchoolImportCsv.parse(oversized, HEADERS));
    }

    @Test
    void rejectsMalformedUtf8() {
        var invalid = new MockMultipartFile("file", "students.csv", "text/csv", new byte[]{(byte) 0xC3, 0x28});
        assertThrows(BadRequestException.class, () -> SchoolImportCsv.parse(invalid, HEADERS));
    }

    @Test
    void supportsOptionalLegacyHeadersWhenPresentOrOmitted() {
        var optional = List.of("class_name", "section_name");
        var withoutOptional = SchoolImportCsv.parse(new MockMultipartFile("file", "students.csv", "text/csv",
                "admission_no,first_name\n0001,Asha\n".getBytes(StandardCharsets.UTF_8)), HEADERS, optional);
        assertEquals("", withoutOptional.rows().get(0).get("class_name"));
        assertEquals("", withoutOptional.rows().get(0).get("section_name"));

        var withOptional = SchoolImportCsv.parse(new MockMultipartFile("file", "students.csv", "text/csv",
                "admission_no,first_name,class_name,section_name\n0001,Asha,Grade 10,A\n".getBytes(StandardCharsets.UTF_8)), HEADERS, optional);
        assertEquals("Asha", withOptional.rows().get(0).get("first_name"));
        assertEquals("Grade 10", withOptional.rows().get(0).get("class_name"));
        assertEquals("A", withOptional.rows().get(0).get("section_name"));
    }

    @Test
    void rejectsScientificNotationIsbnAndAllowsLongTextUpTo1000Chars() {
        var bookHeaders = List.of("isbn", "description");
        var sciIsbn = new MockMultipartFile("file", "books.csv", "text/csv",
                "isbn,description\n9.78E+12,Valid note\n".getBytes(StandardCharsets.UTF_8));
        assertThrows(BadRequestException.class, () -> SchoolImportCsv.parse(sciIsbn, bookHeaders));

        var okLong = new MockMultipartFile("file", "books.csv", "text/csv",
                ("isbn,description\n9780141439518," + "D".repeat(1000) + "\n").getBytes(StandardCharsets.UTF_8));
        assertEquals(1000, SchoolImportCsv.parse(okLong, bookHeaders).rows().get(0).get("description").length());

        var tooLong = new MockMultipartFile("file", "books.csv", "text/csv",
                ("isbn,description\n9780141439518," + "D".repeat(1001) + "\n").getBytes(StandardCharsets.UTF_8));
        assertThrows(BadRequestException.class, () -> SchoolImportCsv.parse(tooLong, bookHeaders));
    }

    private SchoolImportCsv.Parsed parse(String csv) {
        return SchoolImportCsv.parse(new MockMultipartFile("file", "students.csv", "text/csv",
                csv.getBytes(StandardCharsets.UTF_8)), HEADERS);
    }
}
