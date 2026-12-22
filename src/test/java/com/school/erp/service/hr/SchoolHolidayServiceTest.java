package com.school.erp.service.hr;

import com.school.erp.entity.hr.SchoolHoliday;
import com.school.erp.entity.hr.StaffLeave;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SchoolHolidayServiceTest {

    @Test
    void expandHolidayDatesClampsToRequestedRange() {
        SchoolHoliday h = new SchoolHoliday();
        h.setHolidayDate(LocalDate.of(2026, 12, 29));
        h.setEndDate(LocalDate.of(2027, 1, 2));
        h.setIsPaid(true);

        Set<LocalDate> decDates = new HashSet<>();
        SchoolHolidayService.expandHolidayDates(
                h, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), decDates
        );

        assertEquals(Set.of(
                LocalDate.of(2026, 12, 29),
                LocalDate.of(2026, 12, 30),
                LocalDate.of(2026, 12, 31)
        ), decDates);
    }

    @Test
    void paidHolidayIsExcludedFromUnpaidLeaveDeduction() {
        StaffLeave lv = new StaffLeave();
        lv.setStartDate(LocalDate.of(2026, 12, 24));
        lv.setEndDate(LocalDate.of(2026, 12, 26));
        lv.setNumberOfDays(new BigDecimal("3"));
        lv.setUnpaidDays(new BigDecimal("3"));
        lv.setDayType("FULL_DAY");
        lv.setIsUnpaid(true);
        lv.setStatus("APPROVED");

        // Dec 25 is a paid holiday -> only 2 days (Dec 24 & Dec 26) should be deducted
        BigDecimal unpaid = StaffPayrollService.computeUnpaidLeaveDaysInMonth(
                lv,
                LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 31),
                Set.of(LocalDate.of(2026, 12, 25))
        );

        assertTrue(new BigDecimal("2").compareTo(unpaid) == 0, "Expected 2 unpaid days but got " + unpaid);
    }
}
