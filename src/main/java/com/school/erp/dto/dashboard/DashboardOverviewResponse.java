package com.school.erp.dto.dashboard;

import java.util.List;

public record DashboardOverviewResponse(
        DashboardKpiResponse kpis,
        List<CollectionExpensePointResponse> collectionVsExpenses,
        List<DashboardBreakdownResponse.EarningModeItem> earningModes,
        List<DashboardBreakdownResponse.FeeDistributionItem> feeDistribution,
        List<DashboardBreakdownResponse.ClassDistributionItem> classDistribution,
        List<DashboardBreakdownResponse.StudentBirthdayItem> studentBirthdays
) {
}
