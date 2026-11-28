package com.school.erp.service.hr;

import com.school.erp.dto.hr.SchoolLeaveTypeDTO;
import com.school.erp.dto.hr.SchoolLeaveTypeRequest;
import com.school.erp.dto.hr.StaffLeaveBalanceDTO;
import com.school.erp.dto.hr.StaffLeaveBalanceUpdateRequest;
import com.school.erp.dto.hr.StaffLeaveDTO;
import com.school.erp.dto.hr.StaffLeaveRequest;
import com.school.erp.entity.hr.Staff;
import com.school.erp.entity.hr.SchoolLeaveType;
import com.school.erp.entity.hr.StaffLeave;
import com.school.erp.entity.hr.StaffLeaveBalance;
import com.school.erp.entity.notification.NotificationPriority;
import com.school.erp.entity.notification.NotificationType;
import com.school.erp.entity.superadmin.School;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.repository.hr.SchoolLeaveTypeRepository;
import com.school.erp.repository.hr.StaffLeaveBalanceRepository;
import com.school.erp.repository.hr.StaffLeaveRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.service.notification.NotificationService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.temporal.ChronoUnit;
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
    private NotificationService notificationService;

    @Transactional
    public StaffLeaveDTO applyLeave(Long schoolId, StaffLeaveRequest request) {
        Long targetStaffId = request.getStaffId();
        Staff staff = (targetStaffId != null ? staffRepository.findByIdAndSchoolId(targetStaffId, schoolId) : java.util.Optional.<Staff>empty())
                .or(() -> targetStaffId != null ? staffRepository.findBySchoolIdAndUserId(schoolId, targetStaffId) : java.util.Optional.empty())
                .or(() -> targetStaffId != null ? staffRepository.findByUserId(targetStaffId).filter(s -> s.getSchool() != null && s.getSchool().getId().equals(schoolId)) : java.util.Optional.empty())
                .or(() -> {
                    if (com.school.erp.security.AuthContextHolder.get() != null && com.school.erp.security.AuthContextHolder.get().userId() != null) {
                        return staffRepository.findBySchoolIdAndUserId(schoolId, com.school.erp.security.AuthContextHolder.get().userId())
                                .or(() -> staffRepository.findByUserId(com.school.erp.security.AuthContextHolder.get().userId()));
                    }
                    return java.util.Optional.empty();
                })
                .orElseThrow(() -> new RuntimeException("Staff not found"));

        SchoolLeaveType leaveType = leaveTypeRepository.findById(request.getLeaveTypeId())
                .orElseThrow(() -> new RuntimeException("Leave type not found"));

        if (!leaveType.getSchool().getId().equals(schoolId)) {
            throw new RuntimeException("Leave type doesn't belong to this school");
        }

        long days = ChronoUnit.DAYS.between(request.getStartDate(), request.getEndDate()) + 1;
        if (days <= 0) {
            throw new RuntimeException("End date must be after start date");
        }

        StaffLeave leave = new StaffLeave();
        leave.setSchool(staff.getSchool());
        leave.setStaff(staff);
        leave.setLeaveTypeId(leaveType.getId());
        leave.setStartDate(request.getStartDate());
        leave.setEndDate(request.getEndDate());
        leave.setNumberOfDays(BigDecimal.valueOf(days));
        leave.setReason(request.getReason());
        leave.setStatus(request.getStatus() != null ? request.getStatus() : "PENDING");
        leave.setReply(request.getReply());
        leave.setAttachmentFileId(request.getAttachmentFileId());
        leave.setAttachmentFileName(request.getAttachmentFileName());
        leave.setAttachmentUrl(request.getAttachmentUrl());

        StaffLeave saved = staffLeaveRepository.save(leave);
        StaffLeaveDTO dto = mapToDTO(saved);

        if (notificationService != null) {
            notificationService.notifySchoolAdmins(
                    schoolId,
                    NotificationType.LEAVE_REQUESTED,
                    NotificationPriority.HIGH,
                    "Staff Leave Request: " + dto.getStaffName(),
                    dto.getStaffName() + " applied for " + dto.getLeaveTypeName() + " (" + days + " day(s): "
                            + saved.getStartDate() + " to " + saved.getEndDate() + ").",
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

        Long approverStaffId = adminStaffId;
        if (approverStaffId == null && com.school.erp.security.AuthContextHolder.get() != null
                && com.school.erp.security.AuthContextHolder.get().userId() != null) {
            approverStaffId = staffRepository.findByUserId(com.school.erp.security.AuthContextHolder.get().userId())
                    .map(Staff::getId)
                    .orElse(null);
        }

        if (approverStaffId != null && leave.getStaff() != null && approverStaffId.equals(leave.getStaff().getId())) {
            throw new IllegalArgumentException("Staff cannot approve their own leave request");
        }

        leave.setStatus(status);
        if (approverComments != null && !approverComments.trim().isEmpty()) {
            leave.setReply(approverComments.trim());
        }
        if (approverStaffId != null) {
            leave.setApprovedBy(approverStaffId);
        } else if (com.school.erp.security.AuthContextHolder.get() != null
                && com.school.erp.security.AuthContextHolder.get().userId() != null) {
            leave.setApprovedBy(com.school.erp.security.AuthContextHolder.get().userId());
        } else {
            leave.setApprovedBy(null);
        }

        // Update Leave Balance if APPROVED
        if ("APPROVED".equalsIgnoreCase(status)) {
            StaffLeaveBalance balance = leaveBalanceRepository
                    .findByStaffIdAndLeaveTypeId(leave.getStaff().getId(), leave.getLeaveTypeId())
                    .orElseGet(() -> {
                        StaffLeaveBalance b = new StaffLeaveBalance();
                        b.setSchool(leave.getSchool());
                        b.setStaff(leave.getStaff());
                        b.setLeaveTypeId(leave.getLeaveTypeId());
                        b.setTotalLeaves(BigDecimal.ZERO);
                        b.setUsedLeaves(BigDecimal.ZERO);
                        b.setRemainingLeaves(BigDecimal.ZERO);
                        return b;
                    });
            
            BigDecimal days = leave.getNumberOfDays() != null ? leave.getNumberOfDays() : BigDecimal.ONE;
            balance.setUsedLeaves(balance.getUsedLeaves().add(days));
            balance.setRemainingLeaves(balance.getTotalLeaves().subtract(balance.getUsedLeaves()));
            leaveBalanceRepository.save(balance);
        }

        StaffLeave saved = staffLeaveRepository.save(leave);
        StaffLeaveDTO dto = mapToDTO(saved);

        if (notificationService != null && saved.getStaff() != null) {
            notificationService.notifyStaffMember(
                    schoolId,
                    saved.getStaff(),
                    NotificationType.LEAVE_STATUS_UPDATED,
                    NotificationPriority.HIGH,
                    "Leave Request " + saved.getStatus(),
                    "Your " + dto.getLeaveTypeName() + " request (" + saved.getStartDate() + " to " + saved.getEndDate()
                            + ") has been " + saved.getStatus().toLowerCase() + ".",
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

        return staffLeaveRepository.findBySchoolId(schoolId)
                .stream()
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
        return dto;
    }

    // Leave Types CRUD
    @Transactional(readOnly = true)
    public List<SchoolLeaveTypeDTO> getLeaveTypes(Long schoolId) {
        return leaveTypeRepository.findBySchoolId(schoolId).stream()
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
        staffLeaveRepository.delete(leave);
    }

    @Transactional(readOnly = true)
    public List<StaffLeaveBalanceDTO> getAllSchoolLeaveBalances(Long schoolId) {
        List<Staff> staffList = staffRepository.findBySchoolId(schoolId);
        List<StaffLeaveBalanceDTO> allBalances = new java.util.ArrayList<>();
        for (Staff staff : staffList) {
            allBalances.addAll(getStaffLeaveBalances(schoolId, staff.getId()));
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
