package com.school.erp.service.exam;

import com.school.erp.dto.exam.SubjectMarkInfo;
import com.school.erp.entity.exam.ExamDivision;
import com.school.erp.entity.exam.ExamGradeScale;
import com.school.erp.entity.exam.ExamMark;
import com.school.erp.repository.exam.ExamDivisionRepository;
import com.school.erp.repository.exam.ExamGradeScaleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;

@Component
@RequiredArgsConstructor
class ExamResultCalculator {
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);
    private final ExamGradeScaleRepository grades;
    private final ExamDivisionRepository divisions;

    Scale loadScale(Long schoolId, String className) {
        return new Scale(grades.findBySchoolIdOrderByPercentFromDesc(schoolId).stream()
                .filter(grade -> "ACTIVE".equalsIgnoreCase(grade.getStatus()))
                .filter(grade -> "All Classes".equalsIgnoreCase(grade.getTargetClass())
                        || grade.getTargetClass() != null && grade.getTargetClass().equalsIgnoreCase(className))
                .sorted(Comparator.comparing(grade -> "All Classes".equalsIgnoreCase(grade.getTargetClass())))
                .toList(), divisions.findBySchoolIdOrderByPercentFromDesc(schoolId));
    }

    static BigDecimal percentage(BigDecimal obtained, BigDecimal max) {
        return max.signum() <= 0 ? BigDecimal.ZERO
                : obtained.multiply(HUNDRED).divide(max, 2, RoundingMode.HALF_UP);
    }

    private static boolean inRange(BigDecimal value, BigDecimal min, BigDecimal max) {
        return min != null && max != null && min.signum() >= 0 && max.compareTo(HUNDRED) <= 0
                && value.compareTo(min) >= 0 && value.compareTo(max) <= 0;
    }

    record Scale(List<ExamGradeScale> grades, List<ExamDivision> divisions) {
        List<SubjectMarkInfo> subjects(List<ExamMark> marks) {
            return marks.stream()
                    .filter(mark -> mark.getMarksObtained() != null || "ABSENT".equalsIgnoreCase(mark.getAttendanceStatus()))
                    .map(mark -> {
                        BigDecimal max = mark.getExamSubjectConfig() != null
                                ? mark.getExamSubjectConfig().getMaxMarks() : HUNDRED;
                        BigDecimal obtained = "ABSENT".equalsIgnoreCase(mark.getAttendanceStatus())
                                ? BigDecimal.ZERO : mark.getMarksObtained();
                        return SubjectMarkInfo.builder()
                                .subjectName(mark.getSubject().getName())
                                .obtainedMarks(obtained)
                                .maxMarks(max)
                                .grade(grade(percentage(obtained, max)))
                                .build();
                    }).toList();
        }

        String grade(BigDecimal pct) {
            return grades.stream()
                    .filter(grade -> inRange(pct, grade.getPercentFrom(), grade.getPercentTo()))
                    .map(ExamGradeScale::getName).findFirst().orElseGet(() -> defaultGrade(pct));
        }

        String division(BigDecimal pct) {
            return divisions.stream()
                    .filter(division -> "ACTIVE".equalsIgnoreCase(division.getStatus()))
                    .filter(division -> inRange(pct, division.getPercentFrom(), division.getPercentTo()))
                    .map(ExamDivision::getName).findFirst().orElseGet(() -> {
                        if (pct.compareTo(BigDecimal.valueOf(60)) >= 0) return "First Division";
                        if (pct.compareTo(BigDecimal.valueOf(45)) >= 0) return "Second Division";
                        if (pct.compareTo(BigDecimal.valueOf(33)) >= 0) return "Third Division";
                        return "Fail";
                    });
        }
    }

    static String defaultGrade(BigDecimal pct) {
        if (pct.compareTo(BigDecimal.valueOf(90)) >= 0) return "A+";
        if (pct.compareTo(BigDecimal.valueOf(80)) >= 0) return "A";
        if (pct.compareTo(BigDecimal.valueOf(70)) >= 0) return "B+";
        if (pct.compareTo(BigDecimal.valueOf(60)) >= 0) return "B";
        if (pct.compareTo(BigDecimal.valueOf(50)) >= 0) return "C";
        if (pct.compareTo(BigDecimal.valueOf(40)) >= 0) return "D";
        return "E";
    }
}
