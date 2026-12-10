package com.school.erp.service.finance;

import com.school.erp.dto.payment.GatewayOrderCreateRequest;
import com.school.erp.dto.payment.GatewayPaymentVerifyRequest;
import com.school.erp.dto.payment.OfflinePaymentSubmissionRequest;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.entity.finance.FeeDue;
import com.school.erp.entity.finance.Payment;
import com.school.erp.entity.student.Student;
import com.school.erp.entity.superadmin.School;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ForbiddenException;
import com.school.erp.repository.finance.FeeDueRepository;
import com.school.erp.repository.finance.FeePaymentAllocationRepository;
import com.school.erp.repository.finance.PaymentRepository;
import com.school.erp.repository.finance.GatewayTransactionLogRepository;
import com.school.erp.repository.student.StudentRepository;
import com.school.erp.repository.superadmin.SchoolRepository;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.finance.impl.FeePaymentServiceImpl;
import com.school.erp.service.auth.AuthorizationService;
import org.json.JSONObject;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SchoolFeeCheckoutTest {
    private final PaymentRepository payments = mock(PaymentRepository.class);
    private final StudentRepository students = mock(StudentRepository.class);
    private final FeeDueRepository dues = mock(FeeDueRepository.class);
    private final SchoolGatewayService gateways = mock(SchoolGatewayService.class);
    private final RazorpayGatewayService platform = mock(RazorpayGatewayService.class);
    private final FeePaymentAllocationRepository allocations = mock(FeePaymentAllocationRepository.class);
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);

    private final FeePaymentServiceImpl checkout = new FeePaymentServiceImpl(payments, dues, allocations,
            students, mock(SchoolRepository.class), null, null, mock(GatewayTransactionLogRepository.class), platform);

    SchoolFeeCheckoutTest() {
        ReflectionTestUtils.setField(checkout, "schoolGateway", gateways);
        ReflectionTestUtils.setField(checkout, "jdbc", jdbc);
        ReflectionTestUtils.setField(checkout, "authorizationService", mock(AuthorizationService.class));
    }

    @AfterEach
    void clearUser() {
        AuthContextHolder.clear();
    }

    @Test
    void schoolAccountsUseDifferentCheckoutKeysAndPersistSelectedDues() {
        when(payments.saveAndFlush(any())).thenAnswer(invocation -> {
            Payment payment = invocation.getArgument(0);
            payment.setId(payment.getSchool().getId());
            return payment;
        });
        for (long schoolId : List.of(11L, 22L)) {
            var credential = credential(schoolId);
            var student = student(schoolId);
            var due = due(schoolId);
            when(gateways.active(schoolId)).thenReturn(credential);
            when(students.findById(schoolId)).thenReturn(Optional.of(student));
            when(dues.findByStudentIdAndSchoolIdOrderByDueDateAsc(schoolId, schoolId)).thenReturn(List.of(due));
            when(gateways.createOrder(eq(credential), eq(1900L), anyString())).thenReturn("order_" + schoolId);
            signIn(schoolId);

            var order = checkout.createOnlineOrder(new GatewayOrderCreateRequest(schoolId, schoolId, List.of(schoolId),
                    BigDecimal.valueOf(19), "INR"));

            assertThat(order.keyId()).isEqualTo(credential.keyId());
            assertThat(order.orderId()).isEqualTo("order_" + schoolId);
            assertThat(order.accountId()).isNull();
            assertThat(order.isSandbox()).isFalse();
            verify(jdbc).update(contains("fee_payment_selected_due"), eq(schoolId), eq(schoolId));
        }
    }

    @Test
    void rejectsOtherSchoolAndUnavailableGatewayBeforeCreatingAnOrder() {
        var student = student(22L);
        when(students.findById(22L)).thenReturn(Optional.of(student));
        var request = new GatewayOrderCreateRequest(22L, 22L, List.of(2L), BigDecimal.TEN, "INR");
        signIn(11L);
        assertThatThrownBy(() -> checkout.createOnlineOrder(request)).isInstanceOf(ForbiddenException.class);
        verifyNoInteractions(gateways);
        signIn(22L);
        when(gateways.active(22L)).thenThrow(new BadRequestException("Online payments are unavailable"));
        assertThatThrownBy(() -> checkout.createOnlineOrder(request)).isInstanceOf(BadRequestException.class);
        verifyNoInteractions(payments);
    }

    @Test
    void capturedWebhookAndCheckoutCallbackAllocateOnceAndIgnoreSubscriptionOrder() {
        var credential = credential(11L);
        var student = student(11L);
        var payment = new Payment();
        payment.setId(100L);
        payment.setSchool(student.getSchool());
        payment.setStudent(student);
        payment.setStatus("PENDING");
        payment.setPaymentMode("ONLINE");
        payment.setGatewayCredentialId(credential.id());
        payment.setGatewayOrderId("order_fee");
        payment.setAmount(BigDecimal.valueOf(19));
        payment.setUnallocatedAmount(payment.getAmount());
        payment.setCurrency("INR");

        when(gateways.byId(credential.id())).thenReturn(credential);
        when(gateways.verifyWebhook(eq(credential), any(), eq("webhook-signature"))).thenReturn(true);
        when(payments.findByGatewayOrderIdAndGatewayCredentialId("order_fee", credential.id())).thenReturn(Optional.of(payment));
        when(payments.lockById(100L)).thenReturn(Optional.of(payment));
        when(gateways.verifyCheckout(credential, "order_fee", "pay_fee", "checkout-signature")).thenReturn(true);
        when(gateways.fetchPayment(credential, "pay_fee")).thenReturn(new JSONObject()
                .put("status", "captured").put("id", "pay_fee").put("order_id", "order_fee")
                .put("amount", 1900).put("currency", "INR"));
        when(jdbc.queryForList(contains("fee_payment_selected_due"), eq(Long.class), eq(100L))).thenReturn(List.of(11L));
        when(dues.lockByIds(List.of(11L))).thenReturn(List.of(due(11L)));

        checkout.processSchoolWebhook(credential.id(), captured("order_subscription", "pay_subscription"), "webhook-signature");
        assertThat(payment.getStatus()).isEqualTo("PENDING");
        checkout.processSchoolWebhook(credential.id(), captured("order_fee", "pay_fee"), "webhook-signature");
        signIn(11L);
        var result = checkout.verifyOnlinePayment(new GatewayPaymentVerifyRequest("order_fee", "pay_fee",
                "checkout-signature", 100L, 11L));

        assertThat(result.verified()).isTrue();
        assertThat(payment.getStatus()).isEqualTo("SUCCESS");
        assertThat(payment.getUnallocatedAmount()).isEqualByComparingTo(BigDecimal.ZERO);
        verify(allocations, times(1)).save(any());
        verify(gateways, times(1)).fetchPayment(credential, "pay_fee");
    }

    @Test
    void cashClaimFromStudentRequiresStaffVerification() {
        var student = student(11L);
        when(students.findById(11L)).thenReturn(Optional.of(student));
        when(payments.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        var request = mock(OfflinePaymentSubmissionRequest.class);
        when(request.studentId()).thenReturn(11L);
        when(request.schoolId()).thenReturn(11L);
        when(request.paymentMode()).thenReturn("CASH");
        when(request.totalAmount()).thenReturn(BigDecimal.TEN);
        signIn(11L);

        var result = checkout.submitOfflinePayment(request, 11L);

        assertThat(result.status()).isEqualTo("PENDING");
        assertThat(result.verificationStatus()).isEqualTo("PENDING_VERIFICATION");
        verifyNoInteractions(allocations);
    }

    @Test
    void sharedWebhookSettlesOnlyTheMappedSchoolOrderAndConfirmsItAtRazorpay() {
        var credential = new SchoolGatewayService.Credential(UUID.randomUUID(), 1000, "rzp_live_fixture",
                null, null, "ACTIVE", true);
        var student = student(1000L);
        var payment = new Payment();
        payment.setId(110L);
        payment.setStudent(student);
        payment.setSchool(student.getSchool());
        payment.setStatus("PENDING");
        payment.setGatewayCredentialId(credential.id());
        payment.setGatewayOrderId("order_fee");
        payment.setAmount(BigDecimal.valueOf(19));
        payment.setUnallocatedAmount(payment.getAmount());
        payment.setCurrency("INR");
        String signature = "a".repeat(64);
        String feeEvent = new String(captured("order_fee", "pay_fee"), StandardCharsets.UTF_8);
        String subscriptionEvent = new String(captured("order_subscription", "pay_sub"), StandardCharsets.UTF_8);

        when(platform.verifyWebhookSignature(anyString(), eq(signature))).thenReturn(true);
        when(gateways.platformCredentialsForOrder("order_fee")).thenReturn(List.of(credential.id()));
        when(gateways.byId(credential.id())).thenReturn(credential);
        when(payments.findByGatewayOrderIdAndGatewayCredentialId("order_fee", credential.id())).thenReturn(Optional.of(payment));
        when(gateways.fetchPayment(credential, "pay_fee")).thenReturn(new JSONObject()
                .put("status", "captured").put("id", "pay_fee").put("order_id", "order_fee")
                .put("amount", 1900).put("currency", "INR"));
        when(jdbc.queryForList(contains("fee_payment_selected_due"), eq(Long.class), eq(110L))).thenReturn(List.of(1000L));
        when(dues.lockByIds(List.of(1000L))).thenReturn(List.of(due(1000L)));

        checkout.processWebhookEvent(subscriptionEvent, signature);
        assertThat(payment.getStatus()).isEqualTo("PENDING");
        checkout.processWebhookEvent(feeEvent, signature);
        checkout.processWebhookEvent(feeEvent, signature);

        assertThat(payment.getStatus()).isEqualTo("SUCCESS");
        verify(gateways, times(1)).fetchPayment(credential, "pay_fee");
        verify(allocations, times(1)).save(any());
    }

    private byte[] captured(String orderId, String paymentId) {
        var entity = new JSONObject().put("order_id", orderId).put("id", paymentId);
        return new JSONObject().put("event", "payment.captured").put("payload",
                new JSONObject().put("payment", new JSONObject().put("entity", entity)))
                .toString().getBytes(StandardCharsets.UTF_8);
    }

    private void signIn(long schoolId) {
        AuthContextHolder.set(new AuthenticatedUser(schoolId, schoolId, UserRole.STUDENT));
    }

    private SchoolGatewayService.Credential credential(long schoolId) {
        return new SchoolGatewayService.Credential(UUID.randomUUID(), schoolId, "rzp_test_demo" + schoolId,
                "encrypted-api", "encrypted-webhook", "ACTIVE");
    }

    private Student student(long schoolId) {
        var school = new School();
        school.setId(schoolId);
        school.setName("School " + schoolId);
        var student = new Student();
        student.setId(schoolId);
        student.setSchool(school);
        student.setUserId(schoolId);
        student.setFirstName("Student");
        return student;
    }

    private FeeDue due(long id) {
        var due = new FeeDue();
        due.setId(id);
        due.setTitle("Book Fee");
        due.setAmount(BigDecimal.valueOf(20));
        due.setDiscountAmount(BigDecimal.ONE);
        return due;
    }
}
