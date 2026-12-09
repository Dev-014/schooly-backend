package com.school.erp.service.finance;

import com.school.erp.entity.finance.Payment;
import com.school.erp.entity.finance.SchoolAccount;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.superadmin.School;
import com.school.erp.entity.superadmin.SchoolSubscription;
import com.school.erp.exception.BadRequestException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

class RazorpayGatewayServiceTest {

    private RazorpayGatewayService service;

    @BeforeEach
    void setUp() {
        service = new RazorpayGatewayService();
        ReflectionTestUtils.setField(service, "gatewayEnabled", true);
        ReflectionTestUtils.setField(service, "sandboxMode", true);
        ReflectionTestUtils.setField(service, "keyId", "rzp_test_placeholder_key");
        ReflectionTestUtils.setField(service, "keySecret", "placeholder_secret");
        ReflectionTestUtils.setField(service, "webhookSecret", "placeholder_webhook_secret");
        ReflectionTestUtils.setField(service, "merchantName", "Schooly Platform");
    }

    @Test
    void isSandbox_returnsTrueWhenSandboxEnabledOrPlaceholderKey() {
        assertTrue(service.isSandbox());
        ReflectionTestUtils.setField(service, "sandboxMode", false);
        assertTrue(service.isSandbox());
    }

    @Test
    void createStudentFeeOrder_inSandbox_returnsSimulatedOrderId() {
        Payment payment = new Payment();
        payment.setId(101L);
        payment.setAmount(new BigDecimal("2500.00"));

        Student student = new Student();
        student.setId(5L);
        student.setFirstName("Aarav");

        School school = new School();
        school.setId(1L);
        school.setName("Demo Public School");

        String orderId = service.createStudentFeeOrder(payment, student, school, "acc_sim_123");
        assertNotNull(orderId);
        assertTrue(orderId.startsWith("order_sim_"));
    }

    @Test
    void createSubscriptionOrder_inSandbox_returnsSimulatedSubOrderId() {
        SchoolSubscription sub = new SchoolSubscription();
        sub.setId(22L);
        sub.setTotalAmount(new BigDecimal("14400.00"));

        School school = new School();
        school.setId(1L);
        school.setName("Demo Public School");

        String orderId = service.createSubscriptionOrder(sub, school);
        assertNotNull(orderId);
        assertTrue(orderId.startsWith("order_sub_sim_"));
    }

    @Test
    void verifySignature_inSandbox_returnsTrue() {
        assertTrue(service.verifySignature("order_sim_1", "pay_sim_1", "mock_sig_1"));
    }

    @Test
    void verifyWebhookSignature_inSandboxWithMockSig_returnsTrue() {
        assertTrue(service.verifyWebhookSignature("{\"event\":\"payment.captured\"}", "mock_sig"));
    }

    @Test
    void createRouteLinkedAccount_inSandbox_returnsSimulatedAccountId() {
        School school = new School();
        school.setId(1L);
        school.setName("Demo Public School");

        SchoolAccount account = new SchoolAccount();
        account.setAccountHolderName("Demo Trust");

        String accId = service.createRouteLinkedAccount(school, account);
        assertNotNull(accId);
        assertTrue(accId.startsWith("acc_sim_"));
    }

    @Test
    void createStudentFeeOrder_belowMinimum100Paise_throwsBadRequest() {
        Payment payment = new Payment();
        payment.setId(102L);
        payment.setAmount(new BigDecimal("0.50"));

        Student student = new Student();
        student.setId(5L);
        School school = new School();
        school.setId(1L);

        assertThrows(BadRequestException.class,
                () -> service.createStudentFeeOrder(payment, student, school, null));
    }

    @Test
    void verifySignature_withBlankFields_returnsFalse() {
        assertFalse(service.verifySignature("", "pay_1", "sig_1"));
        assertFalse(service.verifySignature("order_1", null, "sig_1"));
        assertFalse(service.verifySignature("order_1", "pay_1", "   "));
    }

    @Test
    void verifySignature_nonSandbox_validatesRealHmacSha256() throws Exception {
        ReflectionTestUtils.setField(service, "sandboxMode", false);
        ReflectionTestUtils.setField(service, "keyId", "rzp_test_realKey123");
        ReflectionTestUtils.setField(service, "keySecret", "test_secret_key");

        String orderId = "order_Test123";
        String paymentId = "pay_Test456";
        String validSignature = com.razorpay.Utils.getHash(orderId + "|" + paymentId, "test_secret_key");

        assertFalse(service.isSandbox());
        assertTrue(service.verifySignature(orderId, paymentId, validSignature));
        assertFalse(service.verifySignature(orderId, paymentId, "tampered_signature"));
    }
}
