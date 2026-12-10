package com.school.erp.service.finance;

import com.razorpay.RazorpayClient;
import com.razorpay.RazorpayException;
import com.school.erp.exception.BadRequestException;
import com.school.erp.exception.ForbiddenException;
import org.json.JSONObject;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

@Service
public class SchoolGatewayService {
    public static final String VIEW = "settings.payment_settings.view";
    public static final String MANAGE = "settings.payment_settings.manage";
    private final JdbcTemplate jdbc;
    private final GatewaySecretCipher cipher;
    private final String mode;
    private final Environment environment;

    public SchoolGatewayService(JdbcTemplate jdbc, GatewaySecretCipher cipher, Environment environment,
                                @Value("${app.payment.byog.mode:LIVE}") String mode) {
        if (!List.of("LIVE", "TEST").contains(mode)) {
            throw new IllegalArgumentException("School gateway mode must be LIVE or TEST");
        }
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.mode = mode;
        this.environment = environment;
    }

    public record Details(String schoolName, String mode, String activeKey, String pendingKey, String webhookPath) {}

    public record Credential(UUID id, long schoolId, String keyId, String apiSecret, String webhookSecret, String status, boolean platformManaged) {
        public Credential(UUID id, long schoolId, String keyId, String apiSecret, String webhookSecret, String status) {
            this(id, schoolId, keyId, apiSecret, webhookSecret, status, false);
        }

        @Override
        public String toString() {
            return "Razorpay credential " + id;
        }
    }

    public Details details(long schoolId) {
        String name = jdbc.queryForObject("select name from schools where id = ?", String.class, schoolId);
        var active = current(schoolId, "ACTIVE");
        if (active != null && active.platformManaged() && !platformAvailable()) active = null;
        var pending = current(schoolId, "PENDING");
        var setup = pending != null ? pending : active;
        return new Details(name, mode, mask(active), mask(pending),
                webhookPath(setup));
    }

    private String webhookPath(Credential credential) {
        if (credential == null) return null;
        return credential.platformManaged() ? "/api/v1/webhooks/razorpay" : "/api/v1/webhooks/razorpay/schools/" + credential.id();
    }

    private String mask(Credential credential) {
        if (credential == null) return null;
        String key = credential.keyId();
        return "••••" + key.substring(key.length() - 4);
    }

    @Transactional
    public Details save(long schoolId, Long actor, String keyId, String apiSecret, String webhookSecret) {
        stage(schoolId, actor, keyId, apiSecret, webhookSecret, false);
        return details(schoolId);
    }

    @Transactional
    public void importForSchool(long schoolId, String schoolCode, String keyId, String apiSecret, String webhookSecret) {
        String actualCode = jdbc.queryForObject("select code from schools where id = ?", String.class, schoolId);
        if (!schoolCode.equals(actualCode)) {
            throw new IllegalStateException("School gateway import school ID and code do not match");
        }
        stage(schoolId, null, keyId, apiSecret, webhookSecret, true);
    }

    private void stage(long schoolId, Long actor, String keyId, String apiSecret, String webhookSecret, boolean importing) {
        lockSchool(schoolId);
        if (importing && jdbc.queryForObject("""
                select exists(select 1 from school_gateway_credential where school_id = ? and mode = ?)
                """, Boolean.class, schoolId, mode)) return;
        if (!keyId.matches("rzp_" + mode.toLowerCase(java.util.Locale.ROOT) + "_[A-Za-z0-9]{4,80}")
                || apiSecret.isBlank() || webhookSecret.length() < 24) {
            throw new BadRequestException("Enter a Razorpay key for this mode and a webhook secret of at least 24 characters.");
        }
        try {
            new RazorpayClient(keyId, apiSecret).orders.fetchAll(new JSONObject().put("count", 1));
        } catch (RazorpayException ex) {
            throw new BadRequestException("Razorpay credentials could not be verified. Check the key and try again.");
        }
        retire(current(schoolId, "PENDING"), actor, "REPLACED_PENDING");
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into school_gateway_credential (id, school_id, provider, mode, key_id, api_secret, webhook_secret, status)
                values (?, ?, 'RAZORPAY', ?, ?, ?, ?, 'PENDING')
                """, id, schoolId, mode, keyId, cipher.encrypt(apiSecret, id + ":api"),
                cipher.encrypt(webhookSecret, id + ":webhook"));
        audit(id, actor, importing ? "IMPORTED" : "SAVED");
    }

    @Transactional
    public Details disconnect(long schoolId, Long actor) {
        lockSchool(schoolId);
        retire(current(schoolId, "ACTIVE"), actor, "DISCONNECTED");
        retire(current(schoolId, "PENDING"), actor, "DISCONNECTED");
        return details(schoolId);
    }

    private void lockSchool(long schoolId) {
        jdbc.queryForObject("select id from schools where id = ? for update", Long.class, schoolId);
    }

    public Credential active(long schoolId) {
        jdbc.queryForObject("select id from schools where id = ? for share", Long.class, schoolId);
        Credential credential = current(schoolId, "ACTIVE");
        if (credential == null || (credential.platformManaged() && !platformAvailable())) {
            throw new BadRequestException("Online payments are unavailable for this school. Use an offline payment method.");
        }
        return credential;
    }

    private Credential current(long schoolId, String status) {
        return find("""
                school_id = ? AND mode = ? AND
                    CASE WHEN status = 'PLATFORM' THEN 'ACTIVE' ELSE status END = ?
                """, schoolId, mode, status);
    }

    public Credential byId(UUID id) {
        Credential result = find("id = ?", id);
        if (result == null) throw new ForbiddenException("Invalid gateway connection");
        return result;
    }

    private Credential find(String condition, Object... args) {
        return jdbc.query("select * from school_gateway_credential where provider = 'RAZORPAY' and " + condition,
                (rs, row) -> new Credential(rs.getObject("id", UUID.class), rs.getLong("school_id"),
                        rs.getBoolean("platform_managed") ? platformKeyId() : rs.getString("key_id"),
                        rs.getString("api_secret"), rs.getString("webhook_secret"),
                        rs.getString("status"), rs.getBoolean("platform_managed")), args).stream().findFirst().orElse(null);
    }

    public List<UUID> platformCredentialsForOrder(String orderId) {
        return jdbc.queryForList("""
                SELECT credential.id FROM school_gateway_credential credential
                JOIN fee_payment payment ON payment.gateway_credential_id = credential.id
                    AND payment.school_id = credential.school_id
                WHERE credential.platform_managed AND payment.gateway_order_id = ?
                """, UUID.class, orderId);
    }

    private String platformKeyId() {
        return environment.getProperty("app.payment.razorpay.key-id", "");
    }

    private String platformApiSecret() {
        return environment.getProperty("app.payment.razorpay.key-secret", "");
    }

    private boolean platformAvailable() {
        String webhookSecret = environment.getProperty("app.payment.razorpay.webhook-secret", "");
        return !environment.getProperty("app.payment.gateway.sandbox-mode", Boolean.class, true)
                && platformKeyId().matches("rzp_live_[A-Za-z0-9]{4,80}")
                && !platformKeyId().contains("placeholder")
                && !platformApiSecret().isBlank() && !"placeholder_secret".equals(platformApiSecret())
                && !webhookSecret.isBlank() && !"placeholder_webhook_secret".equals(webhookSecret);
    }

    private String apiSecret(Credential credential) {
        if (!credential.platformManaged()) return cipher.decrypt(credential.apiSecret(), credential.id() + ":api");
        if (!platformAvailable()) throw new IllegalStateException("The live platform Razorpay account is unavailable");
        return platformApiSecret();
    }

    public String createOrder(Credential credential, long amount, String receipt) {
        try {
            return client(credential).orders.create(new JSONObject().put("amount", amount)
                    .put("currency", "INR").put("receipt", receipt)).get("id");
        } catch (RazorpayException ex) {
            throw new BadRequestException("Razorpay could not create this payment order. Try again later.");
        }
    }

    private RazorpayClient client(Credential credential) throws RazorpayException {
        return new RazorpayClient(credential.keyId(), apiSecret(credential));
    }

    public JSONObject fetchPayment(Credential credential, String paymentId) {
        if (!paymentId.matches("pay_[A-Za-z0-9]{1,80}")) throw new BadRequestException("Invalid payment reference");
        try {
            return client(credential).payments.fetch(paymentId).toJson();
        } catch (RazorpayException ex) {
            throw new IllegalStateException("Razorpay payment could not be confirmed");
        }
    }

    public boolean verifyCheckout(Credential credential, String orderId, String paymentId, String signature) {
        return matches((orderId + "|" + paymentId).getBytes(StandardCharsets.UTF_8), signature,
                apiSecret(credential));
    }

    public boolean verifyWebhook(Credential credential, byte[] payload, String signature) {
        return !credential.platformManaged() && matches(payload, signature, cipher.decrypt(credential.webhookSecret(), credential.id() + ":webhook"));
    }

    static boolean matches(byte[] payload, String signature, String secret) {
        if (signature == null || !signature.matches("[0-9a-fA-F]{64}")) return false;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return MessageDigest.isEqual(mac.doFinal(payload), HexFormat.of().parseHex(signature));
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Gateway signature could not be verified");
        }
    }

    @Transactional
    public void activate(Credential credential) {
        if (!"PENDING".equals(credential.status())) return;
        lockSchool(credential.schoolId());
        if (!"PENDING".equals(byId(credential.id()).status())) return;
        retire(current(credential.schoolId(), "ACTIVE"), null, "REPLACED");
        jdbc.update("update school_gateway_credential set status = 'ACTIVE' where id = ?", credential.id());
        audit(credential.id(), null, "ACTIVATED");
    }

    private void retire(Credential credential, Long actor, String action) {
        if (credential == null) return;
        jdbc.update("update school_gateway_credential set status = 'RETIRED' where id = ?", credential.id());
        audit(credential.id(), actor, action);
    }

    private void audit(UUID id, Long actor, String action) {
        jdbc.update("insert into school_gateway_audit (credential_id, actor_user_id, action) values (?, ?, ?)",
                id, actor, action);
    }
}
