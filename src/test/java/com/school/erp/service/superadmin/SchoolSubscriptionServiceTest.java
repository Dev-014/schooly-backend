package com.school.erp.service.superadmin;

import com.school.erp.dto.superadmin.SubscriptionOrderCreateRequest;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.superadmin.SchoolSubscription;
import com.school.erp.entity.superadmin.SubscriptionPlan;
import com.school.erp.exception.BadRequestException;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.repository.superadmin.SchoolSubscriptionRepository;
import com.school.erp.repository.superadmin.SubscriptionPlanRepository;
import com.school.erp.service.finance.RazorpayGatewayService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class SchoolSubscriptionServiceTest {
    @Mock private SchoolRepository schools;
    @Mock private SchoolSubscriptionRepository subscriptions;
    @Mock private SubscriptionPlanRepository plans;
    @Mock private RazorpayGatewayService gateway;
    private SchoolSubscriptionService service;

    @BeforeEach
    void setup() {
        service = new SchoolSubscriptionService(subscriptions, null, schools, plans, null, gateway);
        School school = new School();
        school.setId(1L);
        when(schools.findById(1L)).thenReturn(Optional.of(school));
        SubscriptionPlan legacy = new SubscriptionPlan();
        legacy.setCode("BASIC_LEGACY");
        legacy.setPricePerStudent(new BigDecimal("149.99"));
        SubscriptionPlan standard = new SubscriptionPlan();
        standard.setCode("BASIC");
        standard.setName("Standard Plan");
        standard.setPricePerStudent(BigDecimal.valueOf(8));
        SubscriptionPlan professional = new SubscriptionPlan();
        professional.setCode("PRO");
        professional.setName("Professional Plan");
        professional.setPricePerStudent(BigDecimal.TEN);
        when(plans.findAllByStatus("ACTIVE")).thenReturn(List.of(legacy, standard, professional));
    }

    @ParameterizedTest
    @CsvSource({"BASIC,9600,1132800", "PRO,12000,1416000"})
    void chargesAnnualRateForExactlyTheSelectedPlan(String code, long base, long paise) {
        when(subscriptions.save(any())).thenAnswer(call -> call.getArgument(0));
        var result = service.createSubscriptionOrder(new SubscriptionOrderCreateRequest(1L, code, "YEARLY", 100));
        assertEquals(paise, result.amountInPaise());
        var order = ArgumentCaptor.forClass(SchoolSubscription.class);
        verify(gateway).createSubscriptionOrder(order.capture(), any());
        assertEquals(code, order.getValue().getPlan().getCode());
        assertEquals(0, BigDecimal.valueOf(base).compareTo(order.getValue().getBaseAmount()));
    }

    @Test
    void unknownPlansNeverCreateAnOrder() {
        assertThrows(BadRequestException.class, () -> service.createSubscriptionOrder(
                new SubscriptionOrderCreateRequest(1L, "UNKNOWN", "YEARLY", 100)));
        verifyNoInteractions(gateway, subscriptions);
    }
}
