package com.school.erp.service.exam;

import com.school.erp.dto.exam.AdmitCardPreviewResponse;
import com.school.erp.dto.exam.StudentReportCardResponse;
import com.school.erp.dto.exam.SubjectMarkInfo;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ExamPdfServiceTest {
    private final ExamPdfService service = new ExamPdfService();

    @Test
    void reportPdfContainsThePublishedScoresAndRemark() throws Exception {
        var card = StudentReportCardResponse.builder().studentName("Asha Rao").termName("Term One")
                .examName("Winter Exam").academicYearName("2026-27").className("Grade 6").sectionName("A")
                .totalMarks(BigDecimal.valueOf(63)).maxMarks(BigDecimal.valueOf(100))
                .percentage(BigDecimal.valueOf(63)).grade("B").division("First Division")
                .teacherRemarks("Strong mathematical reasoning.")
                .subjects(List.of(new SubjectMarkInfo("Mathematics", BigDecimal.valueOf(63), BigDecimal.valueOf(100), "B")))
                .build();

        try (var document = Loader.loadPDF(service.reportCard(card))) {
            assertThat(new PDFTextStripper().getText(document))
                    .contains("Winter Exam", "Asha Rao", "Mathematics | 63 / 100 | B",
                            "Percentage: 63%", "Strong mathematical reasoning.");
        }
    }

    @Test
    void admitPdfContainsTheCardNumberAndSitting() throws Exception {
        var sitting = AdmitCardPreviewResponse.AdmitCardScheduleItem.builder().subjectName("Mathematics")
                .date(LocalDate.of(2026, 12, 15)).startTime(LocalTime.of(9, 0))
                .endTime(LocalTime.of(10, 0)).roomNumber("6A").build();
        var card = AdmitCardPreviewResponse.builder().schoolName("Fixture School").candidateName("Asha Rao")
                .examName("Winter Exam").termName("Term One").cardNumber("EXAM-42").schedule(List.of(sitting)).build();

        try (var document = Loader.loadPDF(service.admitCard(card))) {
            assertThat(new PDFTextStripper().getText(document))
                    .contains("Admit Card", "EXAM-42", "Mathematics | 2026-12-15 | 09:00 - 10:00 | Room 6A");
        }
    }
}
