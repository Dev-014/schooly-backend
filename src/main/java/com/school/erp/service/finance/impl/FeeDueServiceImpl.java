package com.school.erp.service.finance.impl;

import com.school.erp.dto.payment.FeeDueResponse;
import com.school.erp.dto.payment.FeeGenerationPreviewRequest;
import com.school.erp.dto.payment.FeeGenerationPreviewResponse;
import com.school.erp.dto.payment.FeeGenerationConfirmRequest;
import com.school.erp.repository.finance.FeeDueRepository;
import com.school.erp.repository.finance.FeeCategoryRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.finance.FeeGenerationBatchRepository;
import com.school.erp.service.finance.FeeDueService;
import com.school.erp.service.notification.NotificationService;
import com.school.erp.entity.finance.FeeDue;
import com.school.erp.entity.finance.FeeCategory;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.finance.FeeStructure;
import com.school.erp.entity.finance.FeeStructureItem;
import com.school.erp.entity.finance.CollectionPlan;
import com.school.erp.entity.finance.CollectionPlanItem;
import com.school.erp.entity.finance.StudentFeeStructure;
import com.school.erp.entity.finance.FeeGenerationBatch;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.repository.finance.FeeStructureRepository;
import com.school.erp.repository.finance.StudentFeeStructureRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class FeeDueServiceImpl implements FeeDueService {

    private final FeeDueRepository feeDueRepository;
    private final FeeCategoryRepository feeCategoryRepository;
    private final SchoolRepository schoolRepository;
    private final StudentRepository studentRepository;
    private final FeeStructureRepository feeStructureRepository;
    private final StudentFeeStructureRepository studentFeeStructureRepository;
    private final FeeGenerationBatchRepository feeGenerationBatchRepository;

    @Autowired(required = false)
    private NotificationService notificationService;

    public FeeDueServiceImpl(FeeDueRepository feeDueRepository, FeeCategoryRepository feeCategoryRepository, SchoolRepository schoolRepository, StudentRepository studentRepository, FeeStructureRepository feeStructureRepository, StudentFeeStructureRepository studentFeeStructureRepository, FeeGenerationBatchRepository feeGenerationBatchRepository) {
        this.feeDueRepository = feeDueRepository;
        this.feeCategoryRepository = feeCategoryRepository;
        this.schoolRepository = schoolRepository;
        this.studentRepository = studentRepository;
        this.feeStructureRepository = feeStructureRepository;
        this.studentFeeStructureRepository = studentFeeStructureRepository;
        this.feeGenerationBatchRepository = feeGenerationBatchRepository;
    }

    @Override
    public List<FeeDueResponse> getStudentDues(Long studentId, Long schoolId, List<String> statuses) {
        List<com.school.erp.entity.finance.FeeDue> dues;
        try {
            if (statuses == null || statuses.isEmpty()) {
                dues = feeDueRepository.findByStudentIdAndSchoolIdOrderByDueDateAsc(studentId, schoolId);
            } else {
                dues = feeDueRepository.findByStudentIdAndSchoolIdAndStatusInOrderByDueDateAsc(studentId, schoolId, statuses);
            }
        } catch (Exception e) {
            e.printStackTrace();
            throw new RuntimeException("Database error fetching dues: " + e.getMessage(), e);
        }

        return dues.stream().map(due -> {
            try {
                return mapToFeeDueResponse(due);
            } catch (Exception e) {
                e.printStackTrace();
                return null;
            }
        }).filter(java.util.Objects::nonNull).collect(Collectors.toList());
    }

    private FeeDueResponse mapToFeeDueResponse(FeeDue due) {
        Long categoryId = null;
        String categoryName = null;

        if (due.getFeeCategory() != null) {
            categoryId = due.getFeeCategory().getId();
            categoryName = due.getFeeCategory().getName();
        } else if (due.getFeeStructure() != null && due.getFeeStructure().getItems() != null && !due.getFeeStructure().getItems().isEmpty()) {
            FeeCategory resolvedCat = due.getFeeStructure().getItems().stream()
                    .filter(it -> Boolean.TRUE.equals(it.getIsPartOfCollectionPlan()) && it.getFeeCategory() != null)
                    .sorted((a, b) -> (b.getAmount() != null ? b.getAmount() : BigDecimal.ZERO)
                            .compareTo(a.getAmount() != null ? a.getAmount() : BigDecimal.ZERO))
                    .map(FeeStructureItem::getFeeCategory)
                    .findFirst()
                    .orElseGet(() -> due.getFeeStructure().getItems().get(0).getFeeCategory());
            if (resolvedCat != null) {
                categoryId = resolvedCat.getId();
                categoryName = resolvedCat.getName();
            }
        }

        if (categoryId == null && due.getSchool() != null && due.getSchool().getId() != null) {
            try {
                List<FeeCategory> schoolCats = feeCategoryRepository.findBySchoolId(due.getSchool().getId());
                if (schoolCats != null && !schoolCats.isEmpty()) {
                    FeeCategory tuitionCat = schoolCats.stream()
                            .filter(c -> c.getName() != null && c.getName().toLowerCase().contains("tuition"))
                            .findFirst()
                            .orElse(schoolCats.get(0));
                    categoryId = tuitionCat.getId();
                    if (categoryName == null || categoryName.isBlank() || "Unknown".equalsIgnoreCase(categoryName)) {
                        categoryName = tuitionCat.getName();
                    }
                }
            } catch (Exception ignored) {
            }
        }

        String termName = due.getTermName();
        if (due.getCollectionPlanItem() != null && due.getCollectionPlanItem().getLabel() != null && !due.getCollectionPlanItem().getLabel().isBlank()) {
            termName = due.getCollectionPlanItem().getLabel();
        } else if (Boolean.TRUE.equals(due.getIsAdHoc()) || "Ad-Hoc".equalsIgnoreCase(termName) || "AdHoc".equalsIgnoreCase(termName)) {
            termName = "Additional Fee";
        } else if (termName == null || termName.isBlank() || (categoryName != null && termName.equalsIgnoreCase(categoryName))) {
            termName = "Annual";
        }

        if (categoryName == null || categoryName.isBlank() || "Unknown".equalsIgnoreCase(categoryName) || (termName != null && categoryName.equalsIgnoreCase(termName))) {
            categoryName = "Tuition Fee";
        }

        BigDecimal paid = due.getPaidAmount() != null ? due.getPaidAmount() : BigDecimal.ZERO;
        BigDecimal discount = due.getDiscountAmount() != null ? due.getDiscountAmount() : BigDecimal.ZERO;
        String status = due.getStatus();
        if (due.getAmount() != null && paid.add(discount).compareTo(due.getAmount()) >= 0) {
            status = "PAID";
        }

        return new FeeDueResponse(
                due.getId(),
                due.getTitle(),
                due.getAmount(),
                paid,
                discount,
                due.getDueDate(),
                status,
                categoryId,
                categoryName,
                termName
        );
    }

    @Override
    @Transactional
    public FeeDueResponse applyDiscount(Long studentId, Long dueId, Long schoolId, com.school.erp.dto.payment.ApplyDiscountRequest request) {
        com.school.erp.entity.finance.FeeDue due = feeDueRepository.findById(dueId)
                .orElseThrow(() -> new RuntimeException("Fee due not found"));

        if (!due.getStudent().getId().equals(studentId) || !due.getSchool().getId().equals(schoolId)) {
            throw new RuntimeException("Fee due does not belong to the student/school");
        }

        if (due.getPaidAmount().add(request.discountAmount()).compareTo(due.getAmount()) > 0) {
            throw new RuntimeException("Discount exceeds the remaining amount due");
        }

        due.setDiscountAmount(request.discountAmount());
        
        if (due.getPaidAmount().add(due.getDiscountAmount()).compareTo(due.getAmount()) >= 0) {
            due.setStatus("PAID");
        }

        feeDueRepository.save(due);

        if (notificationService != null && due.getStudent() != null) {
            notificationService.notifyStudentAndParents(
                    schoolId,
                    due.getStudent(),
                    NotificationType.FEE_DISCOUNT_APPLIED,
                    NotificationPriority.MEDIUM,
                    "Fee Discount Applied: " + due.getTitle(),
                    "A discount of " + request.discountAmount() + " has been applied to " + due.getTitle() + " for " + due.getStudent().getName() + ".",
                    "/finance/dues",
                    "View Fee Dues",
                    "FEE_DUE",
                    String.valueOf(due.getId()),
                    Map.of(
                            "feeDueId", due.getId(),
                            "discountAmount", request.discountAmount(),
                            "title", due.getTitle()
                    )
            );
        }

        return mapToFeeDueResponse(due);
    }

    @Override
    @Transactional
    public void generateDuesFromStructure(Long studentId, Long feeStructureId, Long academicYearId, Long schoolId) {
    }

    @Override
    @Transactional
    public List<FeeDueResponse> generateBaseDuesForStudent(Long studentId, Long schoolId) {
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new RuntimeException("Student not found"));
        
        if (student.getSchoolClass() == null) {
            throw new RuntimeException("Student is not assigned to a class.");
        }
        
        if (student.getAcademicYearId() == null) {
            throw new RuntimeException("Student is not assigned to an academic year.");
        }

        Optional<StudentFeeStructure> sfsOpt = studentFeeStructureRepository.findFirstByStudentIdAndAcademicYearId(studentId, student.getAcademicYearId());
        
        FeeStructure activeStructure = null;
        CollectionPlan collectionPlan = null;
        
        if (sfsOpt.isPresent()) {
            activeStructure = sfsOpt.get().getFeeStructure();
            collectionPlan = sfsOpt.get().getCollectionPlan();
        } else {
            List<FeeStructure> structures = feeStructureRepository.findBySchoolIdAndAcademicYearId(schoolId, student.getAcademicYearId());
            activeStructure = structures.stream()
                    .filter(fs -> Boolean.TRUE.equals(fs.getIsActive()) && fs.getSchoolClass() != null && fs.getSchoolClass().getId().equals(student.getSchoolClass().getId()))
                    .findFirst()
                    .orElse(null);
        }

        if (activeStructure == null) {
            System.out.println("No active fee structure found for student's class.");
            return java.util.Collections.emptyList();
        }
        
        final FeeStructure finalActiveStructure = activeStructure;

        List<FeeDue> existingDues = feeDueRepository.findByStudentIdAndSchoolIdOrderByDueDateAsc(studentId, schoolId);
        boolean hasBaseDues = existingDues.stream()
                .anyMatch(d -> Boolean.FALSE.equals(d.getIsAdHoc()) && finalActiveStructure.equals(d.getFeeStructure()));
        
        if (hasBaseDues) {
            return getStudentDues(studentId, schoolId, null);
        }

        if (collectionPlan == null && activeStructure.getCollectionPlan() != null) {
            collectionPlan = activeStructure.getCollectionPlan();
        }

        List<FeeDue> newDues = createDuesForStudent(student, activeStructure, collectionPlan);
        feeDueRepository.saveAll(newDues);
        return getStudentDues(studentId, schoolId, null);
    }

    @Override
    @Transactional
    public void generateBaseDuesForNewStudent(Long studentId, Long schoolId) {
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> new RuntimeException("Student not found"));

        if (student.getSchoolClass() == null || student.getAcademicYearId() == null) {
            return;
        }

        List<FeeStructure> structures = feeStructureRepository.findBySchoolIdAndAcademicYearId(schoolId, student.getAcademicYearId());
        FeeStructure activeStructure = structures.stream()
                .filter(fs -> Boolean.TRUE.equals(fs.getIsActive()) && fs.getSchoolClass() != null && fs.getSchoolClass().getId().equals(student.getSchoolClass().getId()))
                .findFirst()
                .orElse(null);

        if (activeStructure == null) {
            return;
        }

        CollectionPlan collectionPlan = activeStructure.getCollectionPlan();
        List<FeeDue> newDues = createDuesForStudent(student, activeStructure, collectionPlan);
        if (!newDues.isEmpty()) {
            feeDueRepository.saveAll(newDues);
        }
    }

    private List<FeeDue> createDuesForStudent(Student student, FeeStructure activeStructure, CollectionPlan collectionPlan) {
        List<FeeDue> newDues = new ArrayList<>();

        if (collectionPlan != null && collectionPlan.getItems() != null && !collectionPlan.getItems().isEmpty()) {
            BigDecimal totalPlanAmount = BigDecimal.ZERO;
            List<FeeStructureItem> excludedItems = new ArrayList<>();
            
            for (FeeStructureItem item : activeStructure.getItems()) {
                if (Boolean.TRUE.equals(item.getIsPartOfCollectionPlan())) {
                    totalPlanAmount = totalPlanAmount.add(item.getAmount());
                } else {
                    excludedItems.add(item);
                }
            }
            
            for (FeeStructureItem exItem : excludedItems) {
                FeeDue due = new FeeDue();
                due.setStudent(student);
                due.setSchool(student.getSchool());
                due.setFeeCategory(exItem.getFeeCategory());
                due.setFeeStructure(activeStructure);
                due.setIsAdHoc(false);
                due.setTitle(exItem.getFeeCategory().getName());
                due.setAmount(exItem.getAmount());
                due.setTermName("Annual");
                due.setDueDate(LocalDate.now().plusDays(30));
                due.setStatus("UNPAID");
                newDues.add(due);
            }
            
            FeeCategory planCategory = null;
            if (activeStructure.getItems() != null && !activeStructure.getItems().isEmpty()) {
                planCategory = activeStructure.getItems().stream()
                        .filter(it -> Boolean.TRUE.equals(it.getIsPartOfCollectionPlan()) && it.getFeeCategory() != null)
                        .sorted((a, b) -> (b.getAmount() != null ? b.getAmount() : BigDecimal.ZERO)
                                .compareTo(a.getAmount() != null ? a.getAmount() : BigDecimal.ZERO))
                        .map(FeeStructureItem::getFeeCategory)
                        .findFirst()
                        .orElseGet(() -> activeStructure.getItems().get(0).getFeeCategory());
            }

            BigDecimal totalDistributed = BigDecimal.ZERO;
            List<CollectionPlanItem> planItems = collectionPlan.getItems();
            planItems.sort((a, b) -> a.getSequenceOrder().compareTo(b.getSequenceOrder()));
            
            for (int i = 0; i < planItems.size(); i++) {
                CollectionPlanItem cpItem = planItems.get(i);
                BigDecimal amountForThisInst = BigDecimal.ZERO;
                
                if ("PERCENTAGE".equalsIgnoreCase(cpItem.getAmountType()) && i < planItems.size() - 1) {
                    amountForThisInst = totalPlanAmount.multiply(cpItem.getAmountValue()).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                } else {
                    // REMAINDER or final installment absorbs any fractional pennies
                    amountForThisInst = totalPlanAmount.subtract(totalDistributed).max(BigDecimal.ZERO);
                }
                
                FeeDue due = new FeeDue();
                due.setStudent(student);
                due.setSchool(student.getSchool());
                due.setFeeStructure(activeStructure);
                due.setCollectionPlanItem(cpItem);
                due.setFeeCategory(planCategory);
                due.setIsAdHoc(false);
                due.setTitle(cpItem.getLabel());
                due.setAmount(amountForThisInst);
                due.setTermName(cpItem.getLabel());
                due.setDueDate(cpItem.getDueDate() != null ? cpItem.getDueDate() : LocalDate.now().plusDays(30));
                due.setStatus("UNPAID");
                
                newDues.add(due);
                totalDistributed = totalDistributed.add(amountForThisInst);
            }
            
        } else {
            for (FeeStructureItem item : activeStructure.getItems()) {
                FeeDue due = new FeeDue();
                due.setStudent(student);
                due.setSchool(student.getSchool());
                due.setFeeCategory(item.getFeeCategory());
                due.setFeeStructure(activeStructure);
                due.setIsAdHoc(false);
                due.setTitle(item.getFeeCategory().getName());
                due.setAmount(item.getAmount());
                due.setTermName("Annual");
                due.setDueDate(LocalDate.now().plusDays(30));
                due.setStatus("UNPAID");
                newDues.add(due);
            }
        }
        return newDues;
    }

    @Override
    public FeeGenerationPreviewResponse previewBatchGeneration(Long schoolId, FeeGenerationPreviewRequest request) {
        List<Student> classStudents = studentRepository.findBySchoolIdAndSchoolClassId(schoolId, request.classId());
        
        FeeStructure feeStructure = feeStructureRepository.findById(request.feeStructureId())
                .orElseThrow(() -> new RuntimeException("Fee structure not found"));

        if (!feeStructure.getSchoolClass().getId().equals(request.classId()) || !feeStructure.getAcademicYearId().equals(request.academicYearId())) {
            throw new RuntimeException("Fee structure does not match the given class and academic year");
        }

        List<Student> candidates = classStudents.stream()
                .filter(s -> request.academicYearId().equals(s.getAcademicYearId()))
                .filter(s -> "ACTIVE".equalsIgnoreCase(s.getStatus()))
                .collect(Collectors.toList());
        java.util.Set<Long> alreadyGeneratedIds = candidates.isEmpty()
                ? java.util.Collections.emptySet()
                : new java.util.HashSet<>(feeDueRepository.findStudentIdsWithExistingNonAdHocDue(
                        candidates.stream().map(Student::getId).collect(Collectors.toList()),
                        request.feeStructureId()));
        List<Student> eligibleStudents = candidates.stream()
                .filter(s -> !alreadyGeneratedIds.contains(s.getId()))
                .collect(Collectors.toList());

        BigDecimal perStudentTotal = BigDecimal.ZERO;
        for (FeeStructureItem item : feeStructure.getItems()) {
            perStudentTotal = perStudentTotal.add(item.getAmount() != null ? item.getAmount() : BigDecimal.ZERO);
        }

        final BigDecimal finalPerStudentTotal = perStudentTotal;
        BigDecimal totalAmount = finalPerStudentTotal.multiply(BigDecimal.valueOf(eligibleStudents.size()));

        List<FeeGenerationPreviewResponse.FeeGenerationPreviewStudent> previewList = eligibleStudents.stream()
                .map(s -> new FeeGenerationPreviewResponse.FeeGenerationPreviewStudent(
                        s.getId(),
                        s.getAdmissionNo(),
                        (s.getFirstName() != null ? s.getFirstName() : "") + " " + (s.getLastName() != null ? s.getLastName() : ""),
                        finalPerStudentTotal
                ))
                .collect(Collectors.toList());

        int totalInClass = (int) classStudents.stream().filter(s -> request.academicYearId().equals(s.getAcademicYearId())).count();

        return new FeeGenerationPreviewResponse(
                eligibleStudents.size(),
                totalInClass,
                totalAmount,
                previewList
        );
    }

    @Override
    @Transactional
    public void confirmBatchGeneration(Long schoolId, FeeGenerationConfirmRequest request, String generatedBy) {
        List<Student> classStudents = studentRepository.findBySchoolIdAndSchoolClassId(schoolId, request.classId());
        
        FeeStructure feeStructure = feeStructureRepository.findById(request.feeStructureId())
                .orElseThrow(() -> new RuntimeException("Fee structure not found"));

        if (!feeStructure.getSchoolClass().getId().equals(request.classId()) || !feeStructure.getAcademicYearId().equals(request.academicYearId())) {
            throw new RuntimeException("Fee structure does not match the given class and academic year");
        }

        List<Student> candidates = classStudents.stream()
                .filter(s -> request.academicYearId().equals(s.getAcademicYearId()))
                .filter(s -> "ACTIVE".equalsIgnoreCase(s.getStatus()))
                .collect(Collectors.toList());
        java.util.Set<Long> alreadyGeneratedIds = candidates.isEmpty()
                ? java.util.Collections.emptySet()
                : new java.util.HashSet<>(feeDueRepository.findStudentIdsWithExistingNonAdHocDue(
                        candidates.stream().map(Student::getId).collect(Collectors.toList()),
                        request.feeStructureId()));
        List<Student> eligibleStudents = candidates.stream()
                .filter(s -> !alreadyGeneratedIds.contains(s.getId()))
                .collect(Collectors.toList());

        if (eligibleStudents.isEmpty()) {
            throw new RuntimeException("No eligible students found for fee generation");
        }

        CollectionPlan collectionPlan = feeStructure.getCollectionPlan();
        
        List<FeeDue> allNewDues = new ArrayList<>();
        BigDecimal perStudentTotal = BigDecimal.ZERO;
        for (FeeStructureItem item : feeStructure.getItems()) {
            perStudentTotal = perStudentTotal.add(item.getAmount() != null ? item.getAmount() : BigDecimal.ZERO);
        }
        
        BigDecimal totalAmountGenerated = perStudentTotal.multiply(BigDecimal.valueOf(eligibleStudents.size()));

        for (Student student : eligibleStudents) {
            allNewDues.addAll(createDuesForStudent(student, feeStructure, collectionPlan));
        }

        feeDueRepository.saveAll(allNewDues);

        FeeGenerationBatch batch = new FeeGenerationBatch();
        batch.setSchool(feeStructure.getSchool());
        batch.setAcademicYearId(request.academicYearId());
        batch.setSchoolClass(feeStructure.getSchoolClass());
        batch.setFeeStructure(feeStructure);
        batch.setCollectionPlan(collectionPlan);
        batch.setNumberOfStudents(eligibleStudents.size());
        batch.setTotalAmountGenerated(totalAmountGenerated);
        batch.setGeneratedBy(generatedBy);
        batch.setGeneratedAt(LocalDateTime.now());

        FeeGenerationBatch savedBatch = feeGenerationBatchRepository.save(batch);

        if (notificationService != null) {
            final String className = feeStructure.getSchoolClass().getName();
            final Long batchId = savedBatch.getId();
            final BigDecimal studentTotal = perStudentTotal;
            final List<Student> studentsToNotify = List.copyOf(eligibleStudents);
            java.util.concurrent.CompletableFuture.runAsync(() -> {
                for (Student student : studentsToNotify) {
                    try {
                        notificationService.notifyStudentAndParents(
                                schoolId,
                                student,
                                NotificationType.FEE_INVOICE_GENERATED,
                                NotificationPriority.MEDIUM,
                                "Fee Invoice Generated (" + className + ")",
                                "Fee dues totaling " + studentTotal + " have been generated for " + student.getName() + ".",
                                "/finance/dues",
                                "Pay Fees",
                                "FEE_GENERATION_BATCH",
                                String.valueOf(batchId),
                                Map.of(
                                        "batchId", batchId,
                                        "studentId", student.getId(),
                                        "totalAmount", studentTotal
                                )
                        );
                    } catch (Exception ignored) {
                        // Do not fail background notifications for individual students
                    }
                }
            });
        }
    }

    @Override
    @Transactional
    public FeeDueResponse assignAdHocFee(Long studentId, Long schoolId, Long feeCategoryId, BigDecimal amount, String title, LocalDate dueDate) {
        Student student = studentRepository.findById(studentId).orElseThrow(() -> new RuntimeException("Student not found"));
        School school = schoolRepository.findById(schoolId).orElseThrow(() -> new RuntimeException("School not found"));
        FeeCategory category = feeCategoryRepository.findById(feeCategoryId).orElseThrow(() -> new RuntimeException("Category not found"));

        FeeDue due = new FeeDue();
        due.setStudent(student);
        due.setSchool(school);
        due.setFeeCategory(category);
        due.setAmount(amount);
        due.setTitle(title != null && !title.trim().isEmpty() ? title : category.getName() + " (Additional Fee)");
        due.setDueDate(dueDate);
        due.setStatus("UNPAID");
        due.setIsAdHoc(true);
        due.setTermName("Additional Fee");

        due = feeDueRepository.save(due);

        if (notificationService != null) {
            notificationService.notifyStudentAndParents(
                    schoolId,
                    student,
                    NotificationType.FEE_INVOICE_GENERATED,
                    NotificationPriority.MEDIUM,
                    "New Fee Assigned: " + due.getTitle(),
                    "A fee of " + due.getAmount() + " for " + due.getTitle() + " has been assigned to " + student.getName()
                            + (dueDate != null ? " (Due: " + dueDate + ")." : "."),
                    "/finance/dues",
                    "View Fee",
                    "FEE_DUE",
                    String.valueOf(due.getId()),
                    Map.of(
                            "feeDueId", due.getId(),
                            "title", due.getTitle(),
                            "amount", due.getAmount(),
                            "dueDate", dueDate != null ? dueDate.toString() : ""
                    )
            );
        }

        return mapToFeeDueResponse(due);
    }
}
