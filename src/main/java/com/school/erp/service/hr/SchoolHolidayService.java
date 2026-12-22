package com.school.erp.service.hr;

import com.school.erp.dto.hr.SchoolHolidayDTO;
import com.school.erp.dto.hr.SchoolHolidayRequest;
import com.school.erp.entity.hr.SchoolHoliday;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.ResourceNotFoundException;
import com.school.erp.repository.hr.SchoolHolidayRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class SchoolHolidayService {

    private final SchoolHolidayRepository holidayRepository;
    private final SchoolRepository schoolRepository;

    @Transactional(readOnly = true)
    public List<SchoolHolidayDTO> getHolidays(Long schoolId, LocalDate startDate, LocalDate endDate) {
        List<SchoolHoliday> list = (startDate != null && endDate != null)
                ? holidayRepository.findActiveOverlapping(schoolId, startDate, endDate)
                : holidayRepository.findBySchoolIdAndStatusOrderByHolidayDateAsc(schoolId, "ACTIVE");
        return list.stream().map(this::mapToDTO).toList();
    }

    @Transactional(readOnly = true)
    public Set<LocalDate> getPaidHolidayDatesInRange(Long schoolId, LocalDate startDate, LocalDate endDate) {
        Set<LocalDate> dates = new HashSet<>();
        if (schoolId == null || startDate == null || endDate == null || endDate.isBefore(startDate)) {
            return dates;
        }
        List<SchoolHoliday> holidays = holidayRepository.findActiveOverlapping(schoolId, startDate, endDate);
        for (SchoolHoliday h : holidays) {
            if (Boolean.FALSE.equals(h.getIsPaid())) continue;
            expandHolidayDates(h, startDate, endDate, dates);
        }
        return dates;
    }

    static void expandHolidayDates(SchoolHoliday h, LocalDate rangeStart, LocalDate rangeEnd, Set<LocalDate> target) {
        if (h == null || h.getHolidayDate() == null) return;
        LocalDate hEnd = (h.getEndDate() != null && !h.getEndDate().isBefore(h.getHolidayDate()))
                ? h.getEndDate()
                : h.getHolidayDate();
        LocalDate from = h.getHolidayDate().isBefore(rangeStart) ? rangeStart : h.getHolidayDate();
        LocalDate to = hEnd.isAfter(rangeEnd) ? rangeEnd : hEnd;
        for (LocalDate d = from; !d.isAfter(to); d = d.plusDays(1)) {
            target.add(d);
        }
    }

    @Transactional
    public SchoolHolidayDTO createHoliday(Long schoolId, SchoolHolidayRequest request) {
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("School not found with id: " + schoolId));
        validateDateRange(request.getHolidayDate(), request.getEndDate());

        SchoolHoliday holiday = new SchoolHoliday();
        holiday.setSchool(school);
        holiday.setName(request.getName().trim());
        holiday.setHolidayDate(request.getHolidayDate());
        holiday.setEndDate(request.getEndDate() != null ? request.getEndDate() : request.getHolidayDate());
        holiday.setHolidayType(request.getHolidayType() != null && !request.getHolidayType().isBlank()
                ? request.getHolidayType().trim().toUpperCase()
                : "SCHOOL");
        holiday.setDescription(request.getDescription());
        holiday.setIsPaid(request.getIsPaid() != null ? request.getIsPaid() : Boolean.TRUE);
        holiday.setStatus("ACTIVE");
        return mapToDTO(holidayRepository.save(holiday));
    }

    @Transactional
    public SchoolHolidayDTO updateHoliday(Long schoolId, Long id, SchoolHolidayRequest request) {
        SchoolHoliday holiday = holidayRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Holiday not found with id: " + id));
        validateDateRange(request.getHolidayDate(), request.getEndDate());

        holiday.setName(request.getName().trim());
        holiday.setHolidayDate(request.getHolidayDate());
        holiday.setEndDate(request.getEndDate() != null ? request.getEndDate() : request.getHolidayDate());
        if (request.getHolidayType() != null && !request.getHolidayType().isBlank()) {
            holiday.setHolidayType(request.getHolidayType().trim().toUpperCase());
        }
        holiday.setDescription(request.getDescription());
        if (request.getIsPaid() != null) {
            holiday.setIsPaid(request.getIsPaid());
        }
        return mapToDTO(holidayRepository.save(holiday));
    }

    @Transactional
    public void deleteHoliday(Long schoolId, Long id) {
        SchoolHoliday holiday = holidayRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ResourceNotFoundException("Holiday not found with id: " + id));
        holidayRepository.delete(holiday);
    }

    private void validateDateRange(LocalDate start, LocalDate end) {
        if (start == null) {
            throw new IllegalArgumentException("Holiday start date is required.");
        }
        if (end != null && end.isBefore(start)) {
            throw new IllegalArgumentException("Holiday end date cannot be before start date.");
        }
    }

    private SchoolHolidayDTO mapToDTO(SchoolHoliday h) {
        return SchoolHolidayDTO.builder()
                .id(h.getId())
                .schoolId(h.getSchool() != null ? h.getSchool().getId() : null)
                .name(h.getName())
                .holidayDate(h.getHolidayDate())
                .endDate(h.getEndDate())
                .holidayType(h.getHolidayType())
                .description(h.getDescription())
                .isPaid(h.getIsPaid())
                .status(h.getStatus())
                .build();
    }
}
