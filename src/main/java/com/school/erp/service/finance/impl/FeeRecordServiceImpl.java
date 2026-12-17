package com.school.erp.service.finance.impl;

import com.school.erp.dto.payment.FeeStatsDTO;
import com.school.erp.dto.payment.StudentFeeRecordDTO;
import com.school.erp.dto.payment.TeacherClassResponse;
import com.school.erp.entity.academic.Section;
import com.school.erp.entity.auth.RolePermission;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.student.Student;
import com.school.erp.repository.academic.SectionRepository;
import com.school.erp.repository.finance.FeeDueRepository;
import com.school.erp.repository.finance.StudentFeeAggregation;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.auth.AuthorizationService;
import com.school.erp.service.finance.FeeRecordService;
import com.school.erp.service.finance.TeacherFeeService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Lazy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@Transactional(readOnly = true)
public class FeeRecordServiceImpl implements FeeRecordService {

    private final StudentRepository studentRepository;
    private final FeeDueRepository feeDueRepository;
    private final AuthContextService authContextService;
    private final AuthorizationService authorizationService;
    private final TeacherFeeService teacherFeeService;

    @Autowired(required = false)
    private SectionRepository sectionRepository;

    public FeeRecordServiceImpl(
            StudentRepository studentRepository,
            FeeDueRepository feeDueRepository,
            AuthContextService authContextService,
            @Lazy AuthorizationService authorizationService,
            @Lazy TeacherFeeService teacherFeeService) {
        this.studentRepository = studentRepository;
        this.feeDueRepository = feeDueRepository;
        this.authContextService = authContextService;
        this.authorizationService = authorizationService;
        this.teacherFeeService = teacherFeeService;
    }

    private boolean hasSchoolScope(Long schoolId, AuthenticatedUser currentUser) {
        if (currentUser == null) return false;
        if (currentUser.role() == UserRole.SUPER_ADMIN) return true;
        if (authorizationService == null) return true;

        List<RolePermission> effective = authorizationService.getEffectivePermissions(schoolId, currentUser.userId());
        return effective.stream().anyMatch(rp ->
                "fees.search_due_fees.view".equals(rp.getPermission().getPermissionKey()) &&
                "school".equalsIgnoreCase(rp.getScopeType())
        );
    }

    @Override
    public Page<StudentFeeRecordDTO> getStudentFeeRecords(Long schoolId, Long classId, Long sectionId, String search, String status, Pageable pageable) {
        String safeSearch = (search == null) ? "" : search;
        AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        boolean schoolScope = hasSchoolScope(effectiveSchoolId, currentUser);
        boolean dueOnly = "DUE".equalsIgnoreCase(status);

        Page<Student> students;
        if (schoolScope) {
            students = dueOnly
                    ? studentRepository.findStudentsWithBalance(effectiveSchoolId, safeSearch, classId, sectionId, pageable)
                    : studentRepository.findBySchoolIdAndSearchAndClassIdAndSectionId(effectiveSchoolId, safeSearch, classId, sectionId, pageable);
        } else {
            List<TeacherClassResponse> assignedClasses = teacherFeeService.getAssignedClasses(effectiveSchoolId);
            List<Long> assignedClassIds = assignedClasses.stream()
                    .map(TeacherClassResponse::getClassId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();

            if (assignedClassIds.isEmpty()) {
                return Page.empty(pageable);
            }

            if (classId != null) {
                List<TeacherClassResponse> matchingClassAssignments = assignedClasses.stream()
                        .filter(a -> Objects.equals(a.getClassId(), classId))
                        .toList();
                if (matchingClassAssignments.isEmpty()) {
                    return Page.empty(pageable);
                }

                Long effectiveSectionId = sectionId;
                boolean hasAllSectionsAccess = matchingClassAssignments.stream().anyMatch(a -> a.getSectionId() == null);
                if (!hasAllSectionsAccess) {
                    List<Long> allowedSectionIds = matchingClassAssignments.stream()
                            .map(TeacherClassResponse::getSectionId)
                            .filter(Objects::nonNull)
                            .distinct()
                            .toList();
                    if (effectiveSectionId != null) {
                        if (!allowedSectionIds.contains(effectiveSectionId)) {
                            return Page.empty(pageable);
                        }
                    } else if (allowedSectionIds.size() == 1) {
                        effectiveSectionId = allowedSectionIds.get(0);
                    }
                }

                students = dueOnly
                        ? studentRepository.findStudentsWithBalance(effectiveSchoolId, safeSearch, classId, effectiveSectionId, pageable)
                        : studentRepository.findBySchoolIdAndSearchAndClassIdAndSectionId(effectiveSchoolId, safeSearch, classId, effectiveSectionId, pageable);
            } else if (assignedClasses.size() == 1) {
                TeacherClassResponse only = assignedClasses.get(0);
                Long effectiveSectionId = sectionId != null ? sectionId : only.getSectionId();
                students = dueOnly
                        ? studentRepository.findStudentsWithBalance(effectiveSchoolId, safeSearch, only.getClassId(), effectiveSectionId, pageable)
                        : studentRepository.findBySchoolIdAndSearchAndClassIdAndSectionId(effectiveSchoolId, safeSearch, only.getClassId(), effectiveSectionId, pageable);
            } else {
                students = dueOnly
                        ? studentRepository.findAssignedStudentsWithBalance(effectiveSchoolId, safeSearch, assignedClassIds, pageable)
                        : studentRepository.findBySchoolIdAndSearchAndClassIdIn(effectiveSchoolId, safeSearch, assignedClassIds, pageable);
            }
        }

        List<Long> studentIds = students.stream().map(Student::getId).collect(Collectors.toList());

        if (studentIds.isEmpty()) {
            return Page.empty(pageable);
        }

        List<StudentFeeAggregation> aggregations = feeDueRepository.aggregateFeesByStudentIds(studentIds);
        Map<Long, StudentFeeAggregation> aggMap = aggregations.stream()
                .collect(Collectors.toMap(StudentFeeAggregation::getStudentId, a -> a));

        List<Long> overdueList = feeDueRepository.findOverdueStudentIds(studentIds, LocalDate.now());
        Set<Long> overdueStudentIds = overdueList != null ? new HashSet<>(overdueList) : Collections.emptySet();

        Map<Long, String> sectionNameMap = sectionRepository != null
                ? sectionRepository.findBySchoolId(effectiveSchoolId).stream()
                        .collect(Collectors.toMap(Section::getId, Section::getName, (a, b) -> a))
                : Collections.emptyMap();

        return students.map(student -> {
            StudentFeeAggregation agg = aggMap.get(student.getId());
            BigDecimal totalFees = agg != null && agg.getTotalFees() != null ? agg.getTotalFees() : BigDecimal.ZERO;
            BigDecimal amountPaid = agg != null && agg.getAmountPaid() != null ? agg.getAmountPaid() : BigDecimal.ZERO;
            BigDecimal discount = agg != null && agg.getDiscountAmount() != null ? agg.getDiscountAmount() : BigDecimal.ZERO;
            BigDecimal settled = amountPaid.add(discount);
            BigDecimal balance = totalFees.subtract(settled).max(BigDecimal.ZERO);

            String derivedStatus = "PENDING";
            if (totalFees.compareTo(BigDecimal.ZERO) > 0 && balance.compareTo(BigDecimal.ZERO) <= 0) {
                derivedStatus = "PAID";
            } else if (balance.compareTo(BigDecimal.ZERO) > 0 && overdueStudentIds.contains(student.getId())) {
                derivedStatus = "OVERDUE";
            } else if (settled.compareTo(BigDecimal.ZERO) > 0) {
                derivedStatus = "PARTIAL";
            }

            String sectionName = student.getSectionId() != null ? sectionNameMap.get(student.getSectionId()) : null;

            return new StudentFeeRecordDTO(
                    String.valueOf(student.getId()),
                    String.valueOf(student.getId()),
                    student.getFirstName() + (student.getLastName() != null && !student.getLastName().isBlank() ? " " + student.getLastName() : ""),
                    student.getAdmissionNo(),
                    student.getSchoolClass() != null ? student.getSchoolClass().getName() : "-",
                    student.getSectionId(),
                    sectionName,
                    null,
                    totalFees,
                    amountPaid,
                    discount,
                    balance,
                    null,
                    derivedStatus
            );
        });
    }

    @Override
    public FeeStatsDTO getFeeStats(Long schoolId, Long classId) {
        return getFeeStats(schoolId, classId, null);
    }

    @Override
    public FeeStatsDTO getFeeStats(Long schoolId, Long classId, Long sectionId) {
        AuthenticatedUser currentUser = authContextService.getCurrentUserOrNull();
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        boolean schoolScope = hasSchoolScope(effectiveSchoolId, currentUser);

        StudentFeeAggregation agg;
        if (schoolScope) {
            if (classId != null) {
                agg = feeDueRepository.aggregateClassAndSectionFeeStats(effectiveSchoolId, List.of(classId), sectionId);
            } else if (sectionId != null) {
                agg = feeDueRepository.aggregateSectionFeeStats(effectiveSchoolId, sectionId);
            } else {
                agg = feeDueRepository.aggregateSchoolFeeStats(effectiveSchoolId);
            }
        } else {
            List<Long> assignedClassIds = teacherFeeService.getAssignedClasses(effectiveSchoolId).stream()
                    .map(TeacherClassResponse::getClassId)
                    .filter(Objects::nonNull)
                    .distinct()
                    .toList();

            if (assignedClassIds.isEmpty()) {
                return new FeeStatsDTO(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0L);
            }

            if (classId != null) {
                if (!assignedClassIds.contains(classId)) {
                    return new FeeStatsDTO(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 0L);
                }
                agg = feeDueRepository.aggregateClassAndSectionFeeStats(effectiveSchoolId, List.of(classId), sectionId);
            } else {
                agg = feeDueRepository.aggregateClassAndSectionFeeStats(effectiveSchoolId, assignedClassIds, sectionId);
            }
        }

        BigDecimal totalExpected = agg != null && agg.getTotalFees() != null ? agg.getTotalFees() : BigDecimal.ZERO;
        BigDecimal totalCollected = agg != null && agg.getAmountPaid() != null ? agg.getAmountPaid() : BigDecimal.ZERO;
        BigDecimal totalDiscount = agg != null && agg.getDiscountAmount() != null ? agg.getDiscountAmount() : BigDecimal.ZERO;
        BigDecimal overdueBalance = totalExpected.subtract(totalCollected).subtract(totalDiscount).max(BigDecimal.ZERO);

        return new FeeStatsDTO(
                totalExpected,
                totalCollected,
                BigDecimal.ZERO,
                overdueBalance,
                0L
        );
    }
}
