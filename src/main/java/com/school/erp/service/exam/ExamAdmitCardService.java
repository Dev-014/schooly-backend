package com.school.erp.service.exam;

import com.school.erp.dto.exam.AdmitCardPreviewResponse;
import com.school.erp.dto.exam.AdmitCardRosterItemResponse;
import com.school.erp.dto.exam.AdmitCardStatsResponse;
import com.school.erp.dto.exam.GenerateAdmitCardRequest;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.academic.Section;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.exam.ExamAdmitCard;
import com.school.erp.entity.exam.ExamApplicability;
import com.school.erp.entity.exam.ExamSchedule;
import com.school.erp.entity.exam.ExamSetup;
import com.school.erp.entity.finance.FeeDue;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.repository.academic.SectionRepository;
import com.school.erp.repository.finance.FeeDueRepository;
import com.school.erp.repository.finance.StudentFeeAggregation;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.exam.ExamAdmitCardRepository;
import com.school.erp.repository.exam.ExamApplicabilityRepository;
import com.school.erp.repository.exam.ExamScheduleRepository;
import com.school.erp.repository.exam.ExamSetupRepository;
import com.school.erp.security.AuthContextService;
import com.school.erp.service.notification.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class ExamAdmitCardService {

    private final AuthContextService authContextService;
    private final ExamAdmitCardRepository examAdmitCardRepository;
    private final ExamApplicabilityRepository examApplicabilityRepository;
    private final ExamSetupRepository examSetupRepository;
    private final ExamScheduleRepository examScheduleRepository;
    private final StudentRepository studentRepository;
    private final SchoolRepository schoolRepository;
    private final SectionRepository sectionRepository;
    private final FeeDueRepository feeDueRepository;

    @Autowired(required = false)
    private NotificationService notificationService;

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("hh:mm a");

    /**
     * Resolves the fee-clearance cutoff date for an exam:
     * earliest scheduled exam date for the class (if available), then term start date, then today.
     */
    @Transactional(readOnly = true)
    public LocalDate resolveExamFeeCutoffDate(Long schoolId, ExamSetup setup, Long classId) {
        if (setup != null && schoolId != null && classId != null) {
            List<ExamSchedule> schedules = examScheduleRepository
                    .findBySchoolIdAndExamSetupIdAndSchoolClassIdOrderByExamDateAscStartTimeAsc(
                            schoolId, setup.getId(), classId);
            if (schedules != null && !schedules.isEmpty() && schedules.get(0).getExamDate() != null) {
                return schedules.get(0).getExamDate();
            }
        }
        if (setup != null && setup.getTerm() != null && setup.getTerm().getStartDate() != null) {
            return setup.getTerm().getStartDate();
        }
        return LocalDate.now();
    }

    /**
     * Returns true when the student has NO unpaid fee dues with due_date <= examCutoffDate.
     * Future installments due after the exam do not block the admit card.
     */
    @Transactional(readOnly = true)
    public boolean isStudentFeesPaid(Long schoolId, Long studentId) {
        return isStudentFeesPaidForExam(schoolId, studentId, null);
    }

    @Transactional(readOnly = true)
    public boolean isStudentFeesPaidForExam(Long schoolId, Long studentId, Long examSetupId) {
        if (schoolId == null || studentId == null) {
            return false;
        }
        LocalDate cutoffDate = LocalDate.now();
        if (examSetupId != null) {
            ExamSetup setup = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId).orElse(null);
            Student student = studentRepository.findById(studentId).orElse(null);
            Long classId = (student != null && student.getSchoolClass() != null) ? student.getSchoolClass().getId() : null;
            cutoffDate = resolveExamFeeCutoffDate(schoolId, setup, classId);
        }
        List<FeeDue> dues = feeDueRepository.findByStudentIdAndSchoolIdOrderByDueDateAsc(studentId, schoolId);
        if (dues == null || dues.isEmpty()) {
            return true;
        }
        for (FeeDue due : dues) {
            if (due.getDueDate() == null || due.getDueDate().isAfter(cutoffDate)) {
                continue;
            }
            BigDecimal amount = due.getAmount() != null ? due.getAmount() : BigDecimal.ZERO;
            BigDecimal paid = due.getPaidAmount() != null ? due.getPaidAmount() : BigDecimal.ZERO;
            BigDecimal discount = due.getDiscountAmount() != null ? due.getDiscountAmount() : BigDecimal.ZERO;
            if (amount.subtract(paid).subtract(discount).compareTo(BigDecimal.ZERO) > 0) {
                return false;
            }
        }
        return true;
    }

    /**
     * Batch-computes the set of student IDs with NO unpaid fee dues on or before the exam cutoff date.
     */
    private Set<Long> findPaidStudentIds(Long schoolId, ExamSetup setup, List<Student> students) {
        if (students == null || students.isEmpty()) {
            return Collections.emptySet();
        }
        Map<Long, List<Long>> studentIdsByClass = new HashMap<>();
        for (Student s : students) {
            if (s.getId() == null) continue;
            Long cId = s.getSchoolClass() != null ? s.getSchoolClass().getId() : -1L;
            studentIdsByClass.computeIfAbsent(cId, k -> new ArrayList<>()).add(s.getId());
        }
        Set<Long> eligibleIds = new HashSet<>();
        for (Map.Entry<Long, List<Long>> entry : studentIdsByClass.entrySet()) {
            Long classId = entry.getKey() == -1L ? null : entry.getKey();
            List<Long> ids = entry.getValue();
            LocalDate cutoffDate = resolveExamFeeCutoffDate(schoolId, setup, classId);
            List<Long> blockedList = feeDueRepository.findStudentIdsWithUnpaidDueOnOrBefore(ids, cutoffDate);
            Set<Long> blockedSet = blockedList != null ? new HashSet<>(blockedList) : Collections.emptySet();
            for (Long id : ids) {
                if (!blockedSet.contains(id)) {
                    eligibleIds.add(id);
                }
            }
        }
        return eligibleIds;
    }

    /**
     * Automatically creates/generates admit cards for all applicable exams where the student has no unpaid pre-exam fees.
     * Safe to invoke after any successful fee payment settlement.
     */
    @Transactional
    public int autoGenerateForStudentIfFeesPaid(Long schoolId, Long studentId) {
        Student student = studentRepository.findById(studentId).orElse(null);
        if (student == null || student.getSchoolClass() == null || student.getSchool() == null
                || !Objects.equals(student.getSchool().getId(), schoolId)) {
            return 0;
        }
        School school = student.getSchool();
        Section section = student.getSectionId() != null
                ? sectionRepository.findById(student.getSectionId()).orElse(null)
                : null;

        List<ExamSetup> setups = examSetupRepository.findBySchoolIdOrderByOrderNoAsc(schoolId);
        if (setups == null || setups.isEmpty()) {
            return 0;
        }

        int generatedCount = 0;
        for (ExamSetup setup : setups) {
            if (!isStudentFeesPaidForExam(schoolId, studentId, setup.getId())) {
                continue;
            }
            List<ExamApplicability> applicabilities = examApplicabilityRepository
                    .findBySchoolIdAndExamSetupId(schoolId, setup.getId());
            if (!applicabilities.isEmpty()) {
                boolean applicable = applicabilities.stream().anyMatch(app ->
                        app.getSchoolClass().getId().equals(student.getSchoolClass().getId())
                                && (app.getSection() == null || student.getSectionId() == null
                                || app.getSection().getId().equals(student.getSectionId())));
                if (!applicable) {
                    continue;
                }
            }

            Optional<ExamAdmitCard> existingOpt = examAdmitCardRepository
                    .findBySchoolIdAndExamSetupIdAndStudentId(schoolId, setup.getId(), studentId);
            ExamAdmitCard card = existingOpt.orElse(null);
            boolean newlyIssued = false;
            if (card == null) {
                card = new ExamAdmitCard();
                card.setSchool(school);
                card.setExamSetup(setup);
                card.setStudent(student);
                card.setSchoolClass(student.getSchoolClass());
                card.setSection(section);
                card.setRollNumber(student.getRollNumber());
                card.setCardNumber(buildCardNumber(schoolId, setup.getId(), student));
                card.setStatus("GENERATED");
                card.setGeneratedAt(LocalDateTime.now());
                newlyIssued = true;
            } else if ("PENDING".equalsIgnoreCase(card.getStatus())) {
                card.setStatus("GENERATED");
                card.setGeneratedAt(LocalDateTime.now());
                if (card.getCardNumber() == null) {
                    card.setCardNumber(buildCardNumber(schoolId, setup.getId(), student));
                }
                newlyIssued = true;
            }

            if (newlyIssued) {
                ExamAdmitCard saved = examAdmitCardRepository.save(card);
                generatedCount++;
                if (notificationService != null) {
                    try {
                        notificationService.notifyStudentAndParents(
                                schoolId,
                                student,
                                NotificationType.EXAM_ADMIT_CARD_READY,
                                NotificationPriority.HIGH,
                                "Admit Card Ready",
                                "Fees paid! Admit card for " + student.getName() + " (" + setup.getName() + ") is now ready.",
                                "/exams/admit-cards",
                                "Download Admit Card",
                                "EXAM_ADMIT_CARD",
                                String.valueOf(saved.getId()),
                                Map.of(
                                        "admitCardId", saved.getId() != null ? saved.getId() : 0L,
                                        "cardNumber", saved.getCardNumber() != null ? saved.getCardNumber() : "",
                                        "examSetupId", setup.getId(),
                                        "examName", setup.getName(),
                                        "studentId", student.getId()
                                )
                        );
                    } catch (Exception ex) {
                        log.warn("Failed to notify student {} about auto-generated admit card: {}", studentId, ex.getMessage());
                    }
                }
            }
        }
        return generatedCount;
    }

    private String buildCardNumber(Long schoolId, Long examSetupId, Student student) {
        String identifier = (student.getAdmissionNo() != null && !student.getAdmissionNo().isBlank())
                ? student.getAdmissionNo()
                : String.valueOf(student.getId());
        return "AC-" + schoolId + "-" + examSetupId + "-" + identifier;
    }

    @Transactional
    public Page<AdmitCardRosterItemResponse> filterAdmitCards(
            Long rawSchoolId,
            Long examSetupId,
            Long classId,
            Long sectionId,
            String status,
            Pageable pageable) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        // Ensure student entries are synced in admit card table
        if (examSetupId != null) {
            if (classId != null) {
                syncRosterForClass(schoolId, examSetupId, classId, sectionId);
            } else {
                syncRosterForSchool(schoolId, examSetupId);
            }
        }

        Page<ExamAdmitCard> page = examAdmitCardRepository.filterAdmitCards(
                schoolId, examSetupId, classId, sectionId, status, pageable);

        return page.map(this::mapToRosterItem);
    }

    @Transactional(readOnly = true)
    public Long resolveDefaultExamSetupId(Long rawSchoolId, Student student) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        List<ExamSetup> setups = examSetupRepository.findBySchoolIdOrderByOrderNoAsc(schoolId);
        if (setups.isEmpty()) {
            throw new ResourceNotFoundException("No examinations have been configured yet");
        }
        if (student.getSchoolClass() != null) {
            Long classId = student.getSchoolClass().getId();
            for (ExamSetup setup : setups) {
                if (!examScheduleRepository
                        .findBySchoolIdAndExamSetupIdAndSchoolClassIdOrderByExamDateAscStartTimeAsc(
                                schoolId, setup.getId(), classId).isEmpty()) {
                    return setup.getId();
                }
            }
        }
        return setups.get(0).getId();
    }

    @Transactional(readOnly = true)
    public AdmitCardPreviewResponse getPreview(Long rawSchoolId, Long examSetupId, Long studentId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new ResourceNotFoundException("Student not found with id: " + studentId));

        ExamSetup setup = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Exam setup not found with id: " + examSetupId));

        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found with id: " + schoolId));

        Optional<ExamAdmitCard> admitCardOpt = examAdmitCardRepository
                .findBySchoolIdAndExamSetupIdAndStudentId(schoolId, examSetupId, studentId);

        // Retrieve schedules for student's class & section
        List<ExamSchedule> schedules = examScheduleRepository
                .findBySchoolIdAndExamSetupIdAndSchoolClassIdOrderByExamDateAscStartTimeAsc(
                        schoolId, examSetupId, student.getSchoolClass().getId())
                .stream()
                .filter(s -> s.getSection() == null
                        || student.getSectionId() == null
                        || s.getSection().getId().equals(student.getSectionId()))
                .collect(Collectors.toList());

        List<AdmitCardPreviewResponse.AdmitCardScheduleItem> scheduleItems = schedules.stream()
                .map(s -> AdmitCardPreviewResponse.AdmitCardScheduleItem.builder()
                        .subjectName(s.getSubject().getName())
                        .subjectCode(s.getSubject().getCode())
                        .date(s.getExamDate())
                        .startTime(s.getStartTime())
                        .endTime(s.getEndTime())
                        .formattedTime(s.getStartTime().format(TIME_FORMATTER))
                        .roomNumber(s.getRoomNumber())
                        .build())
                .collect(Collectors.toList());

        String sectionName = "";
        if (student.getSectionId() != null) {
            sectionName = sectionRepository.findById(student.getSectionId())
                    .map(Section::getName)
                    .orElse("");
        }

        String gradeAndSec = student.getSchoolClass().getName();
        if (!sectionName.isBlank()) {
            gradeAndSec += " - " + sectionName;
        }

        String fatherOrGuardian = (student.getFatherName() != null && !student.getFatherName().isBlank())
                ? student.getFatherName()
                : student.getGuardianName();

        return AdmitCardPreviewResponse.builder()
                .schoolName(school.getName() != null ? school.getName().toUpperCase() : "SCHOLAR SLATE INTERNATIONAL")
                .schoolCode(school.getCode())
                .examName(setup.getName() != null ? setup.getName().toUpperCase() : "ANNUAL EXAMINATION 2024")
                .termName(setup.getTerm() != null ? setup.getTerm().getName() : "")
                .candidateName(student.getName() != null ? student.getName().toUpperCase() : "")
                .rollNumber(student.getRollNumber() != null ? student.getRollNumber() : String.valueOf(student.getId()))
                .admissionNo(student.getAdmissionNo())
                .gradeAndSection(gradeAndSec)
                .fatherName(fatherOrGuardian)
                .dateOfBirth(student.getDateOfBirth())
                .photoUrl(student.getPhotoUrl())
                .verificationStatus("VERIFIED")
                .status(admitCardOpt.map(ExamAdmitCard::getStatus).orElse("PENDING"))
                .generatedAt(admitCardOpt.map(ExamAdmitCard::getGeneratedAt).orElse(null))
                .releasedAt(admitCardOpt.map(ExamAdmitCard::getReleasedAt).orElse(null))
                .cardNumber(admitCardOpt.map(ExamAdmitCard::getCardNumber).orElse("AC-" + student.getRollNumber()))
                .templateName(admitCardOpt.map(ExamAdmitCard::getTemplateName).orElse("STANDARD"))
                .schedule(scheduleItems)
                .build();
    }

    @Transactional
    public List<AdmitCardRosterItemResponse> generateAdmitCards(Long rawSchoolId, GenerateAdmitCardRequest request) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        ExamSetup setup = examSetupRepository.findByIdAndSchoolId(request.getExamSetupId(), schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Exam setup not found with id: " + request.getExamSetupId()));

        List<Student> studentsToProcess;
        if (request.getStudentIds() != null && !request.getStudentIds().isEmpty()) {
            studentsToProcess = studentRepository.findAllById(request.getStudentIds()).stream()
                    .filter(s -> s.getSchool().getId().equals(schoolId))
                    .collect(Collectors.toList());
        } else if (request.getClassId() != null) {
            studentsToProcess = (request.getSectionId() != null)
                    ? studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(schoolId, request.getClassId(), request.getSectionId())
                    : studentRepository.findBySchoolIdAndSchoolClassId(schoolId, request.getClassId());
        } else {
            throw new BadRequestException("Either studentIds or classId must be provided for admit card generation");
        }

        List<ExamApplicability> applicabilities = examApplicabilityRepository.findBySchoolIdAndExamSetupId(schoolId, setup.getId());
        if (!applicabilities.isEmpty()) {
            studentsToProcess = studentsToProcess.stream()
                    .filter(s -> s.getSchoolClass() != null && applicabilities.stream().anyMatch(a ->
                            a.getSchoolClass().getId().equals(s.getSchoolClass().getId()) &&
                            (a.getSection() == null || s.getSectionId() == null || a.getSection().getId().equals(s.getSectionId()))))
                    .collect(Collectors.toList());
        }

        Set<Long> paidStudentIds = findPaidStudentIds(schoolId, setup, studentsToProcess);
        studentsToProcess = studentsToProcess.stream()
                .filter(s -> paidStudentIds.contains(s.getId()))
                .collect(Collectors.toList());
        if (studentsToProcess.isEmpty()) {
            throw new BadRequestException("Admit card cannot be generated while fees due on or before the exam date remain unpaid.");
        }

        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found with id: " + schoolId));

        Map<Long, ExamAdmitCard> existingCardsByStudentId = examAdmitCardRepository
                .findBySchoolIdAndExamSetupId(schoolId, setup.getId()).stream()
                .filter(c -> c.getStudent() != null && c.getStudent().getId() != null)
                .collect(Collectors.toMap(c -> c.getStudent().getId(), c -> c, (a, b) -> a));

        Set<Long> sectionIds = studentsToProcess.stream()
                .map(Student::getSectionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, com.school.erp.entity.academic.Section> sectionMap = new HashMap<>();
        if (!sectionIds.isEmpty()) {
            sectionRepository.findAllById(sectionIds).forEach(sec -> sectionMap.put(sec.getId(), sec));
        }

        List<ExamAdmitCard> cardsToSave = studentsToProcess.stream().map(student -> {
            ExamAdmitCard card = existingCardsByStudentId.get(student.getId());
            if (card == null) {
                card = new ExamAdmitCard();
                card.setSchool(school);
                card.setExamSetup(setup);
                card.setStudent(student);
                card.setSchoolClass(student.getSchoolClass());
                if (student.getSectionId() != null) {
                    card.setSection(sectionMap.get(student.getSectionId()));
                }
                card.setRollNumber(student.getRollNumber());
            }

            card.setStatus("GENERATED");
            card.setGeneratedAt(LocalDateTime.now());
            if (card.getCardNumber() == null) {
                String identifier = (student.getAdmissionNo() != null && !student.getAdmissionNo().isBlank())
                        ? student.getAdmissionNo()
                        : String.valueOf(student.getId());
                card.setCardNumber("AC-" + schoolId + "-" + setup.getId() + "-" + identifier);
            }
            if (request.getTemplateName() != null) {
                card.setTemplateName(request.getTemplateName());
            }
            return card;
        }).collect(Collectors.toList());

        List<ExamAdmitCard> savedCards = examAdmitCardRepository.saveAll(cardsToSave);

        if (notificationService != null) {
            for (ExamAdmitCard saved : savedCards) {
                Student student = saved.getStudent();
                notificationService.notifyStudentAndParents(
                        schoolId,
                        student,
                        NotificationType.EXAM_ADMIT_CARD_READY,
                        NotificationPriority.HIGH,
                        "Admit Card Ready",
                        "Admit card for " + student.getName() + " (" + setup.getName() + ") is ready.",
                        "/exams/admit-cards",
                        "Download Admit Card",
                        "EXAM_ADMIT_CARD",
                        String.valueOf(saved.getId()),
                        Map.of(
                                "admitCardId", saved.getId() != null ? saved.getId() : 0L,
                                "cardNumber", saved.getCardNumber(),
                                "examSetupId", setup.getId(),
                                "examName", setup.getName(),
                                "studentId", student.getId()
                        )
                );
            }
        }

        return savedCards.stream().map(this::mapToRosterItem).collect(Collectors.toList());
    }

    @Transactional
    public int releaseAllCards(Long rawSchoolId, Long examSetupId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);
        ExamSetup setup = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Exam setup not found with id: " + examSetupId));

        int released = examAdmitCardRepository.releaseAllGeneratedCards(schoolId, setup.getId(), LocalDateTime.now());

        if (released > 0 && notificationService != null) {
            List<ExamAdmitCard> cards = examAdmitCardRepository.findBySchoolIdAndExamSetupId(schoolId, setup.getId());
            for (ExamAdmitCard card : cards) {
                if (card.getStudent() != null) {
                    notificationService.notifyStudentAndParents(
                            schoolId,
                            card.getStudent(),
                            NotificationType.EXAM_ADMIT_CARD_READY,
                            NotificationPriority.HIGH,
                            "Admit Card Released",
                            "Admit card for " + card.getStudent().getName() + " (" + setup.getName() + ") is released.",
                            "/exams/admit-cards",
                            "View Admit Card",
                            "EXAM_ADMIT_CARD",
                            String.valueOf(card.getId()),
                            Map.of(
                                    "admitCardId", card.getId(),
                                    "examSetupId", setup.getId(),
                                    "examName", setup.getName(),
                                    "studentId", card.getStudent().getId()
                            )
                    );
                }
            }
        }

        return released;
    }

    @Transactional
    public AdmitCardStatsResponse getStats(Long rawSchoolId, Long examSetupId) {
        return getStats(rawSchoolId, examSetupId, null);
    }

    @Transactional
    public AdmitCardStatsResponse getStats(Long rawSchoolId, Long examSetupId, Long classId) {
        Long schoolId = authContextService.resolveSchoolId(rawSchoolId);

        if (examSetupId != null) {
            if (classId != null) {
                syncRosterForClass(schoolId, examSetupId, classId, null);
            } else {
                syncRosterForSchool(schoolId, examSetupId);
            }
        }

        long total;
        long generated;
        long pending;
        long released;

        if (classId != null) {
            total = examAdmitCardRepository.countBySchoolIdAndExamSetupIdAndSchoolClassId(schoolId, examSetupId, classId);
            generated = examAdmitCardRepository.countBySchoolIdAndExamSetupIdAndSchoolClassIdAndStatus(schoolId, examSetupId, classId, "GENERATED");
            pending = examAdmitCardRepository.countBySchoolIdAndExamSetupIdAndSchoolClassIdAndStatus(schoolId, examSetupId, classId, "PENDING");
            released = examAdmitCardRepository.countBySchoolIdAndExamSetupIdAndSchoolClassIdAndStatus(schoolId, examSetupId, classId, "RELEASED");
        } else {
            total = examAdmitCardRepository.countBySchoolIdAndExamSetupId(schoolId, examSetupId);
            generated = examAdmitCardRepository.countBySchoolIdAndExamSetupIdAndStatus(schoolId, examSetupId, "GENERATED");
            pending = examAdmitCardRepository.countBySchoolIdAndExamSetupIdAndStatus(schoolId, examSetupId, "PENDING");
            released = examAdmitCardRepository.countBySchoolIdAndExamSetupIdAndStatus(schoolId, examSetupId, "RELEASED");
        }

        return AdmitCardStatsResponse.builder()
                .totalStudents(total)
                .generatedCount(generated)
                .pendingCount(pending)
                .releasedCount(released)
                .build();
    }

    private void syncRosterForSchool(Long schoolId, Long examSetupId) {
        ExamSetup setup = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId).orElse(null);
        if (setup == null) return;

        List<ExamApplicability> applicabilities = examApplicabilityRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId);
        List<Student> students;

        if (!applicabilities.isEmpty()) {
            students = new java.util.ArrayList<>();
            for (ExamApplicability app : applicabilities) {
                Long cId = app.getSchoolClass().getId();
                if (app.getSection() != null) {
                    students.addAll(studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(schoolId, cId, app.getSection().getId()));
                } else {
                    students.addAll(studentRepository.findBySchoolIdAndSchoolClassId(schoolId, cId));
                }
            }
            students = students.stream().distinct().collect(Collectors.toList());

            // Purge admit card records for students whose class/section is no longer applicable
            List<ExamAdmitCard> existingCards = examAdmitCardRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId);
            for (ExamAdmitCard card : existingCards) {
                boolean isStillApplicable = applicabilities.stream().anyMatch(app ->
                        app.getSchoolClass().getId().equals(card.getSchoolClass().getId()) &&
                        (app.getSection() == null || card.getSection() == null || app.getSection().getId().equals(card.getSection().getId())));
                if (!isStillApplicable) {
                    examAdmitCardRepository.delete(card);
                }
            }
        } else {
            // If no explicit applicabilities are configured, scope the roster to classes/sections
            // that actually have scheduled papers so unrelated students don't show "no exam scheduled".
            List<ExamSchedule> schedules = examScheduleRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId);
            if (!schedules.isEmpty()) {
                students = new java.util.ArrayList<>();
                Set<String> seenScopes = new HashSet<>();
                for (ExamSchedule sc : schedules) {
                    if (sc.getSchoolClass() == null || sc.getSchoolClass().getId() == null) continue;
                    Long cId = sc.getSchoolClass().getId();
                    Long sId = sc.getSection() != null ? sc.getSection().getId() : null;
                    String scopeKey = cId + ":" + (sId != null ? sId : "ALL");
                    if (!seenScopes.add(scopeKey)) continue;
                    if (sId != null) {
                        students.addAll(studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(schoolId, cId, sId));
                    } else {
                        students.addAll(studentRepository.findBySchoolIdAndSchoolClassId(schoolId, cId));
                    }
                }
                students = students.stream().distinct().collect(Collectors.toList());
            } else {
                students = studentRepository.findBySchoolId(schoolId);
            }
        }

        syncStudentsToRoster(setup, students);
    }

    private void syncRosterForClass(Long schoolId, Long examSetupId, Long classId, Long sectionId) {
        ExamSetup setup = examSetupRepository.findByIdAndSchoolId(examSetupId, schoolId).orElse(null);
        if (setup == null) return;

        List<ExamApplicability> applicabilities = examApplicabilityRepository.findBySchoolIdAndExamSetupId(schoolId, examSetupId);
        if (!applicabilities.isEmpty()) {
            boolean isApplicable = applicabilities.stream().anyMatch(app ->
                    app.getSchoolClass().getId().equals(classId) &&
                    (app.getSection() == null || sectionId == null || app.getSection().getId().equals(sectionId)));
            if (!isApplicable) {
                List<ExamAdmitCard> cardsToDelete = examAdmitCardRepository.findBySchoolIdAndExamSetupIdAndSchoolClassId(schoolId, examSetupId, classId);
                if (!cardsToDelete.isEmpty()) {
                    examAdmitCardRepository.deleteAll(cardsToDelete);
                }
                return;
            }
        }

        List<Student> students = (sectionId != null)
                ? studentRepository.findBySchoolIdAndSchoolClassIdAndSectionId(schoolId, classId, sectionId)
                : studentRepository.findBySchoolIdAndSchoolClassId(schoolId, classId);
        syncStudentsToRoster(setup, students);
    }

    private void syncStudentsToRoster(ExamSetup setup, List<Student> students) {
        if (students == null || students.isEmpty()) {
            return;
        }
        Long schoolId = setup.getSchool().getId();
        School school = setup.getSchool();

        Map<Long, ExamAdmitCard> existingByStudentId = examAdmitCardRepository
                .findBySchoolIdAndExamSetupId(schoolId, setup.getId()).stream()
                .filter(c -> c.getStudent() != null && c.getStudent().getId() != null)
                .collect(Collectors.toMap(c -> c.getStudent().getId(), c -> c, (a, b) -> a));

        Set<Long> sectionIds = students.stream()
                .map(Student::getSectionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, com.school.erp.entity.academic.Section> sectionMap = new HashMap<>();
        if (!sectionIds.isEmpty()) {
            sectionRepository.findAllById(sectionIds).forEach(sec -> sectionMap.put(sec.getId(), sec));
        }

        Set<Long> paidStudentIds = findPaidStudentIds(schoolId, setup, students);

        List<ExamAdmitCard> toSave = new ArrayList<>();
        List<ExamAdmitCard> toDelete = new ArrayList<>();
        for (Student student : students) {
            if (student.getSchoolClass() == null) {
                continue;
            }
            boolean isPaid = paidStudentIds.contains(student.getId());
            ExamAdmitCard card = existingByStudentId.get(student.getId());

            if (!isPaid) {
                // Fees not paid: admit card must not appear
                if (card != null) {
                    toDelete.add(card);
                }
                continue;
            }

            if (card == null) {
                card = new ExamAdmitCard();
                card.setSchool(school);
                card.setExamSetup(setup);
                card.setStudent(student);
                card.setSchoolClass(student.getSchoolClass());
                if (student.getSectionId() != null) {
                    card.setSection(sectionMap.get(student.getSectionId()));
                }
                card.setRollNumber(student.getRollNumber());
                card.setCardNumber(buildCardNumber(schoolId, setup.getId(), student));
                card.setStatus("GENERATED");
                card.setGeneratedAt(LocalDateTime.now());
                toSave.add(card);
            } else {
                boolean changed = false;
                if ("PENDING".equalsIgnoreCase(card.getStatus())) {
                    card.setStatus("GENERATED");
                    card.setGeneratedAt(LocalDateTime.now());
                    if (card.getCardNumber() == null) {
                        card.setCardNumber(buildCardNumber(schoolId, setup.getId(), student));
                    }
                    changed = true;
                }
                if (card.getSchoolClass() == null || !card.getSchoolClass().getId().equals(student.getSchoolClass().getId())) {
                    card.setSchoolClass(student.getSchoolClass());
                    changed = true;
                }
                Long cardSecId = card.getSection() != null ? card.getSection().getId() : null;
                if (!java.util.Objects.equals(cardSecId, student.getSectionId())) {
                    card.setSection(student.getSectionId() != null ? sectionMap.get(student.getSectionId()) : null);
                    changed = true;
                }
                if (student.getRollNumber() != null && !student.getRollNumber().equals(card.getRollNumber())) {
                    card.setRollNumber(student.getRollNumber());
                    changed = true;
                }
                if (changed) {
                    toSave.add(card);
                }
            }
        }
        if (!toDelete.isEmpty()) {
            examAdmitCardRepository.deleteAll(toDelete);
        }
        if (!toSave.isEmpty()) {
            examAdmitCardRepository.saveAll(toSave);
        }
    }

    private AdmitCardRosterItemResponse mapToRosterItem(ExamAdmitCard card) {
        String sectionName = "";
        if (card.getSection() != null) {
            sectionName = card.getSection().getName();
        } else if (card.getStudent().getSectionId() != null) {
            sectionName = sectionRepository.findById(card.getStudent().getSectionId())
                    .map(Section::getName)
                    .orElse("");
        }

        return AdmitCardRosterItemResponse.builder()
                .id(card.getId())
                .studentId(card.getStudent().getId())
                .studentName(card.getStudent().getName())
                .rollNumber(card.getRollNumber() != null ? card.getRollNumber() : card.getStudent().getRollNumber())
                .admissionNo(card.getStudent().getAdmissionNo())
                .classId(card.getSchoolClass().getId())
                .className(card.getSchoolClass().getName())
                .sectionId(card.getSection() != null ? card.getSection().getId() : card.getStudent().getSectionId())
                .sectionName(sectionName)
                .status(card.getStatus())
                .cardNumber(card.getCardNumber())
                .generatedAt(card.getGeneratedAt())
                .releasedAt(card.getReleasedAt())
                .build();
    }
}
