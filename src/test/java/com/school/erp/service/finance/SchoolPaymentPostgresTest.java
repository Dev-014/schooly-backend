package com.school.erp.service.finance;

import com.school.erp.dto.payment.GatewayPaymentVerifyRequest;
import com.school.erp.entity.auth.UserRole;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.AuthenticatedUser;
import org.json.JSONObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@SpringBootTest(properties = {
        "app.payment.byog.import-enabled=false",
        "app.sample-data.enabled=false",
        "spring.flyway.repair=false"
})
@EnabledIfEnvironmentVariable(named = "SCHOOL_BYOG_TEST_JDBC",
        matches = "jdbc:postgresql://127[.]0[.]0[.]1:[0-9]+/schooly_byog_test")
class SchoolPaymentPostgresTest {
    @Autowired private JdbcTemplate jdbc;
    @Autowired private FeePaymentService service;
    @MockitoBean private SchoolGatewayService gateway;

    @DynamicPropertySource
    static void disposableDatabase(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", () -> System.getenv("SCHOOL_BYOG_TEST_JDBC"));
        properties.add("spring.datasource.username", () -> "byog_test");
        properties.add("spring.datasource.password", () -> "");
    }

    @Test
    void webhookAndCheckoutCallbackSettleOneAllocationInOverlappingTransactions() throws Exception {
        UUID credentialId = UUID.randomUUID();
        String orderId = "order_" + credentialId.toString().replace("-", "");
        String paymentId = "pay_test";
        long school = insert("""
                INSERT INTO schools (name, code, status) VALUES ('BYOG concurrency', ?, 'ACTIVE') RETURNING id
                """, "byog_" + credentialId);
        long schoolClass = insert("INSERT INTO class (name, school_id) VALUES ('Grade 6', ?) RETURNING id", school);
        long student = insert("""
                INSERT INTO student (admission_no, first_name, class_id, school_id, user_id, status)
                VALUES ('TEST', 'Test', ?, ?, 123, 'ACTIVE') RETURNING id
                """, schoolClass, school);
        long due = insert("""
                INSERT INTO fee_due (student_id, school_id, title, amount, paid_amount, due_date, status)
                VALUES (?, ?, 'Fee', 19, 0, CURRENT_DATE, 'UNPAID') RETURNING id
                """, student, school);
        jdbc.update("""
                INSERT INTO school_gateway_credential (id, school_id, provider, mode, key_id, api_secret, webhook_secret, status)
                VALUES (?, ?, 'RAZORPAY', 'TEST', 'rzp_test_fixture', 'fixture', 'fixture', 'ACTIVE')
                """, credentialId, school);
        long payment = insert("""
                INSERT INTO fee_payment (school_id, student_id, amount, unallocated_amount, payment_mode, status,
                   currency, gateway_order_id, gateway_credential_id, receipt_number)
                VALUES (?, ?, 19, 19, 'ONLINE', 'PENDING', 'INR', ?, ?, 'REC-TEST') RETURNING id
                """, school, student, orderId, credentialId);
        jdbc.update("INSERT INTO fee_payment_selected_due (payment_id, fee_due_id) VALUES (?, ?)", payment, due);

        var credential = new SchoolGatewayService.Credential(
                credentialId, school, "rzp_test_fixture", "fixture", "fixture", "ACTIVE");
        String webhook = """
                {"event":"payment.captured","payload":{"payment":{"entity":{"order_id":"%s","id":"%s"}}}}
                """.formatted(orderId, paymentId);
        byte[] payload = webhook.getBytes(StandardCharsets.UTF_8);
        var capture = new JSONObject().put("status", "captured").put("id", paymentId)
                .put("order_id", orderId).put("amount", 1900).put("currency", "INR");
        var webhookLocked = new CountDownLatch(1);
        var checkoutStarted = new CountDownLatch(1);
        var allowSettlement = new CountDownLatch(1);
        when(gateway.byId(credentialId)).thenReturn(credential);
        when(gateway.verifyWebhook(credential, payload, "signature")).thenReturn(true);
        when(gateway.verifyCheckout(credential, orderId, paymentId, "signature")).thenReturn(true);
        when(gateway.fetchPayment(credential, paymentId)).thenAnswer(call -> {
            webhookLocked.countDown();
            assertThat(allowSettlement.await(15, TimeUnit.SECONDS)).isTrue();
            return capture;
        });

        var workers = Executors.newFixedThreadPool(2);
        try {
            var webhookResult = workers.submit(() -> service.processSchoolWebhook(credentialId, payload, "signature"));
            assertThat(webhookLocked.await(5, TimeUnit.SECONDS)).isTrue();
            var checkoutResult = workers.submit(() -> {
                AuthContextHolder.set(new AuthenticatedUser(123L, school, UserRole.STUDENT));
                try {
                    checkoutStarted.countDown();
                    return service.verifyOnlinePayment(new GatewayPaymentVerifyRequest(orderId, paymentId,
                            "signature", payment, school));
                } finally {
                    AuthContextHolder.clear();
                }
            });
            assertThat(checkoutStarted.await(5, TimeUnit.SECONDS)).isTrue();
            awaitCheckoutWaitingForPaymentLock();
            allowSettlement.countDown();
            webhookResult.get(10, TimeUnit.SECONDS);
            assertThat(checkoutResult.get(10, TimeUnit.SECONDS).verified()).isTrue();
            verify(gateway, times(1)).fetchPayment(credential, paymentId);
            assertThat(jdbc.queryForObject("SELECT status FROM fee_payment WHERE id = ?", String.class, payment))
                    .isEqualTo("SUCCESS");
            assertThat(jdbc.queryForObject("SELECT paid_amount FROM fee_due WHERE id = ?", BigDecimal.class, due))
                    .isEqualByComparingTo("19");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM fee_payment_allocation WHERE fee_payment_id = ?",
                    Long.class, payment)).isEqualTo(1L);
        } finally {
            allowSettlement.countDown();
            workers.shutdownNow();
            workers.awaitTermination(10, TimeUnit.SECONDS);
            jdbc.update("DELETE FROM gateway_transaction_log WHERE school_id = ?", school);
            jdbc.update("DELETE FROM fee_payment_allocation WHERE fee_payment_id = ?", payment);
            jdbc.update("DELETE FROM fee_payment_selected_due WHERE payment_id = ?", payment);
            jdbc.update("DELETE FROM fee_payment WHERE id = ?", payment);
            jdbc.update("DELETE FROM school_gateway_credential WHERE id = ?", credentialId);
            jdbc.update("DELETE FROM fee_due WHERE id = ?", due);
            jdbc.update("DELETE FROM student WHERE id = ?", student);
            jdbc.update("DELETE FROM class WHERE id = ?", schoolClass);
            jdbc.update("DELETE FROM schools WHERE id = ?", school);
        }
    }

    private void awaitCheckoutWaitingForPaymentLock() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(jdbc.queryForObject("""
                    SELECT EXISTS (
                        SELECT 1 FROM pg_stat_activity
                        WHERE datname = current_database()
                          AND wait_event_type = 'Lock'
                          AND lower(query) LIKE '%from fee_payment%'
                    )
                    """, Boolean.class))) {
                return;
            }
            Thread.sleep(25);
        }
        throw new AssertionError("Checkout did not wait for the webhook's payment row lock");
    }

    private long insert(String sql, Object... parameters) {
        return jdbc.queryForObject(sql, Long.class, parameters);
    }
}
