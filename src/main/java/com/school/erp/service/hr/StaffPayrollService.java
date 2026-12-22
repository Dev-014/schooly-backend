package com.school.erp.service.hr;

import com.school.erp.dto.hr.*;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.hr.*;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.entity.superadmin.School;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.hr.*;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.service.notification.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class StaffPayrollService {

    private final StaffPayrollRepository staffPayrollRepository;
    private final StaffPayrollDetailsRepository staffPayrollDetailsRepository;
    private final StaffBankAccountRepository staffBankAccountRepository;
    private final StaffAdvanceRepository staffAdvanceRepository;
    private final StaffRepository staffRepository;
    private final SchoolRepository schoolRepository;
    private final StaffAttendanceRepository staffAttendanceRepository;
    private final StaffLeaveRepository staffLeaveRepository;
    private final SchoolLeaveTypeRepository schoolLeaveTypeRepository;
    private final StaffPayrollAuditLogRepository payrollAuditLogRepository;
    private final UserRepository userRepository;

    @Autowired(required = false)
    private NotificationService notificationService;

    @Autowired(required = false)
    private SchoolHolidayService schoolHolidayService;

    @Transactional
    public StaffPayrollDTO runPayroll(Long schoolId, StaffPayrollRequest request) {
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new RuntimeException("School not found"));

        Staff staff = staffRepository.findByIdAndSchoolId(request.getStaffId(), schoolId)
                .orElseThrow(() -> new RuntimeException("Staff not found"));

        StaffPayroll payroll = staffPayrollRepository
                .findByStaffIdAndPayrollMonthAndPayrollYear(request.getStaffId(), request.getPayrollMonth(), request.getPayrollYear())
                .orElse(new StaffPayroll());

        BigDecimal basic = request.getBasicSalary() != null ? request.getBasicSalary() : (staff.getSalary() != null ? staff.getSalary() : BigDecimal.ZERO);
        BigDecimal earnings = request.getTotalEarnings() != null ? request.getTotalEarnings() : basic;
        BigDecimal deductions = request.getTotalDeductions() != null ? request.getTotalDeductions() : BigDecimal.ZERO;
        BigDecimal net = request.getNetPayableSalary() != null ? request.getNetPayableSalary() : earnings.subtract(deductions);

        payroll.setSchool(school);
        payroll.setStaff(staff);
        payroll.setPayrollMonth(request.getPayrollMonth());
        payroll.setPayrollYear(request.getPayrollYear());
        payroll.setBasicSalary(basic);
        payroll.setTotalEarnings(earnings);
        payroll.setTotalDeductions(deductions);
        payroll.setNetPayableSalary(net);
        payroll.setStatus("PENDING");

        StaffPayroll saved = staffPayrollRepository.save(payroll);

        if (notificationService != null) {
            try {
                notificationService.notifyStaffMember(
                        schoolId,
                        staff,
                        NotificationType.PAYROLL_GENERATED,
                        NotificationPriority.MEDIUM,
                        "Payslip Generated (" + saved.getPayrollMonth() + " " + saved.getPayrollYear() + ")",
                        "Your payroll for " + saved.getPayrollMonth() + " " + saved.getPayrollYear()
                                + " (Net Payable: " + saved.getNetPayableSalary() + ") has been generated.",
                        "/hr/payroll",
                        "View Payslip",
                        "STAFF_PAYROLL",
                        String.valueOf(saved.getId()),
                        Map.of(
                                "payrollId", saved.getId(),
                                "payrollMonth", saved.getPayrollMonth(),
                                "payrollYear", saved.getPayrollYear(),
                                "netPayableSalary", saved.getNetPayableSalary()
                        )
                );
            } catch (Exception ignored) {
                // Notification failure should not fail payroll generation
            }
        }

        return mapToDTO(saved);
    }

    private int resolveMonthNumber(String monthName) {
        if (monthName == null || monthName.isBlank()) return LocalDate.now().getMonthValue();
        try {
            return Month.valueOf(monthName.trim().toUpperCase()).getValue();
        } catch (Exception e) {
            for (Month m : Month.values()) {
                if (m.name().startsWith(monthName.trim().toUpperCase())) return m.getValue();
            }
            return LocalDate.now().getMonthValue();
        }
    }

    private StaffPayroll computePayrollEntity(School school, Staff staff, String payrollMonth, Integer payrollYear,
                                            List<StaffLeave> schoolLeaves, Map<Long, SchoolLeaveType> leaveTypeMap,
                                            StaffPayroll existing) {
        int monthNum = resolveMonthNumber(payrollMonth);
        int yearNum = payrollYear != null ? payrollYear : LocalDate.now().getYear();
        YearMonth ym = YearMonth.of(yearNum, monthNum);
        LocalDate start = ym.atDay(1);
        LocalDate end = ym.atEndOfMonth();
        int workingDays = ym.lengthOfMonth();

        StaffPayrollDetails details = staffPayrollDetailsRepository.findByStaffId(staff.getId());
        BigDecimal basic;
        BigDecimal hra = BigDecimal.ZERO;
        BigDecimal da = BigDecimal.ZERO;
        BigDecimal ta = BigDecimal.ZERO;
        BigDecimal special = BigDecimal.ZERO;
        BigDecimal pf = BigDecimal.ZERO;
        BigDecimal tds = BigDecimal.ZERO;
        BigDecimal esic = BigDecimal.ZERO;
        BigDecimal otherDed = BigDecimal.ZERO;

        if (details != null && details.getBasicSalary() != null) {
            basic = details.getBasicSalary();
            hra = details.getHra() != null ? details.getHra() : BigDecimal.ZERO;
            da = details.getDa() != null ? details.getDa() : BigDecimal.ZERO;
            ta = details.getTa() != null ? details.getTa() : BigDecimal.ZERO;
            special = details.getSpecialAllowance() != null ? details.getSpecialAllowance() : BigDecimal.ZERO;
            pf = details.getPf() != null ? details.getPf() : BigDecimal.ZERO;
            tds = details.getTds() != null ? details.getTds() : BigDecimal.ZERO;
            esic = details.getEsic() != null ? details.getEsic() : BigDecimal.ZERO;
            otherDed = details.getOtherDeductions() != null ? details.getOtherDeductions() : BigDecimal.ZERO;
        } else {
            basic = staff.getSalary() != null ? staff.getSalary() : BigDecimal.ZERO;
        }

        BigDecimal grossEarnings = basic.add(hra).add(da).add(ta).add(special);

        // Paid school holidays are auto-applied and never deducted from salary
        java.util.Set<LocalDate> paidHolidayDates = schoolHolidayService != null
                ? schoolHolidayService.getPaidHolidayDatesInRange(school.getId(), start, end)
                : java.util.Set.of();

        // Integrate Attendance (Absent & Half-day, skipping paid school holidays)
        List<StaffAttendance> attRecords = staffAttendanceRepository.findByStaffIdAndAttendanceDateBetween(staff.getId(), start, end);
        BigDecimal absentDays = BigDecimal.ZERO;
        java.util.Set<LocalDate> absentDates = new java.util.HashSet<>();
        for (StaffAttendance att : attRecords) {
            if (att.getAttendanceDate() != null && paidHolidayDates.contains(att.getAttendanceDate())) {
                continue;
            }
            if ("ABSENT".equalsIgnoreCase(att.getStatus())) {
                absentDays = absentDays.add(BigDecimal.ONE);
                if (att.getAttendanceDate() != null) absentDates.add(att.getAttendanceDate());
            } else if ("HALF_DAY".equalsIgnoreCase(att.getStatus())) {
                absentDays = absentDays.add(new BigDecimal("0.5"));
                if (att.getAttendanceDate() != null) absentDates.add(att.getAttendanceDate());
            }
        }

        // Skip paid holiday dates from unpaid leave deduction as well
        java.util.Set<LocalDate> skipDates = new java.util.HashSet<>(absentDates);
        skipDates.addAll(paidHolidayDates);

        // Integrate Approved Unpaid Leaves within the month (paid days applied chronologically first,
        // preserving half-days & excess-unpaid days across month boundaries, avoiding double-count with ABSENT/Holidays)
        BigDecimal unpaidLeaveDays = BigDecimal.ZERO;
        for (StaffLeave lv : schoolLeaves) {
            if (lv.getStaff() == null || !lv.getStaff().getId().equals(staff.getId())) continue;
            if (!"APPROVED".equalsIgnoreCase(lv.getStatus())) continue;
            SchoolLeaveType lt = leaveTypeMap.get(lv.getLeaveTypeId());
            boolean isUnpaid = Boolean.TRUE.equals(lv.getIsUnpaid()) || (lt != null && Boolean.FALSE.equals(lt.getIsPaid()));
            if (!isUnpaid || lv.getStartDate() == null || lv.getEndDate() == null) continue;
            unpaidLeaveDays = unpaidLeaveDays.add(computeUnpaidLeaveDaysInMonth(lv, start, end, skipDates));
        }

        BigDecimal totalDeductibleDays = absentDays.add(unpaidLeaveDays).min(BigDecimal.valueOf(workingDays));
        BigDecimal payableDays = BigDecimal.valueOf(workingDays).subtract(totalDeductibleDays).max(BigDecimal.ZERO);
        BigDecimal perDay = workingDays > 0
                ? grossEarnings.divide(BigDecimal.valueOf(workingDays), 4, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        BigDecimal leaveDeduction = perDay.multiply(totalDeductibleDays).setScale(2, RoundingMode.HALF_UP);

        // Unsettled salary advances for this month
        String ymPrefix = String.format("%04d-%02d", yearNum, monthNum);
        BigDecimal advanceDeduction = staffAdvanceRepository.findByStaffId(staff.getId()).stream()
                .filter(a -> !"SETTLED".equalsIgnoreCase(a.getStatus()))
                .filter(a -> a.getAdvanceDate() != null && a.getAdvanceDate().toString().startsWith(ymPrefix))
                .map(a -> a.getAmount() != null ? a.getAmount().subtract(a.getRecoveredAmount() != null ? a.getRecoveredAmount() : BigDecimal.ZERO) : BigDecimal.ZERO)
                .filter(amt -> amt.compareTo(BigDecimal.ZERO) > 0)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal statutoryDeductions = pf.add(tds).add(esic).add(otherDed);
        BigDecimal totalDeductions = statutoryDeductions.add(leaveDeduction).add(advanceDeduction);
        BigDecimal net = grossEarnings.subtract(totalDeductions).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);

        StaffPayroll payroll = existing != null ? existing : new StaffPayroll();
        payroll.setSchool(school);
        payroll.setStaff(staff);
        payroll.setPayrollMonth(payrollMonth);
        payroll.setPayrollYear(yearNum);
        payroll.setBasicSalary(basic);
        payroll.setHra(hra);
        payroll.setDa(da);
        payroll.setTa(ta);
        payroll.setSpecialAllowance(special);
        payroll.setPf(pf);
        payroll.setTds(tds);
        payroll.setEsic(esic);
        payroll.setOtherDeductions(otherDed);
        payroll.setWorkingDays(workingDays);
        payroll.setPayableDays(payableDays);
        payroll.setAbsentDays(absentDays);
        payroll.setUnpaidLeaveDays(unpaidLeaveDays);
        payroll.setLeaveDeduction(leaveDeduction);
        payroll.setAdvanceDeduction(advanceDeduction);
        payroll.setTotalEarnings(grossEarnings);
        payroll.setTotalDeductions(totalDeductions);
        payroll.setNetPayableSalary(net);
        if (payroll.getStatus() == null) {
            payroll.setStatus("PENDING");
        }
        return payroll;
    }

    @Transactional(readOnly = true)
    public List<StaffPayrollDTO> previewBatchPayroll(Long schoolId, String payrollMonth, Integer payrollYear) {
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new RuntimeException("School not found"));
        List<Staff> activeStaff = staffRepository.findBySchoolId(schoolId).stream()
                .filter(s -> !"INACTIVE".equalsIgnoreCase(s.getStatus()))
                .toList();
        List<StaffLeave> schoolLeaves = staffLeaveRepository.findBySchoolId(schoolId);
        Map<Long, SchoolLeaveType> leaveTypeMap = schoolLeaveTypeRepository.findBySchoolId(schoolId).stream()
                .collect(Collectors.toMap(SchoolLeaveType::getId, lt -> lt, (a, b) -> a));

        List<StaffPayrollDTO> preview = new ArrayList<>();
        for (Staff staff : activeStaff) {
            StaffPayroll existing = staffPayrollRepository
                    .findByStaffIdAndPayrollMonthAndPayrollYear(staff.getId(), payrollMonth, payrollYear)
                    .orElse(null);
            StaffPayroll computed = computePayrollEntity(school, staff, payrollMonth, payrollYear, schoolLeaves, leaveTypeMap, existing);
            preview.add(mapToDTO(computed));
        }
        return preview;
    }

    @Transactional
    public List<StaffPayrollDTO> generateBatchPayroll(Long schoolId, String payrollMonth, Integer payrollYear) {
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new RuntimeException("School not found"));

        List<Staff> staffList = staffRepository.findBySchoolId(schoolId).stream()
                .filter(s -> !"INACTIVE".equalsIgnoreCase(s.getStatus()))
                .toList();
        List<StaffLeave> schoolLeaves = staffLeaveRepository.findBySchoolId(schoolId);
        Map<Long, SchoolLeaveType> leaveTypeMap = schoolLeaveTypeRepository.findBySchoolId(schoolId).stream()
                .collect(Collectors.toMap(SchoolLeaveType::getId, lt -> lt, (a, b) -> a));
        List<StaffPayrollDTO> result = new ArrayList<>();

        for (Staff staff : staffList) {
            StaffPayroll existing = staffPayrollRepository
                    .findByStaffIdAndPayrollMonthAndPayrollYear(staff.getId(), payrollMonth, payrollYear)
                    .orElse(null);
            if (existing != null && ("PAID".equalsIgnoreCase(existing.getStatus()) || "FINALIZED".equalsIgnoreCase(existing.getStatus()))) {
                result.add(mapToDTO(existing));
                continue;
            }

            StaffPayroll payroll = computePayrollEntity(school, staff, payrollMonth, payrollYear, schoolLeaves, leaveTypeMap, existing);
            payroll.setStatus("PENDING");
            payroll.setIsReversed(false);
            StaffPayroll saved = staffPayrollRepository.save(payroll);
            recordAudit(schoolId, saved, "GENERATED", null, "PENDING", "Batch payroll generated");
            result.add(mapToDTO(saved));

            if (notificationService != null) {
                try {
                    notificationService.notifyStaffMember(
                            schoolId,
                            staff,
                            NotificationType.PAYROLL_GENERATED,
                            NotificationPriority.MEDIUM,
                            "Payslip Generated (" + payrollMonth + " " + payrollYear + ")",
                            "Your payroll for " + payrollMonth + " " + payrollYear + " (Net Payable: " + saved.getNetPayableSalary() + ") has been generated.",
                            "/hr/payroll",
                            "View Payslip",
                            "STAFF_PAYROLL",
                            String.valueOf(saved.getId()),
                            Map.of(
                                    "payrollId", saved.getId(),
                                    "payrollMonth", payrollMonth,
                                    "payrollYear", payrollYear,
                                    "netPayableSalary", saved.getNetPayableSalary()
                            )
                    );
                } catch (Exception ignored) {
                }
            }
        }

        return result;
    }

    @Transactional(readOnly = true)
    public StaffPayrollSummaryDTO getPayrollSummary(Long schoolId, String payrollMonth, Integer payrollYear) {
        List<StaffPayroll> payrolls = (payrollMonth != null && payrollYear != null)
                ? staffPayrollRepository.findBySchoolIdAndPayrollMonthAndPayrollYear(schoolId, payrollMonth, payrollYear)
                : staffPayrollRepository.findBySchoolId(schoolId);

        BigDecimal totalPayout = BigDecimal.ZERO;
        BigDecimal pendingSalaries = BigDecimal.ZERO;
        BigDecimal totalDeductions = BigDecimal.ZERO;
        long staffPaidCount = 0;
        long staffPendingCount = 0;

        for (StaffPayroll p : payrolls) {
            BigDecimal net = p.getNetPayableSalary() != null ? p.getNetPayableSalary() : BigDecimal.ZERO;
            BigDecimal ded = p.getTotalDeductions() != null ? p.getTotalDeductions() : BigDecimal.ZERO;
            totalPayout = totalPayout.add(net);
            totalDeductions = totalDeductions.add(ded);

            if ("PAID".equalsIgnoreCase(p.getStatus())) {
                staffPaidCount++;
            } else {
                pendingSalaries = pendingSalaries.add(net);
                staffPendingCount++;
            }
        }

        long totalStaff = payrolls.size();
        double paidPct = totalStaff > 0
                ? BigDecimal.valueOf((staffPaidCount * 100.0) / totalStaff).setScale(1, RoundingMode.HALF_UP).doubleValue()
                : 0.0;

        return StaffPayrollSummaryDTO.builder()
                .schoolId(schoolId)
                .payrollMonth(payrollMonth)
                .payrollYear(payrollYear)
                .totalPayout(totalPayout)
                .pendingSalaries(pendingSalaries)
                .totalDeductions(totalDeductions)
                .totalStaff(totalStaff)
                .staffPaidCount(staffPaidCount)
                .staffPendingCount(staffPendingCount)
                .paidPercentage(paidPct)
                .build();
    }

    @Transactional(readOnly = true)
    public StaffPayslipDTO getPayslip(Long schoolId, Long payrollId) {
        StaffPayroll payroll = staffPayrollRepository.findById(payrollId)
                .filter(p -> p.getSchool().getId().equals(schoolId))
                .orElseThrow(() -> new RuntimeException("Payroll record not found"));

        Staff staff = payroll.getStaff();
        StaffPayrollDetails details = staffPayrollDetailsRepository.findByStaffId(staff.getId());
        StaffBankAccount bankAccount = staffBankAccountRepository.findByStaffId(staff.getId()).orElse(null);

        String schoolName = payroll.getSchool() != null ? payroll.getSchool().getName() : "School";
        String staffName = ((staff.getFirstName() != null ? staff.getFirstName() : "") + " " +
                (staff.getLastName() != null ? staff.getLastName() : "")).trim();
        String staffCode = staff.getBiometricId() != null ? staff.getBiometricId() : "STF-" + String.format("%04d", staff.getId());

        BigDecimal hra = details != null && details.getHra() != null ? details.getHra() : BigDecimal.ZERO;
        BigDecimal da = details != null && details.getDa() != null ? details.getDa() : BigDecimal.ZERO;
        BigDecimal ta = details != null && details.getTa() != null ? details.getTa() : BigDecimal.ZERO;
        BigDecimal special = details != null && details.getSpecialAllowance() != null ? details.getSpecialAllowance() : BigDecimal.ZERO;

        BigDecimal pf = details != null && details.getPf() != null ? details.getPf() : BigDecimal.ZERO;
        String epfNumber = details != null ? details.getEpfNumber() : null;
        BigDecimal tds = details != null && details.getTds() != null ? details.getTds() : BigDecimal.ZERO;
        BigDecimal esic = details != null && details.getEsic() != null ? details.getEsic() : BigDecimal.ZERO;
        BigDecimal otherDed = details != null && details.getOtherDeductions() != null ? details.getOtherDeductions() : BigDecimal.ZERO;

        return StaffPayslipDTO.builder()
                .payrollId(payroll.getId())
                .schoolId(schoolId)
                .schoolName(schoolName)
                .staffId(staff.getId())
                .staffName(staffName)
                .staffCode(staffCode)
                .department(staff.getDepartment() != null ? staff.getDepartment() : "General")
                .designation(staff.getDesignation() != null ? staff.getDesignation() : "Staff Member")
                .bankAccount(bankAccount != null ? bankAccount.getAccountNumber() : null)
                .bankName(bankAccount != null ? bankAccount.getBankName() : null)
                .ifscCode(bankAccount != null ? bankAccount.getIfscCode() : null)
                .payrollMonth(payroll.getPayrollMonth())
                .payrollYear(payroll.getPayrollYear())
                .basicSalary(payroll.getBasicSalary())
                .hra(hra)
                .da(da)
                .ta(ta)
                .specialAllowance(special)
                .totalEarnings(payroll.getTotalEarnings())
                .pf(pf)
                .epfNumber(epfNumber)
                .tds(tds)
                .esic(esic)
                .otherDeductions(otherDed)
                .totalDeductions(payroll.getTotalDeductions())
                .netPayableSalary(payroll.getNetPayableSalary())
                .status(payroll.getStatus())
                .paymentDate(payroll.getPaymentDate())
                .build();
    }

    @Transactional
    public StaffPayrollDTO updatePayrollStatus(Long schoolId, Long payrollId, String status, LocalDate paymentDate) {
        StaffPayroll payroll = staffPayrollRepository.findById(payrollId)
                .filter(p -> p.getSchool().getId().equals(schoolId))
                .orElseThrow(() -> new RuntimeException("Payroll record not found"));

        String prevStatus = payroll.getStatus();
        String nextStatus = status != null ? status.toUpperCase() : "PENDING";

        if ("PAID".equalsIgnoreCase(prevStatus) && "PAID".equalsIgnoreCase(nextStatus)) {
            throw new IllegalStateException("Salary has already been disbursed for this payroll period.");
        }
        if ("PAID".equalsIgnoreCase(nextStatus) && !"FINALIZED".equalsIgnoreCase(prevStatus)) {
            throw new IllegalStateException("Payroll must be FINALIZED before payment disbursement.");
        }

        Long actorId = AuthContextHolder.get() != null ? AuthContextHolder.get().userId() : null;
        if ("FINALIZED".equalsIgnoreCase(nextStatus)) {
            payroll.setFinalizedAt(LocalDateTime.now());
            payroll.setFinalizedBy(actorId);
        }

        payroll.setStatus(nextStatus);
        if (paymentDate != null) {
            payroll.setPaymentDate(paymentDate);
        } else if ("PAID".equalsIgnoreCase(nextStatus) && payroll.getPaymentDate() == null) {
            payroll.setPaymentDate(LocalDate.now());
        }

        StaffPayroll saved = staffPayrollRepository.save(payroll);
        recordAudit(schoolId, saved, nextStatus, prevStatus, nextStatus, "Status updated to " + nextStatus);

        if (notificationService != null && "PAID".equalsIgnoreCase(saved.getStatus()) && saved.getStaff() != null) {
            notificationService.notifyStaffMember(
                    schoolId,
                    saved.getStaff(),
                    NotificationType.PAYROLL_PAID,
                    NotificationPriority.HIGH,
                    "Salary Disbursed (" + saved.getPayrollMonth() + " " + saved.getPayrollYear() + ")",
                    "Your salary of " + saved.getNetPayableSalary() + " for " + saved.getPayrollMonth() + " "
                            + saved.getPayrollYear() + " has been marked as PAID on " + saved.getPaymentDate() + ".",
                    "/hr/payroll",
                    "Download Payslip",
                    "STAFF_PAYROLL",
                    String.valueOf(saved.getId()),
                    Map.of(
                            "payrollId", saved.getId(),
                            "payrollMonth", saved.getPayrollMonth(),
                            "payrollYear", saved.getPayrollYear(),
                            "netPayableSalary", saved.getNetPayableSalary()
                    )
            );
        }

        return mapToDTO(saved);
    }

    // Salary Advances
    @Transactional(readOnly = true)
    public List<StaffAdvanceDTO> getAdvances(Long schoolId, Long staffId, String status) {
        List<StaffAdvance> advances = (staffId != null)
                ? staffAdvanceRepository.findByStaffId(staffId)
                : staffAdvanceRepository.findBySchoolId(schoolId);

        if (status != null && !status.trim().isEmpty()) {
            advances = advances.stream()
                    .filter(a -> a.getStatus() != null && a.getStatus().equalsIgnoreCase(status.trim()))
                    .collect(Collectors.toList());
        }

        return advances.stream().map(this::mapAdvanceToDTO).collect(Collectors.toList());
    }

    @Transactional
    public StaffAdvanceDTO issueAdvance(Long schoolId, StaffAdvanceRequest request) {
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new RuntimeException("School not found"));

        Staff staff = staffRepository.findByIdAndSchoolId(request.getStaffId(), schoolId)
                .orElseThrow(() -> new RuntimeException("Staff not found"));

        StaffAdvance advance = new StaffAdvance();
        advance.setSchool(school);
        advance.setStaff(staff);
        advance.setAdvanceDate(request.getAdvanceDate());
        advance.setAmount(request.getAmount());
        advance.setReason(request.getReason());
        advance.setRepaymentMethod(request.getRepaymentMethod());
        advance.setStatus("PENDING");
        advance.setRecoveredAmount(BigDecimal.ZERO);

        return mapAdvanceToDTO(staffAdvanceRepository.save(advance));
    }

    @Transactional
    public StaffAdvanceDTO updateAdvanceStatus(Long schoolId, Long advanceId, String status, BigDecimal recoveredAmount) {
        StaffAdvance advance = staffAdvanceRepository.findById(advanceId)
                .filter(a -> a.getSchool().getId().equals(schoolId))
                .orElseThrow(() -> new RuntimeException("Advance record not found"));

        if (status != null && !status.trim().isEmpty()) {
            advance.setStatus(status.toUpperCase());
        }
        if (recoveredAmount != null) {
            advance.setRecoveredAmount(recoveredAmount);
        }

        return mapAdvanceToDTO(staffAdvanceRepository.save(advance));
    }

    @Transactional
    public void recalculateDraftPayrollsForLeave(Long schoolId, Long staffId, LocalDate startDate, LocalDate endDate) {
        if (schoolId == null || staffId == null || startDate == null || endDate == null) return;
        School school = schoolRepository.findById(schoolId).orElse(null);
        Staff staff = staffRepository.findById(staffId).orElse(null);
        if (school == null || staff == null) return;

        java.util.Set<YearMonth> affectedMonths = new java.util.HashSet<>();
        YearMonth cursor = YearMonth.from(startDate);
        YearMonth last = YearMonth.from(endDate);
        while (!cursor.isAfter(last)) {
            affectedMonths.add(cursor);
            cursor = cursor.plusMonths(1);
        }

        List<StaffPayroll> existingPayrolls = staffPayrollRepository.findByStaffId(staffId).stream()
                .filter(p -> !"PAID".equalsIgnoreCase(p.getStatus()))
                .filter(p -> p.getPayrollYear() != null && p.getPayrollMonth() != null)
                .filter(p -> affectedMonths.contains(YearMonth.of(p.getPayrollYear(), resolveMonthNumber(p.getPayrollMonth()))))
                .toList();

        if (existingPayrolls.isEmpty()) return;

        List<StaffLeave> schoolLeaves = staffLeaveRepository.findBySchoolId(schoolId);
        Map<Long, SchoolLeaveType> leaveTypeMap = schoolLeaveTypeRepository.findBySchoolId(schoolId).stream()
                .collect(Collectors.toMap(SchoolLeaveType::getId, lt -> lt, (a, b) -> a));

        for (StaffPayroll existing : existingPayrolls) {
            StaffPayroll updated = computePayrollEntity(
                    school, staff, existing.getPayrollMonth(), existing.getPayrollYear(),
                    schoolLeaves, leaveTypeMap, existing
            );
            staffPayrollRepository.save(updated);
        }
    }

    @Transactional(readOnly = true)
    public List<StaffPayrollDTO> getAllPayrolls(Long schoolId) {
        return staffPayrollRepository.findBySchoolIdOrderByIdAsc(schoolId)
                .stream()
                .map(this::mapToDTO)
                .collect(Collectors.toList());
    }

    @Transactional
    public void deleteAdvance(Long schoolId, Long advanceId) {
        StaffAdvance advance = staffAdvanceRepository.findById(advanceId)
                .filter(a -> a.getSchool().getId().equals(schoolId))
                .orElseThrow(() -> new RuntimeException("Advance record not found"));
        staffAdvanceRepository.delete(advance);
    }

    @Transactional
    public List<StaffPayrollDTO> rollbackPayrolls(Long schoolId, List<Long> payrollIds) {
        return rollbackPayrolls(schoolId, payrollIds, "Controlled payroll reversal");
    }

    @Transactional
    public List<StaffPayrollDTO> rollbackPayrolls(Long schoolId, List<Long> payrollIds, String reason) {
        List<StaffPayrollDTO> rolledBack = new java.util.ArrayList<>();
        if (payrollIds == null || payrollIds.isEmpty()) {
            return rolledBack;
        }
        Long actorId = AuthContextHolder.get() != null ? AuthContextHolder.get().userId() : null;
        for (Long id : payrollIds) {
            StaffPayroll payroll = staffPayrollRepository.findById(id)
                    .filter(p -> p.getSchool().getId().equals(schoolId))
                    .orElse(null);
            if (payroll != null) {
                String prev = payroll.getStatus();
                payroll.setStatus("REVERSED");
                payroll.setIsReversed(true);
                payroll.setReversedAt(LocalDateTime.now());
                payroll.setReversedBy(actorId);
                payroll.setReversalReason(reason != null && !reason.isBlank() ? reason : "Controlled payroll reversal");
                StaffPayroll saved = staffPayrollRepository.save(payroll);
                recordAudit(schoolId, saved, "REVERSED", prev, "REVERSED", payroll.getReversalReason());
                rolledBack.add(mapToDTO(saved));
            }
        }
        return rolledBack;
    }

    private Staff resolveCurrentStaff(Long schoolId, Long userId) {
        if (userId == null) return null;
        return staffRepository.findBySchoolIdAndUserId(schoolId, userId)
                .or(() -> staffRepository.findByUserId(userId).filter(s -> s.getSchool() != null && s.getSchool().getId().equals(schoolId)))
                .or(() -> userRepository.findById(userId).flatMap(user ->
                        staffRepository.findBySchoolId(schoolId).stream()
                                .filter(s -> (user.getEmail() != null && s.getEmail() != null && s.getEmail().equalsIgnoreCase(user.getEmail()))
                                        || (user.getPhone() != null && s.getPhone() != null && s.getPhone().equals(user.getPhone())))
                                .findFirst()
                ))
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public List<StaffPayrollDTO> getMyPayrolls(Long schoolId) {
        var ctx = AuthContextHolder.get();
        if (ctx == null || ctx.userId() == null) {
            throw new IllegalStateException("Authenticated user required");
        }
        Staff staff = resolveCurrentStaff(schoolId, ctx.userId());
        if (staff == null) {
            return List.of();
        }

        return staffPayrollRepository.findByStaffId(staff.getId()).stream()
                .filter(p -> "FINALIZED".equalsIgnoreCase(p.getStatus()) || "PAID".equalsIgnoreCase(p.getStatus()))
                .filter(p -> !Boolean.TRUE.equals(p.getIsReversed()))
                .map(this::mapToDTO)
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public StaffPayslipDTO getMyPayslip(Long schoolId, Long payrollId) {
        var ctx = AuthContextHolder.get();
        if (ctx == null || ctx.userId() == null) {
            throw new IllegalStateException("Authenticated user required");
        }
        Staff staff = resolveCurrentStaff(schoolId, ctx.userId());
        if (staff == null) {
            throw new IllegalArgumentException("You are not authorized to access this payslip.");
        }

        StaffPayroll payroll = staffPayrollRepository.findById(payrollId)
                .filter(p -> p.getSchool().getId().equals(schoolId))
                .orElseThrow(() -> new RuntimeException("Payroll record not found"));

        if (!payroll.getStaff().getId().equals(staff.getId())) {
            throw new IllegalArgumentException("You are not authorized to access another staff member's payslip.");
        }
        if (!"FINALIZED".equalsIgnoreCase(payroll.getStatus()) && !"PAID".equalsIgnoreCase(payroll.getStatus())) {
            throw new IllegalStateException("Only finalized or paid payslips are available for download.");
        }
        return getPayslip(schoolId, payrollId);
    }

    @Transactional(readOnly = true)
    public byte[] getMyPayslipPdf(Long schoolId, Long payrollId) {
        StaffPayslipDTO dto = getMyPayslip(schoolId, payrollId);
        return buildPayslipPdfBytes(dto);
    }

    private byte[] buildPayslipPdfBytes(StaffPayslipDTO p) {
        List<String> lines = List.of(
                (p.getSchoolName() != null ? p.getSchoolName() : "School") + " - SALARY PAYSLIP",
                "Period: " + p.getPayrollMonth() + " " + p.getPayrollYear() + "   |   Status: " + p.getStatus(),
                "------------------------------------------------------------------------",
                "Staff Name : " + p.getStaffName() + " (" + p.getStaffCode() + ")",
                "Department : " + p.getDepartment() + "   |   Designation: " + p.getDesignation(),
                "Bank       : " + (p.getBankName() != null ? p.getBankName() : "-") + " / " + (p.getBankAccount() != null ? p.getBankAccount() : "-"),
                "------------------------------------------------------------------------",
                "EARNINGS",
                "  Basic Salary      : Rs. " + safeNum(p.getBasicSalary()),
                "  HRA               : Rs. " + safeNum(p.getHra()),
                "  DA                : Rs. " + safeNum(p.getDa()),
                "  TA                : Rs. " + safeNum(p.getTa()),
                "  Special Allowance : Rs. " + safeNum(p.getSpecialAllowance()),
                "  Total Earnings    : Rs. " + safeNum(p.getTotalEarnings()),
                "------------------------------------------------------------------------",
                "DEDUCTIONS",
                "  PF                : Rs. " + safeNum(p.getPf()),
                "  TDS               : Rs. " + safeNum(p.getTds()),
                "  ESIC              : Rs. " + safeNum(p.getEsic()),
                "  Other Deductions  : Rs. " + safeNum(p.getOtherDeductions()),
                "  Total Deductions  : Rs. " + safeNum(p.getTotalDeductions()),
                "------------------------------------------------------------------------",
                "NET PAYABLE SALARY  : Rs. " + safeNum(p.getNetPayableSalary()),
                "Payment Date        : " + (p.getPaymentDate() != null ? p.getPaymentDate().toString() : "Pending")
        );

        StringBuilder stream = new StringBuilder();
        stream.append("BT\n/F1 11 Tf\n");
        int y = 760;
        for (int i = 0; i < lines.size(); i++) {
            String escaped = lines.get(i).replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)");
            if (i == 0) {
                stream.append("50 ").append(y).append(" Td (").append(escaped).append(") Tj\n");
            } else {
                stream.append("0 -18 Td (").append(escaped).append(") Tj\n");
            }
        }
        stream.append("ET\n");
        byte[] streamBytes = stream.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);

        List<String> objects = List.of(
                "1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n",
                "2 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n",
                "3 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>\nendobj\n",
                "4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Courier >>\nendobj\n",
                "5 0 obj\n<< /Length " + streamBytes.length + " >>\nstream\n" + stream + "endstream\nendobj\n"
        );

        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        try {
            baos.write("%PDF-1.4\n".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            int[] offsets = new int[objects.size() + 1];
            for (int i = 0; i < objects.size(); i++) {
                offsets[i + 1] = baos.size();
                baos.write(objects.get(i).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            }
            int xrefPos = baos.size();
            StringBuilder xref = new StringBuilder("xref\n0 " + (objects.size() + 1) + "\n0000000000 65535 f \n");
            for (int i = 1; i <= objects.size(); i++) {
                xref.append(String.format("%010d 00000 n \n", offsets[i]));
            }
            xref.append("trailer\n<< /Size ").append(objects.size() + 1).append(" /Root 1 0 R >>\nstartxref\n")
                    .append(xrefPos).append("\n%%EOF\n");
            baos.write(xref.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        } catch (java.io.IOException e) {
            throw new RuntimeException("Failed to build payslip PDF", e);
        }
        return baos.toByteArray();
    }

    private String safeNum(BigDecimal val) {
        return val != null ? val.setScale(2, RoundingMode.HALF_UP).toPlainString() : "0.00";
    }

    @Transactional(readOnly = true)
    public List<StaffPayrollAuditLog> getAuditLogs(Long schoolId) {
        return payrollAuditLogRepository.findBySchoolIdOrderByCreatedAtDesc(schoolId);
    }

    private void recordAudit(Long schoolId, StaffPayroll payroll, String action, String prevStatus, String newStatus, String reason) {
        Long actorId = AuthContextHolder.get() != null ? AuthContextHolder.get().userId() : null;
        String actorName = actorId != null
                ? userRepository.findById(actorId).map(User::getName).orElse("User #" + actorId)
                : "System";
        StaffPayrollAuditLog log = new StaffPayrollAuditLog();
        log.setSchoolId(schoolId);
        log.setPayrollId(payroll.getId());
        log.setStaffId(payroll.getStaff().getId());
        log.setAction(action);
        log.setPreviousStatus(prevStatus);
        log.setNewStatus(newStatus);
        log.setNetAmount(payroll.getNetPayableSalary());
        log.setActorUserId(actorId);
        log.setActorName(actorName);
        log.setReason(reason);
        log.setCreatedAt(LocalDateTime.now());
        payrollAuditLogRepository.save(log);
    }

    private StaffPayrollDTO mapToDTO(StaffPayroll payroll) {
        StaffPayrollDTO dto = new StaffPayrollDTO();
        dto.setId(payroll.getId());
        dto.setSchoolId(payroll.getSchool().getId());
        dto.setStaffId(payroll.getStaff().getId());
        String staffName = ((payroll.getStaff().getFirstName() != null ? payroll.getStaff().getFirstName() : "") + " " +
                (payroll.getStaff().getLastName() != null ? payroll.getStaff().getLastName() : "")).trim();
        dto.setStaffName(staffName);
        dto.setPayrollMonth(payroll.getPayrollMonth());
        dto.setPayrollYear(payroll.getPayrollYear());
        dto.setBasicSalary(payroll.getBasicSalary());
        dto.setTotalEarnings(payroll.getTotalEarnings());
        dto.setTotalDeductions(payroll.getTotalDeductions());
        dto.setNetPayableSalary(payroll.getNetPayableSalary());
        dto.setStatus(payroll.getStatus());
        dto.setPaymentDate(payroll.getPaymentDate());
        dto.setWorkingDays(payroll.getWorkingDays());
        dto.setPayableDays(payroll.getPayableDays());
        dto.setAbsentDays(payroll.getAbsentDays());
        dto.setUnpaidLeaveDays(payroll.getUnpaidLeaveDays());
        dto.setLeaveDeduction(payroll.getLeaveDeduction());
        dto.setAdvanceDeduction(payroll.getAdvanceDeduction());
        dto.setHra(payroll.getHra());
        dto.setDa(payroll.getDa());
        dto.setTa(payroll.getTa());
        dto.setSpecialAllowance(payroll.getSpecialAllowance());
        dto.setPf(payroll.getPf());
        dto.setTds(payroll.getTds());
        dto.setEsic(payroll.getEsic());
        dto.setOtherDeductions(payroll.getOtherDeductions());
        dto.setIsReversed(payroll.getIsReversed());
        dto.setReversalReason(payroll.getReversalReason());
        return dto;
    }

    private StaffAdvanceDTO mapAdvanceToDTO(StaffAdvance advance) {
        String staffName = advance.getStaff() != null
                ? ((advance.getStaff().getFirstName() != null ? advance.getStaff().getFirstName() : "") + " " +
                (advance.getStaff().getLastName() != null ? advance.getStaff().getLastName() : "")).trim()
                : "Staff #" + (advance.getStaff() != null ? advance.getStaff().getId() : "");

        return StaffAdvanceDTO.builder()
                .id(advance.getId())
                .schoolId(advance.getSchool().getId())
                .staffId(advance.getStaff().getId())
                .staffName(staffName)
                .advanceDate(advance.getAdvanceDate())
                .amount(advance.getAmount())
                .reason(advance.getReason())
                .repaymentMethod(advance.getRepaymentMethod())
                .status(advance.getStatus())
                .recoveredAmount(advance.getRecoveredAmount())
                .build();
    }

    /**
     * Computes the exact unpaid leave days falling inside [monthStart, monthEnd] for an approved
     * leave record. Paid days covered by balance are allocated chronologically from startDate first,
     * so multi-month leaves (e.g. Nov 29 -> Dec 2 with 2 paid + 2 unpaid days) never over-deduct
     * across month boundaries. Days already marked ABSENT are skipped to prevent double deduction.
     */
    static BigDecimal computeUnpaidLeaveDaysInMonth(
            StaffLeave lv,
            LocalDate monthStart,
            LocalDate monthEnd,
            java.util.Set<LocalDate> absentDates
    ) {
        if (lv == null || lv.getStartDate() == null || lv.getEndDate() == null) {
            return BigDecimal.ZERO;
        }
        LocalDate ovStart = lv.getStartDate().isBefore(monthStart) ? monthStart : lv.getStartDate();
        LocalDate ovEnd = lv.getEndDate().isAfter(monthEnd) ? monthEnd : lv.getEndDate();
        if (ovEnd.isBefore(ovStart)) {
            return BigDecimal.ZERO;
        }

        boolean isHalfDay = lv.getDayType() != null
                && lv.getDayType().toUpperCase().contains("HALF")
                && lv.getStartDate().equals(lv.getEndDate());
        if (isHalfDay) {
            return (absentDates != null && absentDates.contains(ovStart))
                    ? BigDecimal.ZERO
                    : new BigDecimal("0.5");
        }

        long calendarDays = java.time.temporal.ChronoUnit.DAYS.between(lv.getStartDate(), lv.getEndDate()) + 1;
        BigDecimal totalDays = (lv.getNumberOfDays() != null && lv.getNumberOfDays().compareTo(BigDecimal.ZERO) > 0)
                ? lv.getNumberOfDays()
                : BigDecimal.valueOf(calendarDays);

        BigDecimal unpaidDays = (lv.getUnpaidDays() != null && lv.getUnpaidDays().compareTo(BigDecimal.ZERO) >= 0)
                ? lv.getUnpaidDays().min(totalDays)
                : totalDays;

        BigDecimal paidDays = totalDays.subtract(unpaidDays).max(BigDecimal.ZERO);
        long paidWholeDays = paidDays.longValue();
        BigDecimal paidFraction = paidDays.subtract(BigDecimal.valueOf(paidWholeDays));

        LocalDate unpaidStartDate = lv.getStartDate().plusDays(paidWholeDays);
        LocalDate loopStart = unpaidStartDate.isAfter(ovStart) ? unpaidStartDate : ovStart;
        if (ovEnd.isBefore(loopStart)) {
            return BigDecimal.ZERO;
        }

        BigDecimal result = BigDecimal.ZERO;
        for (LocalDate d = loopStart; !d.isAfter(ovEnd); d = d.plusDays(1)) {
            if (absentDates != null && absentDates.contains(d)) {
                continue;
            }
            if (d.equals(unpaidStartDate) && paidFraction.compareTo(BigDecimal.ZERO) > 0) {
                result = result.add(BigDecimal.ONE.subtract(paidFraction));
            } else {
                result = result.add(BigDecimal.ONE);
            }
        }
        return result;
    }
}
