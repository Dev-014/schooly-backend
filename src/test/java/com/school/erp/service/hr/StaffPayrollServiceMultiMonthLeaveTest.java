package com.school.erp.service.hr;

import com.school.erp.entity.hr.StaffLeave;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class StaffPayrollServiceMultiMonthLeaveTest {

    private static StaffLeave buildLeave(LocalDate start, LocalDate end, String days, String unpaidDays, String dayType) {
        StaffLeave lv = new StaffLeave();
        lv.setStartDate(start);
        lv.setEndDate(end);
        lv.setNumberOfDays(new BigDecimal(days));
        lv.setUnpaidDays(unpaidDays != null ? new BigDecimal(unpaidDays) : null);
        lv.setDayType(dayType);
        lv.setIsUnpaid(true);
        lv.setStatus("APPROVED");
        return lv;
    }

    private static void assertBigDecimalEquals(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual),
                () -> "Expected " + expected + " but got " + actual);
    }

    @Test
    void multiMonthPartiallyPaidLeaveAppliesPaidDaysFirst() {
        // 4-day leave: Nov 29 -> Dec 2; 2 days covered by paid balance, 2 days unpaid
        StaffLeave lv = buildLeave(
                LocalDate.of(2026, 11, 29),
                LocalDate.of(2026, 12, 2),
                "4",
                "2",
                "FULL_DAY"
        );

        BigDecimal novUnpaid = StaffPayrollService.computeUnpaidLeaveDaysInMonth(
                lv,
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30),
                Set.of()
        );
        BigDecimal decUnpaid = StaffPayrollService.computeUnpaidLeaveDaysInMonth(
                lv,
                LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 31),
                Set.of()
        );

        assertBigDecimalEquals("0", novUnpaid);
        assertBigDecimalEquals("2", decUnpaid);
    }

    @Test
    void multiMonthFullyUnpaidLeaveSplitsAcrossBothMonths() {
        // 4-day LWP: Nov 29 -> Dec 2; 0 paid, 4 unpaid
        StaffLeave lv = buildLeave(
                LocalDate.of(2026, 11, 29),
                LocalDate.of(2026, 12, 2),
                "4",
                "4",
                "FULL_DAY"
        );

        BigDecimal novUnpaid = StaffPayrollService.computeUnpaidLeaveDaysInMonth(
                lv,
                LocalDate.of(2026, 11, 1),
                LocalDate.of(2026, 11, 30),
                Set.of()
        );
        BigDecimal decUnpaid = StaffPayrollService.computeUnpaidLeaveDaysInMonth(
                lv,
                LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 31),
                Set.of()
        );

        assertBigDecimalEquals("2", novUnpaid);
        assertBigDecimalEquals("2", decUnpaid);
    }

    @Test
    void singleMonthPartiallyPaidLeaveDeductsOnlyExcessAndSkipsAbsentDates() {
        // Dec 10 -> Dec 13; 2 paid, 2 unpaid (Dec 12 & Dec 13). Dec 12 already marked ABSENT.
        StaffLeave lv = buildLeave(
                LocalDate.of(2026, 12, 10),
                LocalDate.of(2026, 12, 13),
                "4",
                "2",
                "FULL_DAY"
        );

        BigDecimal decUnpaid = StaffPayrollService.computeUnpaidLeaveDaysInMonth(
                lv,
                LocalDate.of(2026, 12, 1),
                LocalDate.of(2026, 12, 31),
                Set.of(LocalDate.of(2026, 12, 12))
        );

        assertBigDecimalEquals("1", decUnpaid);
    }

    @Test
    void halfDayUnpaidLeaveCountsHalfDayUnlessAbsent() {
        StaffLeave lv = buildLeave(
                LocalDate.of(2026, 12, 15),
                LocalDate.of(2026, 12, 15),
                "0.5",
                "0.5",
                "HALF_DAY_MORNING"
        );

        assertBigDecimalEquals("0.5", StaffPayrollService.computeUnpaidLeaveDaysInMonth(
                lv, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), Set.of()
        ));
        assertBigDecimalEquals("0", StaffPayrollService.computeUnpaidLeaveDaysInMonth(
                lv, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), Set.of(LocalDate.of(2026, 12, 15))
        ));
    }

    @Test
    void fractionalPaidBalanceSplitsBoundaryDayAcrossMonths() {
        // Nov 29 -> Dec 2 (4 days); 1.5 days paid, 2.5 days unpaid
        // Nov 29 (paid 1.0), Nov 30 (paid 0.5, unpaid 0.5), Dec 1 (unpaid 1.0), Dec 2 (unpaid 1.0)
        StaffLeave lv = buildLeave(
                LocalDate.of(2026, 11, 29),
                LocalDate.of(2026, 12, 2),
                "4",
                "2.5",
                "FULL_DAY"
        );

        assertBigDecimalEquals("0.5", StaffPayrollService.computeUnpaidLeaveDaysInMonth(
                lv, LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30), Set.of()
        ));
        assertBigDecimalEquals("2", StaffPayrollService.computeUnpaidLeaveDaysInMonth(
                lv, LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 31), Set.of()
        ));
    }
}
