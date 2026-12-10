package com.school.erp.service.exam;

import com.school.erp.dto.exam.AdmitCardPreviewResponse;
import com.school.erp.dto.exam.StudentReportCardResponse;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

@Service
public class ExamPdfService {
    public byte[] admitCard(AdmitCardPreviewResponse card) {
        var lines = new ArrayList<String>();
        lines.add(card.getSchoolName());
        lines.add(card.getExamName() + " | " + card.getTermName());
        lines.add("Candidate: " + card.getCandidateName());
        lines.add("Class and section: " + card.getGradeAndSection());
        lines.add("Roll number: " + value(card.getRollNumber()));
        lines.add("Admission number: " + value(card.getAdmissionNo()));
        lines.add("Card number: " + value(card.getCardNumber()));
        lines.add("");
        for (var sitting : card.getSchedule()) {
            lines.add(sitting.getSubjectName() + " | " + sitting.getDate() + " | "
                    + sitting.getStartTime() + " - " + sitting.getEndTime() + " | Room " + value(sitting.getRoomNumber()));
        }
        return render("Admit Card", lines);
    }

    public byte[] reportCard(StudentReportCardResponse card) {
        var lines = new ArrayList<String>();
        lines.add(card.getTermName() + " | " + card.getAcademicYearName());
        if (card.getExamName() != null) lines.add(card.getExamName());
        lines.add("Student: " + card.getStudentName());
        lines.add("Class: " + card.getClassName() + " " + card.getSectionName());
        lines.add("Roll number: " + value(card.getRollNo()));
        lines.add("");
        for (var subject : card.getSubjects()) {
            lines.add(subject.getSubjectName() + " | " + subject.getObtainedMarks() + " / "
                    + subject.getMaxMarks() + " | " + value(subject.getGrade()));
        }
        lines.add("");
        lines.add("Total: " + value(card.getTotalMarks()) + " / " + value(card.getMaxMarks()));
        lines.add("Percentage: " + value(card.getPercentage()) + "%");
        lines.add("Grade: " + value(card.getGrade()) + " | Division: " + value(card.getDivision()));
        if (card.getTeacherRemarks() != null && !card.getTeacherRemarks().isBlank()) {
            lines.add("");
            lines.add("Teacher remarks");
            lines.add(card.getTeacherRemarks());
        }
        return render("Report Card", lines);
    }

    private static String value(Object value) {
        return Objects.toString(value, "-");
    }

    private byte[] render(String title, List<String> lines) {
        try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
            var font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            var heading = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            List<String> wrapped = new ArrayList<>();
            for (String line : lines) {
                for (String paragraph : value(line).split("\\R", -1)) {
                    StringBuilder row = new StringBuilder();
                    float width = 0;
                    for (int cp : paragraph.codePoints().toArray()) {
                        String character = new String(Character.toChars(cp));
                        float nextWidth;
                        try {
                            nextWidth = font.getStringWidth(character) * .011f;
                        } catch (IllegalArgumentException unsupported) {
                            character = "?";
                            nextWidth = font.getStringWidth(character) * .011f;
                        }
                        if (width + nextWidth > 500) {
                            wrapped.add(row.toString());
                            row.setLength(0);
                            width = 0;
                        }
                        row.append(character);
                        width += nextWidth;
                    }
                    wrapped.add(row.toString());
                }
            }

            for (int start = 0; start < wrapped.size(); start += 43) {
                var page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (var stream = new PDPageContentStream(document, page)) {
                    stream.beginText();
                    stream.setFont(heading, 20);
                    stream.newLineAtOffset(46, 790);
                    stream.showText(title);
                    stream.newLineAtOffset(0, -36);
                    stream.setFont(font, 11);
                    for (String line : wrapped.subList(start, Math.min(start + 43, wrapped.size()))) {
                        stream.showText(line);
                        stream.newLineAtOffset(0, -16);
                    }
                    stream.endText();
                }
            }
            document.save(output);
            return output.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException("Unable to generate exam PDF", exception);
        }
    }
}
