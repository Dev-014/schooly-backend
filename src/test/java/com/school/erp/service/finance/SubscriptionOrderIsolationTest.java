package com.school.erp.service.finance;

import com.school.erp.dto.superadmin.SubscriptionPaymentVerifyRequest;
import com.school.erp.entity.superadmin.SchoolSubscription;
import com.school.erp.repository.superadmin.*;
import com.school.erp.service.superadmin.SchoolSubscriptionService;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class SubscriptionOrderIsolationTest {
    @Test
    void feeOrderFromSharedMerchantCannotActivateSubscription() {
        var subscriptions = mock(SchoolSubscriptionRepository.class);
        var gateway = mock(RazorpayGatewayService.class);
        var installments = mock(SchoolSubscriptionInstallmentRepository.class);
        var service = new SchoolSubscriptionService(subscriptions, installments, mock(SchoolRepository.class),
                mock(SubscriptionPlanRepository.class), mock(SchoolModuleAccessRepository.class), gateway);
        var sub = new SchoolSubscription();
        sub.setId(7L);
        sub.setGatewayOrderId("order_subscription");
        sub.setTotalAmount(BigDecimal.valueOf(5999));
        when(subscriptions.findFirstBySchoolIdAndStatusOrderByIdDesc(11L, "PENDING")).thenReturn(Optional.of(sub));

        var result = service.verifySubscriptionPayment(new SubscriptionPaymentVerifyRequest(11L,
                "order_manmandir_fee", "pay_fee", "signature_from_shared_merchant", null, null, null));

        assertThat(result.verified()).isFalse();
        verifyNoInteractions(gateway, installments);
    }
}
