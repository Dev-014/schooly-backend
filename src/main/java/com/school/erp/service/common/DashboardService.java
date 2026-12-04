package com.school.erp.service.common;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.school.erp.dto.dashboard.ActivityFeedResponse;
import com.school.erp.dto.dashboard.CollectionExpensePointResponse;
import com.school.erp.dto.dashboard.DashboardBreakdownResponse;
import com.school.erp.dto.dashboard.DashboardKpiResponse;
import com.school.erp.dto.dashboard.DashboardOverviewResponse;
import com.school.erp.entity.student.Student;
import com.school.erp.repository.accounting.ExpenseRepository;
import com.school.erp.repository.accounting.IncomeRepository;
import com.school.erp.repository.attendance.AttendanceRepository;
import com.school.erp.repository.finance.FeeDueRepository;
import com.school.erp.repository.finance.FeeStructureItemRepository;
import com.school.erp.repository.finance.PaymentRepository;
import com.school.erp.repository.hr.StaffAttendanceRepository;
import com.school.erp.repository.hr.StaffRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.security.AuthContextService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.Month;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class DashboardService {

    private final StudentRepository studentRepository;
    private final StaffRepository staffRepository;
    private final AttendanceRepository attendanceRepository;
    private final StaffAttendanceRepository staffAttendanceRepository;
    private final PaymentRepository paymentRepository;
    private final ExpenseRepository expenseRepository;
    private final IncomeRepository incomeRepository;
    private final FeeDueRepository feeDueRepository;
    private final FeeStructureItemRepository feeStructureItemRepository;
    private final AuthContextService authContextService;

    public DashboardService(
            StudentRepository studentRepository,
            StaffRepository staffRepository,
            AttendanceRepository attendanceRepository,
            StaffAttendanceRepository staffAttendanceRepository,
            PaymentRepository paymentRepository,
            ExpenseRepository expenseRepository,
            IncomeRepository incomeRepository,
            FeeDueRepository feeDueRepository,
            FeeStructureItemRepository feeStructureItemRepository,
            AuthContextService authContextService
    ) {
        this.studentRepository = studentRepository;
        this.staffRepository = staffRepository;
        this.attendanceRepository = attendanceRepository;
        this.staffAttendanceRepository = staffAttendanceRepository;
        this.paymentRepository = paymentRepository;
        this.expenseRepository = expenseRepository;
        this.incomeRepository = incomeRepository;
        this.feeDueRepository = feeDueRepository;
        this.feeStructureItemRepository = feeStructureItemRepository;
        this.authContextService = authContextService;
    }

    private static final long KPI_CACHE_TTL_MS = 30_000L;
    private record CachedKpi(DashboardKpiResponse data, long expiresAt) {}
    private record CachedOverview(DashboardOverviewResponse data, long expiresAt) {}
    private final java.util.concurrent.ConcurrentHashMap<Long, CachedKpi> kpiCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<String, CachedOverview> overviewCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired(required = false)
    private NamedParameterJdbcTemplate jdbcTemplate;

    private static final String OVERVIEW_CTE_SQL = """
            WITH
            student_agg AS (
                SELECT
                    COUNT(*) AS student_total,
                    COUNT(*) FILTER (WHERE admission_date >= :curMonthStart AND admission_date < :nextMonthStart) AS new_admissions
                FROM student WHERE school_id = :schoolId
            ),
            staff_agg AS (
                SELECT COUNT(*) AS staff_total FROM staff WHERE school_id = :schoolId
            ),
            stu_att AS (
                SELECT COUNT(*) AS student_present FROM student_attendance
                WHERE school_id = :schoolId AND attendance_date = :today AND status IN ('PRESENT', 'LATE', 'HALF_DAY')
            ),
            stf_att AS (
                SELECT COUNT(*) AS staff_present FROM staff_attendance
                WHERE school_id = :schoolId AND attendance_date = :today AND status IN ('PRESENT', 'LATE', 'HALF_DAY')
            ),
            pay_base AS (
                SELECT amount, payment_mode, created_at FROM fee_payment WHERE school_id = :schoolId
            ),
            pay_kpi AS (
                SELECT
                    COALESCE(SUM(amount) FILTER (WHERE created_at >= :curMonthTs AND created_at < :nextMonthTs), 0) AS monthly_collection,
                    COALESCE(SUM(amount) FILTER (WHERE created_at >= :prevMonthTs AND created_at < :curMonthTs), 0) AS last_month_collection
                FROM pay_base
            ),
            pay_monthly AS (
                SELECT COALESCE(jsonb_object_agg(m::text, amt), '{}'::jsonb) AS data
                FROM (
                    SELECT EXTRACT(MONTH FROM created_at)::int AS m, COALESCE(SUM(amount), 0) AS amt
                    FROM pay_base WHERE created_at >= :yearStartTs AND created_at < :nextYearStartTs GROUP BY 1
                ) t
            ),
            pay_modes AS (
                SELECT COALESCE(jsonb_agg(jsonb_build_object('mode', COALESCE(payment_mode, 'CASH'), 'amount', amt)), '[]'::jsonb) AS data
                FROM (SELECT payment_mode, COALESCE(SUM(amount), 0) AS amt FROM pay_base GROUP BY payment_mode) t
            ),
            exp_base AS (
                SELECT amount, date FROM expenses WHERE school_id = :schoolId
            ),
            exp_kpi AS (
                SELECT COALESCE(SUM(amount) FILTER (WHERE date >= :curMonthStart AND date < :nextMonthStart), 0) AS monthly_expense FROM exp_base
            ),
            exp_monthly AS (
                SELECT COALESCE(jsonb_object_agg(m::text, amt), '{}'::jsonb) AS data
                FROM (SELECT EXTRACT(MONTH FROM date)::int AS m, COALESCE(SUM(amount), 0) AS amt FROM exp_base WHERE date >= :yearStart AND date < :nextYearStart GROUP BY 1) t
            ),
            inc_base AS (
                SELECT amount, date FROM incomes WHERE school_id = :schoolId
            ),
            inc_kpi AS (
                SELECT COALESCE(SUM(amount) FILTER (WHERE date >= :curMonthStart AND date < :nextMonthStart), 0) AS monthly_income FROM inc_base
            ),
            inc_monthly AS (
                SELECT COALESCE(jsonb_object_agg(m::text, amt), '{}'::jsonb) AS data
                FROM (SELECT EXTRACT(MONTH FROM date)::int AS m, COALESCE(SUM(amount), 0) AS amt FROM inc_base WHERE date >= :yearStart AND date < :nextYearStart GROUP BY 1) t
            ),
            fsi_cats AS (
                SELECT fc.name AS category, COALESCE(SUM(fsi.amount), 0) AS amount
                FROM fee_structure_item fsi
                JOIN fee_structure fs ON fs.id = fsi.fee_structure_id
                JOIN fee_category fc ON fc.id = fsi.fee_category_id
                WHERE fs.school_id = :schoolId
                GROUP BY fc.name ORDER BY SUM(fsi.amount) DESC
            ),
            fd_cats AS (
                SELECT COALESCE(fc.name, 'Other') AS category, COALESCE(SUM(d.amount), 0) AS amount
                FROM fee_due d LEFT JOIN fee_category fc ON fc.id = d.fee_category_id
                WHERE d.school_id = :schoolId AND NOT EXISTS (SELECT 1 FROM fsi_cats)
                GROUP BY COALESCE(fc.name, 'Other') ORDER BY SUM(d.amount) DESC
            ),
            fee_dist AS (
                SELECT COALESCE(jsonb_agg(jsonb_build_object('category', category, 'amount', amount)), '[]'::jsonb) AS data
                FROM (SELECT category, amount FROM fsi_cats UNION ALL SELECT category, amount FROM fd_cats) f
            ),
            class_dist AS (
                SELECT COALESCE(jsonb_agg(jsonb_build_object('classId', id, 'className', name, 'studentCount', cnt)), '[]'::jsonb) AS data
                FROM (
                    SELECT c.id, c.name, COUNT(s.id) AS cnt
                    FROM class c LEFT JOIN student s ON s.class_id = c.id AND s.school_id = :schoolId
                    WHERE c.school_id = :schoolId GROUP BY c.id, c.name ORDER BY c.name ASC
                ) cl
            ),
            bday_dist AS (
                SELECT COALESCE(jsonb_agg(jsonb_build_object('studentId', id, 'studentName', full_name, 'className', role_or_class, 'dateOfBirth', dob)), '[]'::jsonb) AS data
                FROM (
                    SELECT s.id, COALESCE(NULLIF(BTRIM(COALESCE(s.first_name, '') || ' ' || COALESCE(s.last_name, '')), ''), s.name, 'Student') AS full_name, COALESCE(c.name, 'Student') AS role_or_class, s.date_of_birth::text AS dob
                    FROM student s LEFT JOIN class c ON c.id = s.class_id
                    WHERE s.school_id = :schoolId AND s.date_of_birth IS NOT NULL AND EXTRACT(MONTH FROM s.date_of_birth) = :bdayMonth AND EXTRACT(DAY FROM s.date_of_birth) = :bdayDay
                    UNION ALL
                    SELECT st.id, COALESCE(NULLIF(BTRIM(COALESCE(st.first_name, '') || ' ' || COALESCE(st.last_name, '')), ''), 'Staff') AS full_name, COALESCE(NULLIF(BTRIM(st.designation), ''), 'Staff') AS role_or_class, st.date_of_birth::text AS dob
                    FROM staff st
                    WHERE st.school_id = :schoolId AND st.date_of_birth IS NOT NULL AND EXTRACT(MONTH FROM st.date_of_birth) = :bdayMonth AND EXTRACT(DAY FROM st.date_of_birth) = :bdayDay
                ) b
            )
            SELECT
                student_agg.student_total, student_agg.new_admissions, staff_agg.staff_total, stu_att.student_present, stf_att.staff_present,
                pay_kpi.monthly_collection, pay_kpi.last_month_collection, exp_kpi.monthly_expense, inc_kpi.monthly_income,
                pay_monthly.data::text AS pay_monthly_json, exp_monthly.data::text AS exp_monthly_json, inc_monthly.data::text AS inc_monthly_json,
                pay_modes.data::text AS pay_modes_json, fee_dist.data::text AS fee_dist_json, class_dist.data::text AS class_dist_json, bday_dist.data::text AS bday_dist_json
            FROM student_agg, staff_agg, stu_att, stf_att, pay_kpi, exp_kpi, inc_kpi,
                 pay_monthly, exp_monthly, inc_monthly, pay_modes, fee_dist, class_dist, bday_dist
            """;

    public DashboardOverviewResponse getOverview(Long schoolId, Integer year) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        LocalDate today = LocalDate.now();
        int effectiveYear = (year != null && year > 1900) ? year : today.getYear();
        String cacheKey = effectiveSchoolId + ":" + effectiveYear;
        long now = System.currentTimeMillis();

        CachedOverview cached = overviewCache.get(cacheKey);
        if (cached != null && cached.expiresAt() > now) {
            return cached.data();
        }

        if (jdbcTemplate == null) {
            DashboardOverviewResponse fallback = new DashboardOverviewResponse(
                    getKpis(effectiveSchoolId),
                    getCollectionVsExpense(effectiveSchoolId, effectiveYear),
                    getEarningModes(effectiveSchoolId),
                    getFeeDistribution(effectiveSchoolId),
                    getClassDistribution(effectiveSchoolId),
                    getStudentBirthdays(effectiveSchoolId)
            );
            overviewCache.put(cacheKey, new CachedOverview(fallback, now + KPI_CACHE_TTL_MS));
            return fallback;
        }

        LocalDate curMonthStart = today.withDayOfMonth(1);
        LocalDate nextMonthStart = curMonthStart.plusMonths(1);
        LocalDate prevMonthStart = curMonthStart.minusMonths(1);
        LocalDate yearStart = LocalDate.of(effectiveYear, 1, 1);
        LocalDate nextYearStart = yearStart.plusYears(1);

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("schoolId", effectiveSchoolId)
                .addValue("today", today)
                .addValue("curMonthStart", curMonthStart)
                .addValue("nextMonthStart", nextMonthStart)
                .addValue("curMonthTs", curMonthStart.atStartOfDay())
                .addValue("nextMonthTs", nextMonthStart.atStartOfDay())
                .addValue("prevMonthTs", prevMonthStart.atStartOfDay())
                .addValue("yearStart", yearStart)
                .addValue("nextYearStart", nextYearStart)
                .addValue("yearStartTs", yearStart.atStartOfDay())
                .addValue("nextYearStartTs", nextYearStart.atStartOfDay())
                .addValue("bdayMonth", today.getMonthValue())
                .addValue("bdayDay", today.getDayOfMonth());

        java.util.Map<String, Object> row = jdbcTemplate.queryForMap(OVERVIEW_CTE_SQL, params);

        long studentTotal = toLong(row.get("student_total"));
        long newAdmissions = toLong(row.get("new_admissions"));
        long staffTotal = toLong(row.get("staff_total"));
        long studentPresent = toLong(row.get("student_present"));
        long staffPresent = toLong(row.get("staff_present"));
        BigDecimal monthlyCollection = toBigDecimal(row.get("monthly_collection"));
        BigDecimal lastMonthCollection = toBigDecimal(row.get("last_month_collection"));
        BigDecimal monthlyExpense = toBigDecimal(row.get("monthly_expense"));
        BigDecimal monthlyIncome = toBigDecimal(row.get("monthly_income"));

        String collectionTrend = "+0%";
        if (lastMonthCollection.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal diff = monthlyCollection.subtract(lastMonthCollection);
            BigDecimal percentage = diff.multiply(BigDecimal.valueOf(100))
                    .divide(lastMonthCollection, 1, java.math.RoundingMode.HALF_UP);
            collectionTrend = (percentage.compareTo(BigDecimal.ZERO) >= 0 ? "+" : "") + percentage.toPlainString() + "%";
        } else if (monthlyCollection.compareTo(BigDecimal.ZERO) > 0) {
            collectionTrend = "+100%";
        }

        DashboardKpiResponse kpis = new DashboardKpiResponse(
                monthlyCollection,
                monthlyExpense,
                monthlyExpense,
                newAdmissions,
                staffPresent,
                staffTotal,
                studentPresent,
                studentTotal,
                collectionTrend,
                monthlyIncome
        );
        kpiCache.put(effectiveSchoolId, new CachedKpi(kpis, now + KPI_CACHE_TTL_MS));

        java.util.Map<String, BigDecimal> payMonthly = parseMonthMap(String.valueOf(row.get("pay_monthly_json")));
        java.util.Map<String, BigDecimal> expMonthly = parseMonthMap(String.valueOf(row.get("exp_monthly_json")));
        java.util.Map<String, BigDecimal> incMonthly = parseMonthMap(String.valueOf(row.get("inc_monthly_json")));
        List<CollectionExpensePointResponse> chart = new ArrayList<>(12);
        for (int m = 1; m <= 12; m++) {
            String key = String.valueOf(m);
            BigDecimal col = payMonthly.getOrDefault(key, BigDecimal.ZERO)
                    .add(incMonthly.getOrDefault(key, BigDecimal.ZERO));
            BigDecimal exp = expMonthly.getOrDefault(key, BigDecimal.ZERO);
            chart.add(new CollectionExpensePointResponse(Month.of(m).name().substring(0, 3), col, exp));
        }

        List<DashboardBreakdownResponse.EarningModeItem> earningModes = parseEarningModes(String.valueOf(row.get("pay_modes_json")));
        List<DashboardBreakdownResponse.FeeDistributionItem> feeDist = parseFeeDist(String.valueOf(row.get("fee_dist_json")));
        List<DashboardBreakdownResponse.ClassDistributionItem> classDist = parseClassDist(String.valueOf(row.get("class_dist_json")), studentTotal);
        List<DashboardBreakdownResponse.StudentBirthdayItem> birthdays = parseBirthdays(String.valueOf(row.get("bday_dist_json")));

        DashboardOverviewResponse overview = new DashboardOverviewResponse(
                kpis, chart, earningModes, feeDist, classDist, birthdays
        );
        if (overviewCache.size() > 1_000) {
            overviewCache.clear();
        }
        overviewCache.put(cacheKey, new CachedOverview(overview, now + KPI_CACHE_TTL_MS));
        return overview;
    }

    private long toLong(Object val) {
        return val instanceof Number n ? n.longValue() : 0L;
    }

    private BigDecimal toBigDecimal(Object val) {
        if (val instanceof BigDecimal bd) return bd;
        if (val instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
        return BigDecimal.ZERO;
    }

    private java.util.Map<String, BigDecimal> parseMonthMap(String json) {
        try {
            return objectMapper.readValue(json, new TypeReference<java.util.Map<String, BigDecimal>>() {});
        } catch (Exception e) {
            return java.util.Map.of();
        }
    }

    private List<DashboardBreakdownResponse.EarningModeItem> parseEarningModes(String json) {
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal onlineTotal = BigDecimal.ZERO;
        BigDecimal cashTotal = BigDecimal.ZERO;
        try {
            List<java.util.Map<String, Object>> rows = objectMapper.readValue(json, new TypeReference<>() {});
            for (var r : rows) {
                String mode = String.valueOf(r.getOrDefault("mode", "CASH")).toUpperCase();
                BigDecimal amt = new BigDecimal(String.valueOf(r.getOrDefault("amount", "0")));
                total = total.add(amt);
                if (mode.contains("ONLINE") || mode.contains("UPI") || mode.contains("CARD") || mode.contains("NET") || mode.contains("GATEWAY")) {
                    onlineTotal = onlineTotal.add(amt);
                } else {
                    cashTotal = cashTotal.add(amt);
                }
            }
        } catch (Exception ignored) {
        }
        if (total.compareTo(BigDecimal.ZERO) > 0) {
            double onlinePct = onlineTotal.multiply(BigDecimal.valueOf(100))
                    .divide(total, 1, java.math.RoundingMode.HALF_UP).doubleValue();
            double cashPct = Math.max(0, 100.0 - onlinePct);
            return List.of(
                    new DashboardBreakdownResponse.EarningModeItem("Online", onlineTotal, onlinePct),
                    new DashboardBreakdownResponse.EarningModeItem("Cash/Other", cashTotal, cashPct)
            );
        }
        return List.of(
                new DashboardBreakdownResponse.EarningModeItem("Online", BigDecimal.ZERO, 0.0),
                new DashboardBreakdownResponse.EarningModeItem("Cash/Other", BigDecimal.ZERO, 0.0)
        );
    }

    private List<DashboardBreakdownResponse.FeeDistributionItem> parseFeeDist(String json) {
        List<DashboardBreakdownResponse.FeeDistributionItem> items = new ArrayList<>();
        try {
            List<java.util.Map<String, Object>> rows = objectMapper.readValue(json, new TypeReference<>() {});
            BigDecimal total = BigDecimal.ZERO;
            for (var r : rows) {
                total = total.add(new BigDecimal(String.valueOf(r.getOrDefault("amount", "0"))));
            }
            if (total.compareTo(BigDecimal.ZERO) > 0) {
                for (var r : rows) {
                    String cat = String.valueOf(r.getOrDefault("category", "Other"));
                    BigDecimal amt = new BigDecimal(String.valueOf(r.getOrDefault("amount", "0")));
                    double pct = amt.multiply(BigDecimal.valueOf(100))
                            .divide(total, 1, java.math.RoundingMode.HALF_UP).doubleValue();
                    items.add(new DashboardBreakdownResponse.FeeDistributionItem(cat, amt, pct));
                }
            }
        } catch (Exception ignored) {
        }
        return items;
    }

    private List<DashboardBreakdownResponse.ClassDistributionItem> parseClassDist(String json, long totalStudents) {
        List<DashboardBreakdownResponse.ClassDistributionItem> items = new ArrayList<>();
        try {
            List<java.util.Map<String, Object>> rows = objectMapper.readValue(json, new TypeReference<>() {});
            for (var r : rows) {
                Long classId = ((Number) r.get("classId")).longValue();
                String className = r.get("className") != null ? String.valueOf(r.get("className")) : "Class " + classId;
                long count = r.get("studentCount") instanceof Number n ? n.longValue() : 0L;
                double pct = totalStudents > 0 ? Math.round((double) count * 1000.0 / (double) totalStudents) / 10.0 : 0.0;
                items.add(new DashboardBreakdownResponse.ClassDistributionItem(classId, className, count, pct));
            }
        } catch (Exception ignored) {
        }
        return items;
    }

    private List<DashboardBreakdownResponse.StudentBirthdayItem> parseBirthdays(String json) {
        List<DashboardBreakdownResponse.StudentBirthdayItem> items = new ArrayList<>();
        try {
            List<java.util.Map<String, Object>> rows = objectMapper.readValue(json, new TypeReference<>() {});
            for (var r : rows) {
                Long id = r.get("studentId") instanceof Number n ? n.longValue() : 0L;
                String name = String.valueOf(r.getOrDefault("studentName", ""));
                String cls = String.valueOf(r.getOrDefault("className", "Student"));
                String dob = String.valueOf(r.getOrDefault("dateOfBirth", ""));
                items.add(new DashboardBreakdownResponse.StudentBirthdayItem(id, name, cls, dob));
            }
        } catch (Exception ignored) {
        }
        return items;
    }

    public DashboardKpiResponse getKpis(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        long now = System.currentTimeMillis();
        CachedKpi cached = kpiCache.get(effectiveSchoolId);
        if (cached != null && cached.expiresAt() > now) {
            return cached.data();
        }

        long studentTotal = studentRepository.countBySchoolId(effectiveSchoolId);
        long staffTotal = staffRepository.countBySchoolId(effectiveSchoolId);
        LocalDate today = LocalDate.now();
        int currentMonth = today.getMonthValue();
        int currentYear = today.getYear();

        List<String> presentStatuses = List.of("PRESENT", "LATE", "HALF_DAY");
        long studentPresent = attendanceRepository.countBySchoolIdAndAttendanceDateAndStatusIn(
                effectiveSchoolId, today, presentStatuses);
        long staffPresent = staffAttendanceRepository.countBySchoolIdAndAttendanceDateAndStatusIn(
                effectiveSchoolId, today, presentStatuses);

        BigDecimal monthlyCollection = paymentRepository.sumAmountBySchoolAndMonthAndYear(
                effectiveSchoolId, currentMonth, currentYear
        );
        if (monthlyCollection == null) monthlyCollection = BigDecimal.ZERO;

        BigDecimal monthlyExpense = expenseRepository.sumAmountBySchoolAndMonthAndYear(
                effectiveSchoolId, currentMonth, currentYear
        );
        if (monthlyExpense == null) monthlyExpense = BigDecimal.ZERO;

        BigDecimal monthlyIncome = incomeRepository.sumAmountBySchoolAndMonthAndYear(
                effectiveSchoolId, currentMonth, currentYear
        );
        if (monthlyIncome == null) monthlyIncome = BigDecimal.ZERO;

        long newAdmissions = studentRepository.countNewAdmissionsBySchoolAndMonthAndYear(
                effectiveSchoolId, currentMonth, currentYear
        );

        // Calculate collection trend comparing to previous month
        LocalDate lastMonthDate = today.minusMonths(1);
        BigDecimal lastMonthCollection = paymentRepository.sumAmountBySchoolAndMonthAndYear(
                effectiveSchoolId, lastMonthDate.getMonthValue(), lastMonthDate.getYear()
        );
        String collectionTrend = "+0%";
        if (lastMonthCollection != null && lastMonthCollection.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal diff = monthlyCollection.subtract(lastMonthCollection);
            BigDecimal percentage = diff.multiply(BigDecimal.valueOf(100))
                    .divide(lastMonthCollection, 1, java.math.RoundingMode.HALF_UP);
            collectionTrend = (percentage.compareTo(BigDecimal.ZERO) >= 0 ? "+" : "") + percentage.toPlainString() + "%";
        } else if (monthlyCollection.compareTo(BigDecimal.ZERO) > 0) {
            collectionTrend = "+100%";
        }

        DashboardKpiResponse response = new DashboardKpiResponse(
                monthlyCollection,
                monthlyExpense,
                monthlyExpense,
                newAdmissions,
                staffPresent,
                staffTotal,
                studentPresent,
                studentTotal,
                collectionTrend,
                monthlyIncome
        );
        kpiCache.put(effectiveSchoolId, new CachedKpi(response, now + KPI_CACHE_TTL_MS));
        return response;
    }

    public List<CollectionExpensePointResponse> getCollectionVsExpense(Long schoolId, int year) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        List<Object[]> monthlyCollections = paymentRepository.sumMonthlyAmountBySchoolAndYear(effectiveSchoolId, year);
        java.util.Map<Integer, BigDecimal> collectionMap = new java.util.HashMap<>();
        if (monthlyCollections != null) {
            for (Object[] row : monthlyCollections) {
                if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                    Integer month = ((Number) row[0]).intValue();
                    BigDecimal amount = (BigDecimal) row[1];
                    collectionMap.put(month, amount);
                }
            }
        }

        List<Object[]> monthlyIncomes = incomeRepository.sumMonthlyAmountBySchoolAndYear(effectiveSchoolId, year);
        if (monthlyIncomes != null) {
            for (Object[] row : monthlyIncomes) {
                if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                    Integer month = ((Number) row[0]).intValue();
                    BigDecimal amount = (BigDecimal) row[1];
                    collectionMap.merge(month, amount, BigDecimal::add);
                }
            }
        }

        List<Object[]> monthlyExpenses = expenseRepository.sumMonthlyAmountBySchoolAndYear(effectiveSchoolId, year);
        java.util.Map<Integer, BigDecimal> expenseMap = new java.util.HashMap<>();
        if (monthlyExpenses != null) {
            for (Object[] row : monthlyExpenses) {
                if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                    Integer month = ((Number) row[0]).intValue();
                    BigDecimal amount = (BigDecimal) row[1];
                    expenseMap.put(month, amount);
                }
            }
        }

        List<CollectionExpensePointResponse> result = new ArrayList<>();
        for (int month = 1; month <= 12; month++) {
            BigDecimal col = collectionMap.getOrDefault(month, BigDecimal.ZERO);
            BigDecimal exp = expenseMap.getOrDefault(month, BigDecimal.ZERO);
            result.add(new CollectionExpensePointResponse(
                    Month.of(month).name().substring(0, 3),
                    col,
                    exp
            ));
        }
        return result;
    }

    public List<DashboardBreakdownResponse.EarningModeItem> getEarningModes(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        List<Object[]> rows = paymentRepository.sumAmountByPaymentMode(effectiveSchoolId);
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal onlineTotal = BigDecimal.ZERO;
        BigDecimal cashTotal = BigDecimal.ZERO;

        if (rows != null) {
            for (Object[] row : rows) {
                if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                    String mode = row[0].toString().toUpperCase();
                    BigDecimal amt = (BigDecimal) row[1];
                    total = total.add(amt);
                    if (mode.contains("ONLINE") || mode.contains("UPI") || mode.contains("CARD") || mode.contains("NET") || mode.contains("GATEWAY")) {
                        onlineTotal = onlineTotal.add(amt);
                    } else {
                        cashTotal = cashTotal.add(amt);
                    }
                }
            }
        }

        List<DashboardBreakdownResponse.EarningModeItem> items = new ArrayList<>();
        if (total.compareTo(BigDecimal.ZERO) > 0) {
            double onlinePct = onlineTotal.multiply(BigDecimal.valueOf(100))
                    .divide(total, 1, java.math.RoundingMode.HALF_UP).doubleValue();
            double cashPct = Math.max(0, 100.0 - onlinePct);
            items.add(new DashboardBreakdownResponse.EarningModeItem("Online", onlineTotal, onlinePct));
            items.add(new DashboardBreakdownResponse.EarningModeItem("Cash/Other", cashTotal, cashPct));
        } else {
            items.add(new DashboardBreakdownResponse.EarningModeItem("Online", BigDecimal.ZERO, 0.0));
            items.add(new DashboardBreakdownResponse.EarningModeItem("Cash/Other", BigDecimal.ZERO, 0.0));
        }
        return items;
    }

    public List<DashboardBreakdownResponse.FeeDistributionItem> getFeeDistribution(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        List<Object[]> rows = feeStructureItemRepository.sumAmountsByCategoryAndSchoolId(effectiveSchoolId);
        if (rows == null || rows.isEmpty()) {
            rows = feeDueRepository.sumFeesByCategory(effectiveSchoolId);
        }
        BigDecimal total = BigDecimal.ZERO;
        java.util.Map<String, BigDecimal> catMap = new java.util.LinkedHashMap<>();

        if (rows != null) {
            for (Object[] row : rows) {
                if (row != null && row.length >= 2 && row[0] != null && row[1] != null) {
                    String cat = row[0].toString();
                    BigDecimal amt = (BigDecimal) row[1];
                    total = total.add(amt);
                    catMap.put(cat, amt);
                }
            }
        }

        List<DashboardBreakdownResponse.FeeDistributionItem> items = new ArrayList<>();
        if (total.compareTo(BigDecimal.ZERO) > 0) {
            for (var entry : catMap.entrySet()) {
                double pct = entry.getValue().multiply(BigDecimal.valueOf(100))
                        .divide(total, 1, java.math.RoundingMode.HALF_UP).doubleValue();
                items.add(new DashboardBreakdownResponse.FeeDistributionItem(entry.getKey(), entry.getValue(), pct));
            }
        }
        return items;
    }

    public List<DashboardBreakdownResponse.ClassDistributionItem> getClassDistribution(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        List<Object[]> rows = studentRepository.countStudentsPerClass(effectiveSchoolId);
        long totalStudents = studentRepository.countBySchoolId(effectiveSchoolId);

        List<DashboardBreakdownResponse.ClassDistributionItem> items = new ArrayList<>();
        if (rows != null) {
            for (Object[] row : rows) {
                if (row != null && row.length >= 3 && row[0] != null) {
                    Long classId = ((Number) row[0]).longValue();
                    String className = row[1] != null ? row[1].toString() : "Class " + classId;
                    long count = row[2] != null ? ((Number) row[2]).longValue() : 0L;
                    double pct = totalStudents > 0
                            ? Math.round((double) count * 1000.0 / (double) totalStudents) / 10.0
                            : 0.0;
                    items.add(new DashboardBreakdownResponse.ClassDistributionItem(classId, className, count, pct));
                }
            }
        }
        return items;
    }

    public List<DashboardBreakdownResponse.StudentBirthdayItem> getStudentBirthdays(Long schoolId) {
        Long effectiveSchoolId = authContextService.resolveSchoolId(schoolId);
        LocalDate today = LocalDate.now();
        int month = today.getMonthValue();
        int day = today.getDayOfMonth();

        List<DashboardBreakdownResponse.StudentBirthdayItem> items = new ArrayList<>();

        // 1. Students with birthday today
        List<Student> students = studentRepository.findStudentsWithBirthdayToday(effectiveSchoolId, month, day);
        if (students != null) {
            for (Student s : students) {
                String name = (s.getFirstName() != null ? s.getFirstName() + " " : "") +
                        (s.getLastName() != null ? s.getLastName() : "");
                if (name.isBlank() && s.getName() != null) name = s.getName();
                String className = s.getSchoolClass() != null ? s.getSchoolClass().getName() : "Student";
                String dob = s.getDateOfBirth() != null ? s.getDateOfBirth().toString() : "";
                items.add(new DashboardBreakdownResponse.StudentBirthdayItem(
                        s.getId(), name.trim(), className, dob
                ));
            }
        }

        // 2. Staff with birthday today (filtered in SQL instead of loading entire staff table)
        List<com.school.erp.entity.hr.Staff> staffMembers = staffRepository.findStaffWithBirthdayToday(effectiveSchoolId, month, day);
        if (staffMembers != null) {
            for (com.school.erp.entity.hr.Staff st : staffMembers) {
                if (st.getDateOfBirth() != null) {
                    String name = (st.getFirstName() != null ? st.getFirstName() + " " : "") +
                            (st.getLastName() != null ? st.getLastName() : "");
                    String deptRole = (st.getDesignation() != null && !st.getDesignation().isBlank()) ? st.getDesignation() : "Staff";
                    String dob = st.getDateOfBirth().toString();
                    items.add(new DashboardBreakdownResponse.StudentBirthdayItem(
                            st.getId(), name.trim(), deptRole, dob
                    ));
                }
            }
        }

        return items;
    }

    public List<ActivityFeedResponse> getActivityFeed(int size) {
        List<ActivityFeedResponse> activities = new ArrayList<>();
        activities.add(new ActivityFeedResponse(
                UUID.randomUUID().toString(),
                "ATTENDANCE_SYNC",
                "Attendance Sync",
                "Attendance data was synced successfully.",
                LocalDateTime.now(),
                "INFO"
        ));
        return activities.stream().limit(size).toList();
    }
}
