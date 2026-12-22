package com.school.erp.service.hr;

import com.school.erp.dto.hr.SchoolLeaveTypeDTO;
import com.school.erp.dto.hr.SchoolLeaveTypeRequest;
import com.school.erp.dto.hr.StaffLeaveBalanceDTO;
import com.school.erp.dto.hr.StaffLeaveBalanceUpdateRequest;
import com.school.erp.dto.hr.StaffLeaveDTO;
import com.school.erp.dto.hr.StaffLeaveRequest;
import com.school.erp.entity.auth.User;
import com.school.erp.entity.hr.LeaveApprovalConfig;
import com.school.erp.entity.hr.Staff;
import com.school.erp.entity.hr.SchoolLeaveType;
import com.school.erp.entity.hr.StaffLeave;
import com.school.erp.entity.hr.StaffLeaveApprovalLog;
import com.school.erp.entity.hr.StaffLeaveBalance;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.entity.superadmin.School;
import com.school.erp.repository.auth.UserRepository;
import com.school.erp.repository.auth.UserRoleMappingRepository;
import com.school.erp.repository.hr.LeaveApprovalConfigRepository;
import com.school.erp.repository.hr.StaffLeaveApprovalLogRepository;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.repository.hr.SchoolLeaveTypeRepository;
import com.school.erp.repository.hr.StaffLeaveBalanceRepository;
import com.school.erp.repository.hr.StaffLeaveRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.service.auth.AuthorizationService;
import com.school.erp.service.notification.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class StaffLeaveService {

    private final StaffLeaveRepository staffLeaveRepository;
    private final StaffRepository staffRepository;
    private final SchoolLeaveTypeRepository leaveTypeRepository;
    private final StaffLeaveBalanceRepository leaveBalanceRepository;
    private final SchoolRepository schoolRepository;

    @Autowired(required = false)
    private LeaveApprovalConfigRepository approvalConfigRepository;

    @Autowired(required = false)
    private StaffLeaveApprovalLogRepository approvalLogRepository;

    @Autowired(required = false)
    private UserRepository userRepository;

    @Autowired(required = false)
    private UserRoleMappingRepository userRoleMappingRepository;

    @Autowired(required = false)
    private NotificationService notificationService;

    @Autowired(required = false)
    private StaffPayrollService staffPayrollService;

    @Autowired(required = false)
    private AuthorizationService authorizationService;

    private BigDecimal calculateWorkingLeaveDays(LocalDate start, LocalDate end, String dayType) {
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("End date must be after start date");
        }
        long workingDays = 0;
        for (LocalDate d = start; !d.isAfter(end); d = d.plusDays(1)) {
            if (d.getDayOfWeek() != DayOfWeek.SUNDAY) {
                workingDays++;
            }
        }
        if (workingDays == 0) {
            workingDays = java.time.temporal.ChronoUnit.DAYS.between(start, end) + 1;
        }
        if (workingDays == 1 && dayType != null && dayType.toUpperCase().contains("HALF")) {
            return new BigDecimal("0.5");
        }
        return BigDecimal.valueOf(workingDays);
    }

    @Transactional
    public StaffLeaveDTO applyLeave(Long schoolId, StaffLeaveRequest request) {
        var authCtx = AuthContextHolder.get();
        boolean isSelfServiceRole = authCtx != null
                && authCtx.userId() != null
                && authCtx.role() != null
                && (authCtx.role() == com.school.erp.entity.auth.UserRole.TEACHER
                || authCtx.role() == com.school.erp.entity.auth.UserRole.STAFF);

        Long targetStaffId = request.getStaffId();
        Staff staff;
        if (isSelfServiceRole) {
            // Self-service teachers/staff must always apply leave under their own staff record
            // so a client-supplied userId can never collide with another staff member's staff.id.
            Long uid = authCtx.userId();
            staff = staffRepository.findBySchoolIdAndUserId(schoolId, uid)
                    .or(() -> staffRepository.findByUserId(uid)
                            .filter(s -> s.getSchool() != null && s.getSchool().getId().equals(schoolId)))
                    .orElseThrow(() -> new RuntimeException("Staff profile not found for the logged-in user."));
        } else {
            staff = (targetStaffId != null ? staffRepository.findByIdAndSchoolId(targetStaffId, schoolId) : java.util.Optional.<Staff>empty())
                    .or(() -> targetStaffId != null ? staffRepository.findBySchoolIdAndUserId(schoolId, targetStaffId) : java.util.Optional.empty())
                    .or(() -> targetStaffId != null ? staffRepository.findByUserId(targetStaffId).filter(s -> s.getSchool() != null && s.getSchool().getId().equals(schoolId)) : java.util.Optional.empty())
                    .or(() -> {
                        if (authCtx != null && authCtx.userId() != null) {
                            return staffRepository.findBySchoolIdAndUserId(schoolId, authCtx.userId())
                                    .or(() -> staffRepository.findByUserId(authCtx.userId())
                                            .filter(s -> s.getSchool() != null && s.getSchool().getId().equals(schoolId)));
                        }
                        return java.util.Optional.empty();
                    })
                    .orElseThrow(() -> new RuntimeException("Staff not found"));
        }

        SchoolLeaveType leaveType = leaveTypeRepository.findById(request.getLeaveTypeId())
                .orElseThrow(() -> new RuntimeException("Leave type not found"));

        if (!leaveType.getSchool().getId().equals(schoolId)) {
            throw new RuntimeException("Leave type doesn't belong to this school");
        }

        if ("INACTIVE".equalsIgnoreCase(leaveType.getStatus())) {
            throw new IllegalArgumentException("Selected leave type is currently inactive.");
        }

        String cleanTypeName = leaveType.getName() != null ? leaveType.getName().trim().toLowerCase() : "";
        if (cleanTypeName.equals("holiday") || cleanTypeName.equals("holidays")
                || cleanTypeName.equals("public holiday") || cleanTypeName.equals("public holidays")) {
            throw new IllegalArgumentException("Holidays are automatically paid and cannot be applied as leave.");
        }

        String dayType = request.getDayType() != null && !request.getDayType().isBlank() ? request.getDayType() : "FULL_DAY";
        BigDecimal days = calculateWorkingLeaveDays(request.getStartDate(), request.getEndDate(), dayType);

        // Prevent duplicate or overlapping leave requests
        boolean hasOverlap = staffLeaveRepository.findBySchoolId(schoolId).stream()
                .filter(existing -> existing.getStaff() != null && existing.getStaff().getId().equals(staff.getId()))
                .filter(existing -> !"REJECTED".equalsIgnoreCase(existing.getStatus()) && !"CANCELLED".equalsIgnoreCase(existing.getStatus()))
                .anyMatch(existing -> existing.getStartDate() != null && existing.getEndDate() != null
                        && !request.getEndDate().isBefore(existing.getStartDate())
                        && !request.getStartDate().isAfter(existing.getEndDate()));
        if (hasOverlap) {
            throw new IllegalArgumentException("An overlapping leave request already exists for the selected dates.");
        }

        // Validate available leave balance for paid leave types
        boolean isPaid = leaveType.getIsPaid() == null || leaveType.getIsPaid();
        if (isPaid) {
            StaffLeaveBalance existingBal = leaveBalanceRepository.findByStaffIdAndLeaveTypeId(staff.getId(), leaveType.getId()).orElse(null);
            BigDecimal totalEntitlement = existingBal != null && existingBal.getTotalLeaves() != null
                    ? existingBal.getTotalLeaves()
                    : BigDecimal.valueOf(leaveType.getDaysAllowed() != null ? leaveType.getDaysAllowed() : 0);
            BigDecimal used = existingBal != null && existingBal.getUsedLeaves() != null
                    ? existingBal.getUsedLeaves()
                    : BigDecimal.ZERO;
            BigDecimal pendingReserved = Boolean.TRUE.equals(leaveType.getReserveOnPending())
                    ? staffLeaveRepository.findBySchoolId(schoolId).stream()
                        .filter(l -> l.getStaff() != null && l.getStaff().getId().equals(staff.getId())
                                && leaveType.getId().equals(l.getLeaveTypeId())
                                && "PENDING".equalsIgnoreCase(l.getStatus()))
                        .map(l -> l.getNumberOfDays() != null ? l.getNumberOfDays() : BigDecimal.ONE)
                        .reduce(BigDecimal.ZERO, BigDecimal::add)
                    : BigDecimal.ZERO;
            BigDecimal available = totalEntitlement.subtract(used).subtract(pendingReserved);
            if (available.compareTo(days) < 0) {
                throw new IllegalArgumentException("Insufficient leave balance for " + leaveType.getName()
                        + ". Available: " + available.stripTrailingZeros().toPlainString()
                        + " day(s), Requested: " + days.stripTrailingZeros().toPlainString() + " day(s).");
            }
        }

        StaffLeave leave = new StaffLeave();
        leave.setSchool(staff.getSchool());
        leave.setStaff(staff);
        leave.setLeaveTypeId(leaveType.getId());
        leave.setStartDate(request.getStartDate());
        leave.setEndDate(request.getEndDate());
        leave.setNumberOfDays(days);
        leave.setDayType(dayType);
        leave.setIsUnpaid(!isPaid);
        leave.setReason(request.getReason());
        leave.setStatus(request.getStatus() != null ? request.getStatus() : "PENDING");
        leave.setReply(request.getReply());
        leave.setAttachmentFileId(request.getAttachmentFileId());
        leave.setAttachmentFileName(request.getAttachmentFileName());
        leave.setAttachmentUrl(request.getAttachmentUrl());
        List<LeaveApprovalConfig> effectiveConfigs = resolveEffectiveConfigs(schoolId, staff.getDepartmentId());
        int initialLevel = effectiveConfigs.stream()
                .map(c -> c.getApprovalLevel() != null ? c.getApprovalLevel() : 1)
                .min(Integer::compareTo)
                .orElse(1);
        leave.setCurrentApprovalLevel(initialLevel);
        leave.setUnpaidDays(isPaid ? BigDecimal.ZERO : days);

        StaffLeave saved = staffLeaveRepository.save(leave);

        if (approvalLogRepository != null) {
            StaffLeaveApprovalLog log = new StaffLeaveApprovalLog();
            log.setSchoolId(schoolId);
            log.setStaffLeaveId(saved.getId());
            log.setApprovalLevel(1);
            log.setAction("SUBMITTED");
            log.setActorStaffId(staff.getId());
            log.setActorUserId(staff.getUserId());
            log.setActorName(((staff.getFirstName() != null ? staff.getFirstName() : "") + " " + (staff.getLastName() != null ? staff.getLastName() : "")).trim());
            log.setComments(request.getReason());
            log.setActedAt(LocalDateTime.now());
            approvalLogRepository.save(log);
        }

        StaffLeaveDTO dto = mapToDTO(saved);

        if (notificationService != null) {
            notificationService.notifySchoolAdmins(
                    schoolId,
                    NotificationType.LEAVE_REQUESTED,
                    NotificationPriority.HIGH,
                    "Staff Leave",
                    dto.getStaffName() + " applied for " + dto.getLeaveTypeName() + " (" + saved.getStartDate() + " to " + saved.getEndDate() + ").",
                    "/hr/leaves",
                    "Review Leave Request",
                    "STAFF_LEAVE",
                    String.valueOf(saved.getId()),
                    Map.of(
                            "leaveId", saved.getId(),
                            "staffId", staff.getId(),
                            "staffName", dto.getStaffName(),
                            "leaveTypeName", dto.getLeaveTypeName(),
                            "days", days
                    )
            );
        }

        return dto;
    }

    @Transactional
    public StaffLeaveDTO approveLeave(Long schoolId, Long leaveId, Long adminStaffId, String status) {
        return approveLeave(schoolId, leaveId, adminStaffId, status, null);
    }

    @Transactional
    public StaffLeaveDTO approveLeave(Long schoolId, Long leaveId, Long adminStaffId, String status, String approverComments) {
        StaffLeave leave = staffLeaveRepository.findById(leaveId)
                .orElseThrow(() -> new RuntimeException("Leave not found"));

        if (!leave.getSchool().getId().equals(schoolId)) {
            throw new RuntimeException("Leave doesn't belong to this school");
        }
        
        if (adminStaffId != null && leave.getStaff() != null && adminStaffId.equals(leave.getStaff().getId())) {
            throw new IllegalArgumentException("Staff cannot approve their own leave request");
        }

        Long actorUserId = AuthContextHolder.get() != null ? AuthContextHolder.get().userId() : null;
        Long approverStaffId = adminStaffId;
        if (approverStaffId == null && actorUserId != null) {
            approverStaffId = staffRepository.findBySchoolIdAndUserId(schoolId, actorUserId)
                    .or(() -> staffRepository.findByUserId(actorUserId))
                    .map(Staff::getId)
                    .orElse(null);
        }

        if (approverStaffId != null && leave.getStaff() != null && approverStaffId.equals(leave.getStaff().getId())) {
            throw new IllegalArgumentException("Staff cannot approve their own leave request");
        }

        if ("APPROVED".equalsIgnoreCase(leave.getStatus()) || "REJECTED".equalsIgnoreCase(leave.getStatus())) {
            throw new IllegalArgumentException("Leave request is already " + leave.getStatus().toLowerCase() + ".");
        }

        Long applicantDeptId = leave.getStaff() != null ? leave.getStaff().getDepartmentId() : null;
        List<LeaveApprovalConfig> activeConfigs = resolveEffectiveConfigs(schoolId, applicantDeptId);
        List<Integer> distinctLevels = activeConfigs.stream()
                .map(c -> c.getApprovalLevel() != null ? c.getApprovalLevel() : 1)
                .distinct()
                .sorted()
                .toList();

        int highestApprovedLevel = (approvalLogRepository != null && !distinctLevels.isEmpty())
                ? approvalLogRepository.findByStaffLeaveIdOrderByActedAtAsc(leaveId).stream()
                        .filter(l -> "APPROVED".equalsIgnoreCase(l.getAction()))
                        .mapToInt(l -> l.getApprovalLevel() != null ? l.getApprovalLevel() : 1)
                        .max()
                        .orElse(0)
                : 0;

        int currentRequiredLevel = distinctLevels.stream()
                .filter(lvl -> lvl > highestApprovedLevel)
                .findFirst()
                .orElse(distinctLevels.isEmpty() ? 1 : distinctLevels.get(distinctLevels.size() - 1));

        boolean isAdminOverride = false;
        if (activeConfigs.isEmpty() && actorUserId != null) {
            boolean hasEditPerm = isActorAdminOrSuperAdmin()
                    || (authorizationService != null
                    && authorizationService.hasPermission(schoolId, actorUserId, "leave_management.staff_leaves.edit"));
            if (!hasEditPerm) {
                throw new ForbiddenException("Access denied. Missing permission: leave_management.staff_leaves.edit");
            }
        } else if (!activeConfigs.isEmpty() && actorUserId != null) {
            boolean authorized = isAuthorizedForLevel(schoolId, leave, currentRequiredLevel, activeConfigs, actorUserId, approverStaffId);
            if (!authorized) {
                throw new ForbiddenException("You are not configured as an authorized Level " + currentRequiredLevel + " leave approver for this request.");
            }
            if (isActorAdminOrSuperAdmin() && !isExplicitlyConfiguredApprover(schoolId, leave, currentRequiredLevel, activeConfigs, actorUserId, approverStaffId)) {
                isAdminOverride = true;
            }
        }

        String previousStatus = leave.getStatus();
        String normalizedStatus = status != null ? status.toUpperCase() : "APPROVED";
        Integer nextLevel = "APPROVED".equals(normalizedStatus)
                ? distinctLevels.stream().filter(lvl -> lvl > currentRequiredLevel).findFirst().orElse(null)
                : null;
        boolean hasMoreLevels = nextLevel != null;

        if (hasMoreLevels) {
            leave.setStatus("PENDING");
            leave.setCurrentApprovalLevel(nextLevel);
            leave.setReply("Level " + currentRequiredLevel + " approved; awaiting Level " + nextLevel + " approval."
                    + (approverComments != null && !approverComments.isBlank() ? " (" + approverComments.trim() + ")" : ""));
        } else {
            leave.setStatus(normalizedStatus);
            leave.setCurrentApprovalLevel(currentRequiredLevel);
            if (approverComments != null && !approverComments.trim().isEmpty()) {
                leave.setReply(approverComments.trim());
                if ("REJECTED".equals(normalizedStatus)) {
                    leave.setRejectionReason(approverComments.trim());
                }
            }
        }
        leave.setApproverStaffId(approverStaffId);
        leave.setApprovedAt(LocalDateTime.now());
        if (approverStaffId != null) {
            leave.setApprovedBy(approverStaffId);
        } else if (actorUserId != null) {
            leave.setApprovedBy(actorUserId);
        } else {
            leave.setApprovedBy(null);
        }

        // Idempotent Leave Balance & Unpaid Days updates (only deduct when final level approves)
        boolean wasApproved = "APPROVED".equalsIgnoreCase(previousStatus);
        boolean isNowApproved = !hasMoreLevels && "APPROVED".equalsIgnoreCase(normalizedStatus);
        BigDecimal days = leave.getNumberOfDays() != null ? leave.getNumberOfDays() : BigDecimal.ONE;

        if (!wasApproved && isNowApproved) {
            SchoolLeaveType lt = leaveTypeRepository.findById(leave.getLeaveTypeId()).orElse(null);
            boolean isPaidType = lt == null || lt.getIsPaid() == null || lt.getIsPaid();
            if (isPaidType) {
                BigDecimal defaultQuota = lt != null && lt.getDaysAllowed() != null ? BigDecimal.valueOf(lt.getDaysAllowed()) : BigDecimal.ZERO;
                StaffLeaveBalance balance = leaveBalanceRepository
                        .findByStaffIdAndLeaveTypeId(leave.getStaff().getId(), leave.getLeaveTypeId())
                        .orElseGet(() -> {
                            StaffLeaveBalance b = new StaffLeaveBalance();
                            b.setSchool(leave.getSchool());
                            b.setStaff(leave.getStaff());
                            b.setLeaveTypeId(leave.getLeaveTypeId());
                            b.setTotalLeaves(defaultQuota);
                            b.setUsedLeaves(BigDecimal.ZERO);
                            b.setRemainingLeaves(defaultQuota);
                            return b;
                        });
                BigDecimal remainingBefore = balance.getTotalLeaves().subtract(balance.getUsedLeaves()).max(BigDecimal.ZERO);
                BigDecimal coveredDays = days.min(remainingBefore);
                BigDecimal excessDays = days.subtract(coveredDays).max(BigDecimal.ZERO);
                balance.setUsedLeaves(balance.getUsedLeaves().add(coveredDays));
                balance.setRemainingLeaves(balance.getTotalLeaves().subtract(balance.getUsedLeaves()).max(BigDecimal.ZERO));
                leaveBalanceRepository.save(balance);
                if (excessDays.compareTo(BigDecimal.ZERO) > 0) {
                    leave.setIsUnpaid(true);
                    leave.setUnpaidDays(excessDays);
                } else {
                    leave.setIsUnpaid(false);
                    leave.setUnpaidDays(BigDecimal.ZERO);
                }
            } else {
                leave.setIsUnpaid(true);
                leave.setUnpaidDays(days);
            }
        } else if (wasApproved && !isNowApproved) {
            BigDecimal prevUnpaid = leave.getUnpaidDays() != null ? leave.getUnpaidDays() : BigDecimal.ZERO;
            BigDecimal refundDays = days.subtract(prevUnpaid).max(BigDecimal.ZERO);
            leaveBalanceRepository.findByStaffIdAndLeaveTypeId(leave.getStaff().getId(), leave.getLeaveTypeId())
                    .ifPresent(balance -> {
                        BigDecimal newUsed = balance.getUsedLeaves().subtract(refundDays).max(BigDecimal.ZERO);
                        balance.setUsedLeaves(newUsed);
                        balance.setRemainingLeaves(balance.getTotalLeaves().subtract(newUsed).max(BigDecimal.ZERO));
                        leaveBalanceRepository.save(balance);
                    });
        }

        StaffLeave saved = staffLeaveRepository.save(leave);

        if (isNowApproved && staffPayrollService != null && saved.getStaff() != null) {
            staffPayrollService.recalculateDraftPayrollsForLeave(
                    schoolId, saved.getStaff().getId(), saved.getStartDate(), saved.getEndDate()
            );
        }

        if (approvalLogRepository != null) {
            String actorName = (actorUserId != null && userRepository != null)
                    ? userRepository.findById(actorUserId).map(User::getName).orElse("Approver #" + actorUserId)
                    : "Admin";
            String effectiveComments = isAdminOverride
                    ? (approverComments != null && !approverComments.isBlank() ? "[Admin Override] " + approverComments.trim() : "[Admin Override]")
                    : approverComments;
            StaffLeaveApprovalLog log = new StaffLeaveApprovalLog();
            log.setSchoolId(schoolId);
            log.setStaffLeaveId(saved.getId());
            log.setApprovalLevel(currentRequiredLevel);
            log.setAction(normalizedStatus);
            log.setActorUserId(actorUserId);
            log.setActorStaffId(approverStaffId);
            log.setActorName(actorName);
            log.setComments(effectiveComments);
            log.setActedAt(LocalDateTime.now());
            approvalLogRepository.save(log);
        }

        StaffLeaveDTO dto = mapToDTO(saved);

        if (notificationService != null && saved.getStaff() != null) {
            notificationService.notifyStaffMember(
                    schoolId,
                    saved.getStaff(),
                    NotificationType.LEAVE_STATUS_UPDATED,
                    NotificationPriority.HIGH,
                    "Staff Leave",
                    "Your " + dto.getLeaveTypeName() + " request has been " + saved.getStatus().toLowerCase() + ".",
                    "/hr/leaves",
                    "View Leave Status",
                    "STAFF_LEAVE",
                    String.valueOf(saved.getId()),
                    Map.of(
                            "leaveId", saved.getId(),
                            "status", saved.getStatus(),
                            "leaveTypeName", dto.getLeaveTypeName()
                    )
            );
        }

        return dto;
    }

    @Transactional(readOnly = true)
    public List<StaffLeaveDTO> getAllLeaves(Long schoolId) {
        List<SchoolLeaveType> leaveTypes = leaveTypeRepository.findBySchoolId(schoolId);
        java.util.Map<Long, String> typeMap = leaveTypes.stream()
                .collect(Collectors.toMap(SchoolLeaveType::getId, SchoolLeaveType::getName, (a, b) -> a));

        List<StaffLeave> leaves = staffLeaveRepository.findBySchoolId(schoolId);
        if (AuthContextHolder.get() != null
                && (AuthContextHolder.get().role() == com.school.erp.entity.auth.UserRole.TEACHER
                || AuthContextHolder.get().role() == com.school.erp.entity.auth.UserRole.STAFF)
                && AuthContextHolder.get().userId() != null) {
            Long uid = AuthContextHolder.get().userId();
            Long myStaffId = staffRepository.findBySchoolIdAndUserId(schoolId, uid)
                    .or(() -> staffRepository.findByUserId(uid)
                            .filter(s -> s.getSchool() != null && s.getSchool().getId().equals(schoolId)))
                    .map(Staff::getId)
                    .orElse(null);
            leaves = myStaffId == null
                    ? List.of()
                    : leaves.stream()
                        .filter(l -> l.getStaff() != null && myStaffId.equals(l.getStaff().getId()))
                        .toList();
        }

        return leaves.stream()
                .map(leave -> mapToDTO(leave, typeMap))
                .collect(Collectors.toList());
    }

    private StaffLeaveDTO mapToDTO(StaffLeave leave) {
        return mapToDTO(leave, null);
    }

    private StaffLeaveDTO mapToDTO(StaffLeave leave, java.util.Map<Long, String> typeMap) {
        StaffLeaveDTO dto = new StaffLeaveDTO();
        dto.setId(leave.getId());
        dto.setSchoolId(leave.getSchool() != null ? leave.getSchool().getId() : null);
        if (leave.getStaff() != null) {
            dto.setStaffId(leave.getStaff().getId());
            String firstName = leave.getStaff().getFirstName() != null ? leave.getStaff().getFirstName() : "";
            String lastName = leave.getStaff().getLastName() != null ? leave.getStaff().getLastName() : "";
            dto.setStaffName((firstName + " " + lastName).trim());
        }
        dto.setLeaveTypeId(leave.getLeaveTypeId());
        String typeName = null;
        if (typeMap != null && leave.getLeaveTypeId() != null) {
            typeName = typeMap.get(leave.getLeaveTypeId());
        }
        if (typeName == null && leave.getLeaveTypeId() != null) {
            typeName = leaveTypeRepository.findById(leave.getLeaveTypeId())
                    .map(SchoolLeaveType::getName)
                    .orElse("Leave Type " + leave.getLeaveTypeId());
        }
        dto.setLeaveTypeName(typeName != null ? typeName : "Leave Type " + leave.getLeaveTypeId());
        dto.setStartDate(leave.getStartDate());
        dto.setEndDate(leave.getEndDate());
        dto.setNumberOfDays(leave.getNumberOfDays());
        dto.setReason(leave.getReason());
        dto.setStatus(leave.getStatus());
        dto.setApprovedBy(leave.getApprovedBy());
        dto.setReply(leave.getReply());
        dto.setAttachmentFileId(leave.getAttachmentFileId());
        dto.setAttachmentFileName(leave.getAttachmentFileName());
        dto.setAttachmentUrl(leave.getAttachmentUrl());
        dto.setDayType(leave.getDayType());
        dto.setIsUnpaid(leave.getIsUnpaid());
        dto.setApprovedAt(leave.getApprovedAt());
        dto.setRejectionReason(leave.getRejectionReason());
        dto.setCurrentApprovalLevel(leave.getCurrentApprovalLevel() != null ? leave.getCurrentApprovalLevel() : 1);
        dto.setUnpaidDays(leave.getUnpaidDays() != null ? leave.getUnpaidDays() : BigDecimal.ZERO);
        return dto;
    }

    // Leave Types CRUD
    @Transactional(readOnly = true)
    public List<SchoolLeaveTypeDTO> getLeaveTypes(Long schoolId) {
        return leaveTypeRepository.findBySchoolId(schoolId).stream()
                .filter(lt -> lt.getStatus() == null || !"INACTIVE".equalsIgnoreCase(lt.getStatus()))
                .filter(lt -> {
                    String n = lt.getName() != null ? lt.getName().trim().toLowerCase() : "";
                    return !n.equals("holiday") && !n.equals("holidays")
                            && !n.equals("public holiday") && !n.equals("public holidays");
                })
                .map(this::mapLeaveTypeToDTO)
                .collect(Collectors.toList());
    }

    @Transactional
    public SchoolLeaveTypeDTO createLeaveType(Long schoolId, SchoolLeaveTypeRequest request) {
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new RuntimeException("School not found"));

        SchoolLeaveType leaveType = new SchoolLeaveType();
        leaveType.setSchool(school);
        leaveType.setName(request.getName());
        leaveType.setDaysAllowed(request.getDaysAllowed() != null ? request.getDaysAllowed() : 0);
        leaveType.setIsPaid(request.getIsPaid() != null ? request.getIsPaid() : true);
        leaveType.setApplicableRoles(request.getApplicableRoles());

        return mapLeaveTypeToDTO(leaveTypeRepository.save(leaveType));
    }

    @Transactional
    public SchoolLeaveTypeDTO updateLeaveType(Long schoolId, Long id, SchoolLeaveTypeRequest request) {
        SchoolLeaveType leaveType = leaveTypeRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Leave type not found"));

        if (!leaveType.getSchool().getId().equals(schoolId)) {
            throw new RuntimeException("Leave type doesn't belong to this school");
        }

        leaveType.setName(request.getName());
        if (request.getDaysAllowed() != null) {
            leaveType.setDaysAllowed(request.getDaysAllowed());
        }
        if (request.getIsPaid() != null) {
            leaveType.setIsPaid(request.getIsPaid());
        }
        leaveType.setApplicableRoles(request.getApplicableRoles());

        return mapLeaveTypeToDTO(leaveTypeRepository.save(leaveType));
    }

    @Transactional
    public void deleteLeaveType(Long schoolId, Long id) {
        SchoolLeaveType leaveType = leaveTypeRepository.findById(id)
                .orElseThrow(() -> new RuntimeException("Leave type not found"));

        if (!leaveType.getSchool().getId().equals(schoolId)) {
            throw new RuntimeException("Leave type doesn't belong to this school");
        }

        leaveTypeRepository.delete(leaveType);
    }

    private SchoolLeaveTypeDTO mapLeaveTypeToDTO(SchoolLeaveType lt) {
        return SchoolLeaveTypeDTO.builder()
                .id(lt.getId())
                .schoolId(lt.getSchool().getId())
                .name(lt.getName())
                .daysAllowed(lt.getDaysAllowed())
                .isPaid(lt.getIsPaid())
                .applicableRoles(lt.getApplicableRoles())
                .build();
    }

    // Leave Balances
    @Transactional(readOnly = true)
    public List<StaffLeaveBalanceDTO> getStaffLeaveBalances(Long schoolId, Long staffId) {
        Staff staff = staffRepository.findByIdAndSchoolId(staffId, schoolId)
                .orElseThrow(() -> new RuntimeException("Staff not found in this school"));

        List<SchoolLeaveType> leaveTypes = leaveTypeRepository.findBySchoolId(schoolId);
        List<StaffLeaveBalance> existingBalances = leaveBalanceRepository.findByStaffId(staffId);
        java.util.Map<Long, StaffLeaveBalance> balanceMap = existingBalances.stream()
                .collect(Collectors.toMap(StaffLeaveBalance::getLeaveTypeId, b -> b, (b1, b2) -> b1));

        String staffName = ((staff.getFirstName() != null ? staff.getFirstName() : "") + " " +
                (staff.getLastName() != null ? staff.getLastName() : "")).trim();

        return buildStaffLeaveBalances(schoolId, staff, staffName, leaveTypes, balanceMap);
    }

    private List<StaffLeaveBalanceDTO> buildStaffLeaveBalances(
            Long schoolId,
            Staff staff,
            String staffName,
            List<SchoolLeaveType> leaveTypes,
            java.util.Map<Long, StaffLeaveBalance> balanceMap
    ) {
        return leaveTypes.stream().map(lt -> {
            StaffLeaveBalance bal = balanceMap.get(lt.getId());
            BigDecimal total = bal != null && bal.getTotalLeaves() != null
                    ? bal.getTotalLeaves()
                    : BigDecimal.valueOf(lt.getDaysAllowed() != null ? lt.getDaysAllowed() : 0);
            BigDecimal used = bal != null && bal.getUsedLeaves() != null
                    ? bal.getUsedLeaves()
                    : BigDecimal.ZERO;
            BigDecimal remaining = bal != null && bal.getRemainingLeaves() != null
                    ? bal.getRemainingLeaves()
                    : total.subtract(used);

            return StaffLeaveBalanceDTO.builder()
                    .id(bal != null ? bal.getId() : null)
                    .schoolId(schoolId)
                    .staffId(staff.getId())
                    .staffName(staffName)
                    .leaveTypeId(lt.getId())
                    .leaveTypeName(lt.getName())
                    .totalLeaves(total)
                    .usedLeaves(used)
                    .remainingLeaves(remaining)
                    .build();
        }).collect(Collectors.toList());
    }

    @Transactional
    public StaffLeaveBalanceDTO updateStaffLeaveBalance(Long schoolId, Long staffId, StaffLeaveBalanceUpdateRequest request) {
        Staff staff = staffRepository.findByIdAndSchoolId(staffId, schoolId)
                .orElseThrow(() -> new RuntimeException("Staff not found in this school"));

        SchoolLeaveType leaveType = leaveTypeRepository.findById(request.getLeaveTypeId())
                .orElseThrow(() -> new RuntimeException("Leave type not found"));

        if (!leaveType.getSchool().getId().equals(schoolId)) {
            throw new RuntimeException("Leave type does not belong to this school");
        }

        StaffLeaveBalance balance = leaveBalanceRepository
                .findByStaffIdAndLeaveTypeId(staffId, request.getLeaveTypeId())
                .orElseGet(() -> {
                    StaffLeaveBalance newBal = new StaffLeaveBalance();
                    newBal.setSchool(staff.getSchool());
                    newBal.setStaff(staff);
                    newBal.setLeaveTypeId(leaveType.getId());
                    newBal.setUsedLeaves(BigDecimal.ZERO);
                    return newBal;
                });

        balance.setTotalLeaves(request.getTotalLeaves());
        if (request.getUsedLeaves() != null) {
            balance.setUsedLeaves(request.getUsedLeaves());
        }
        if (request.getRemainingLeaves() != null) {
            balance.setRemainingLeaves(request.getRemainingLeaves());
        } else {
            balance.setRemainingLeaves(balance.getTotalLeaves().subtract(balance.getUsedLeaves()));
        }

        StaffLeaveBalance saved = leaveBalanceRepository.save(balance);
        String staffName = ((staff.getFirstName() != null ? staff.getFirstName() : "") + " " +
                (staff.getLastName() != null ? staff.getLastName() : "")).trim();

        return StaffLeaveBalanceDTO.builder()
                .id(saved.getId())
                .schoolId(schoolId)
                .staffId(staff.getId())
                .staffName(staffName)
                .leaveTypeId(leaveType.getId())
                .leaveTypeName(leaveType.getName())
                .totalLeaves(saved.getTotalLeaves())
                .usedLeaves(saved.getUsedLeaves())
                .remainingLeaves(saved.getRemainingLeaves())
                .build();
    }

    @Transactional
    public void deleteLeave(Long schoolId, Long leaveId) {
        StaffLeave leave = staffLeaveRepository.findById(leaveId)
                .orElseThrow(() -> new RuntimeException("Leave record not found"));
        if (leave.getSchool() == null || !leave.getSchool().getId().equals(schoolId)) {
            throw new RuntimeException("Leave record does not belong to this school");
        }
        if ("APPROVED".equalsIgnoreCase(leave.getStatus()) && leave.getStaff() != null) {
            BigDecimal days = leave.getNumberOfDays() != null ? leave.getNumberOfDays() : BigDecimal.ONE;
            BigDecimal unpaid = leave.getUnpaidDays() != null ? leave.getUnpaidDays() : BigDecimal.ZERO;
            BigDecimal refundDays = days.subtract(unpaid).max(BigDecimal.ZERO);
            leaveBalanceRepository.findByStaffIdAndLeaveTypeId(leave.getStaff().getId(), leave.getLeaveTypeId())
                    .ifPresent(balance -> {
                        BigDecimal newUsed = balance.getUsedLeaves().subtract(refundDays).max(BigDecimal.ZERO);
                        balance.setUsedLeaves(newUsed);
                        balance.setRemainingLeaves(balance.getTotalLeaves().subtract(newUsed).max(BigDecimal.ZERO));
                        leaveBalanceRepository.save(balance);
                    });
            Long staffId = leave.getStaff().getId();
            LocalDate sDate = leave.getStartDate();
            LocalDate eDate = leave.getEndDate();
            staffLeaveRepository.delete(leave);
            if (staffPayrollService != null) {
                staffPayrollService.recalculateDraftPayrollsForLeave(schoolId, staffId, sDate, eDate);
            }
            return;
        }
        staffLeaveRepository.delete(leave);
    }

    private List<LeaveApprovalConfig> resolveEffectiveConfigs(Long schoolId, Long applicantDeptId) {
        if (approvalConfigRepository == null) return List.of();
        List<LeaveApprovalConfig> all = approvalConfigRepository.findBySchoolIdAndIsActiveTrueOrderByApprovalLevelAscIdAsc(schoolId);
        if (all.isEmpty()) return List.of();
        Map<Integer, List<LeaveApprovalConfig>> byLevel = all.stream()
                .collect(Collectors.groupingBy(c -> c.getApprovalLevel() != null ? c.getApprovalLevel() : 1));
        List<LeaveApprovalConfig> result = new java.util.ArrayList<>();
        byLevel.keySet().stream().sorted().forEach(lvl -> {
            List<LeaveApprovalConfig> lvlConfigs = byLevel.get(lvl);
            List<LeaveApprovalConfig> deptMatches = applicantDeptId != null
                    ? lvlConfigs.stream().filter(c -> applicantDeptId.equals(c.getDepartmentId())).toList()
                    : List.of();
            if (!deptMatches.isEmpty()) {
                result.addAll(deptMatches);
            } else {
                lvlConfigs.stream().filter(c -> c.getDepartmentId() == null).forEach(result::add);
            }
        });
        return result;
    }

    private boolean isActorAdminOrSuperAdmin() {
        var ctx = AuthContextHolder.get();
        if (ctx == null || ctx.role() == null) return false;
        String r = ctx.role().name();
        return "ADMIN".equalsIgnoreCase(r) || "SUPER_ADMIN".equalsIgnoreCase(r);
    }

    private boolean isAuthorizedForLevel(Long schoolId, StaffLeave leave, int level,
                                         List<LeaveApprovalConfig> activeConfigs, Long actorUserId, Long actorStaffId) {
        if (isActorAdminOrSuperAdmin()) return true;
        return isExplicitlyConfiguredApprover(schoolId, leave, level, activeConfigs, actorUserId, actorStaffId);
    }

    private boolean isExplicitlyConfiguredApprover(Long schoolId, StaffLeave leave, int level,
                                                   List<LeaveApprovalConfig> activeConfigs, Long actorUserId, Long actorStaffId) {
        List<String> actorRoleIds = (userRoleMappingRepository != null && actorUserId != null)
                ? userRoleMappingRepository.findBySchoolIdAndUserIdAndIsActiveTrue(schoolId, actorUserId)
                        .stream().map(m -> m.getRole().getId()).toList()
                : List.of();
        String ctxRole = AuthContextHolder.get() != null && AuthContextHolder.get().role() != null
                ? AuthContextHolder.get().role().name()
                : null;

        return activeConfigs.stream()
                .filter(cfg -> (cfg.getApprovalLevel() != null ? cfg.getApprovalLevel() : 1) == level)
                .anyMatch(cfg -> {
                    if ("REPORTING_MANAGER".equalsIgnoreCase(cfg.getApproverType())) {
                        Long mgrId = leave.getStaff() != null ? leave.getStaff().getReportingManagerId() : null;
                        if (mgrId == null) return false; // Fallback to ADMIN only
                        Staff mgr = staffRepository.findByIdAndSchoolId(mgrId, schoolId).orElse(null);
                        if (mgr == null || "INACTIVE".equalsIgnoreCase(mgr.getStatus())) return false; // Fallback to ADMIN
                        return actorStaffId != null && actorStaffId.equals(mgrId);
                    }
                    if ("STAFF".equalsIgnoreCase(cfg.getApproverType())) {
                        return actorStaffId != null && actorStaffId.equals(cfg.getStaffId());
                    }
                    if ("ROLE".equalsIgnoreCase(cfg.getApproverType()) && cfg.getRoleId() != null) {
                        return actorRoleIds.contains(cfg.getRoleId())
                                || (ctxRole != null && (ctxRole.equalsIgnoreCase(cfg.getRoleId())
                                || ("ROLE_" + ctxRole).equalsIgnoreCase(cfg.getRoleId())));
                    }
                    return false;
                });
    }

    @Transactional(readOnly = true)
    public List<StaffLeaveDTO> getPendingApprovals(Long schoolId) {
        var ctx = AuthContextHolder.get();
        Long actorUserId = ctx != null ? ctx.userId() : null;
        Long actorStaffId = actorUserId != null
                ? staffRepository.findBySchoolIdAndUserId(schoolId, actorUserId)
                        .or(() -> staffRepository.findByUserId(actorUserId))
                        .map(Staff::getId)
                        .orElse(null)
                : null;

        List<SchoolLeaveType> leaveTypes = leaveTypeRepository.findBySchoolId(schoolId);
        Map<Long, String> typeMap = leaveTypes.stream()
                .collect(Collectors.toMap(SchoolLeaveType::getId, SchoolLeaveType::getName, (a, b) -> a));

        return staffLeaveRepository.findBySchoolId(schoolId).stream()
                .filter(l -> "PENDING".equalsIgnoreCase(l.getStatus()))
                .filter(l -> actorStaffId == null || l.getStaff() == null || !actorStaffId.equals(l.getStaff().getId()))
                .filter(l -> {
                    Long deptId = l.getStaff() != null ? l.getStaff().getDepartmentId() : null;
                    List<LeaveApprovalConfig> effective = resolveEffectiveConfigs(schoolId, deptId);
                    if (effective.isEmpty()) {
                        return isActorAdminOrSuperAdmin()
                                || (authorizationService != null && actorUserId != null
                                && authorizationService.hasPermission(schoolId, actorUserId, "leave_management.staff_leaves.edit"));
                    }
                    int reqLevel = l.getCurrentApprovalLevel() != null ? l.getCurrentApprovalLevel() : 1;
                    return isAuthorizedForLevel(schoolId, l, reqLevel, effective, actorUserId, actorStaffId);
                })
                .map(l -> mapToDTO(l, typeMap))
                .collect(Collectors.toList());
    }

    @Transactional(readOnly = true)
    public List<LeaveApprovalConfig> getApprovalConfigs(Long schoolId) {
        return approvalConfigRepository.findBySchoolIdOrderByApprovalLevelAscIdAsc(schoolId);
    }

    @Transactional
    public LeaveApprovalConfig saveApprovalConfig(Long schoolId, LeaveApprovalConfig req) {
        LeaveApprovalConfig cfg = req.getId() != null
                ? approvalConfigRepository.findById(req.getId()).orElse(new LeaveApprovalConfig())
                : new LeaveApprovalConfig();
        cfg.setSchoolId(schoolId);
        cfg.setApprovalLevel(req.getApprovalLevel() != null ? req.getApprovalLevel() : 1);
        cfg.setApproverType(req.getApproverType() != null ? req.getApproverType() : "ROLE");
        cfg.setRoleId(req.getRoleId());
        cfg.setStaffId(req.getStaffId());
        cfg.setDepartmentId(req.getDepartmentId());
        cfg.setResponsibilities(req.getResponsibilities());
        cfg.setIsActive(req.getIsActive() != null ? req.getIsActive() : true);
        cfg.setUpdatedAt(LocalDateTime.now());
        if (cfg.getCreatedAt() == null) {
            cfg.setCreatedAt(LocalDateTime.now());
        }
        return approvalConfigRepository.save(cfg);
    }

    @Transactional
    public void deleteApprovalConfig(Long schoolId, Long configId) {
        LeaveApprovalConfig cfg = approvalConfigRepository.findById(configId)
                .orElseThrow(() -> new RuntimeException("Approval config not found"));
        if (!schoolId.equals(cfg.getSchoolId())) {
            throw new RuntimeException("Config does not belong to this school");
        }
        approvalConfigRepository.delete(cfg);
    }

    @Transactional(readOnly = true)
    public List<StaffLeaveApprovalLog> getApprovalLogs(Long leaveId) {
        return approvalLogRepository.findByStaffLeaveIdOrderByActedAtAsc(leaveId);
    }

    @Transactional(readOnly = true)
    public List<StaffLeaveBalanceDTO> getAllSchoolLeaveBalances(Long schoolId) {
        List<Staff> staffList = staffRepository.findBySchoolId(schoolId);
        if (staffList.isEmpty()) {
            return List.of();
        }
        List<SchoolLeaveType> leaveTypes = leaveTypeRepository.findBySchoolId(schoolId);
        if (leaveTypes.isEmpty()) {
            return List.of();
        }
        java.util.Map<Long, java.util.Map<Long, StaffLeaveBalance>> balancesByStaffId = leaveBalanceRepository.findBySchoolId(schoolId)
                .stream()
                .filter(b -> b.getStaff() != null && b.getStaff().getId() != null)
                .collect(Collectors.groupingBy(
                        b -> b.getStaff().getId(),
                        Collectors.toMap(StaffLeaveBalance::getLeaveTypeId, b -> b, (b1, b2) -> b1)
                ));

        List<StaffLeaveBalanceDTO> allBalances = new java.util.ArrayList<>(staffList.size() * leaveTypes.size());
        for (Staff staff : staffList) {
            String staffName = ((staff.getFirstName() != null ? staff.getFirstName() : "") + " " +
                    (staff.getLastName() != null ? staff.getLastName() : "")).trim();
            java.util.Map<Long, StaffLeaveBalance> staffMap = balancesByStaffId.getOrDefault(staff.getId(), java.util.Map.of());
            allBalances.addAll(buildStaffLeaveBalances(schoolId, staff, staffName, leaveTypes, staffMap));
        }
        return allBalances;
    }

    @Transactional
    public List<StaffLeaveBalanceDTO> allotLeaveByRole(
            Long schoolId,
            String roleName,
            java.util.Map<Long, BigDecimal> allotments) {
        List<Staff> staffList = staffRepository.findBySchoolId(schoolId);
        List<StaffLeaveBalanceDTO> updated = new java.util.ArrayList<>();

        for (Staff staff : staffList) {
            boolean matchesRole = roleName == null || roleName.isBlank() || "ALL".equalsIgnoreCase(roleName);
            if (!matchesRole && staff.getDesignation() != null) {
                matchesRole = staff.getDesignation().equalsIgnoreCase(roleName.trim());
            }
            if (!matchesRole) {
                continue;
            }
            for (java.util.Map.Entry<Long, BigDecimal> entry : allotments.entrySet()) {
                if (entry.getValue() == null) continue;
                StaffLeaveBalanceUpdateRequest req = new StaffLeaveBalanceUpdateRequest();
                req.setLeaveTypeId(entry.getKey());
                req.setTotalLeaves(entry.getValue());
                updated.add(updateStaffLeaveBalance(schoolId, staff.getId(), req));
            }
        }
        return updated;
    }
}
