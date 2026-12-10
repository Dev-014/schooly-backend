package com.school.erp.service.finance;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SchoolGatewaySecurityTest {
    @Test
    void ciphertextIsBoundToCredentialAndPurpose() {
        GatewaySecretCipher cipher = new GatewaySecretCipher(Base64.getEncoder().encodeToString(new byte[32]));
        String encrypted = cipher.encrypt("school-secret", "account-one:api");

        assertThat(cipher.decrypt(encrypted, "account-one:api")).isEqualTo("school-secret");
        assertThat(cipher.encrypt("school-secret", "account-one:api")).isNotEqualTo(encrypted);
        assertThatThrownBy(() -> cipher.decrypt(encrypted, "account-two:api")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> cipher.decrypt(encrypted, "account-one:webhook")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void webhookSignatureUsesExactBytesAndTheMatchingSecret() {
        byte[] payload = "The quick brown fox jumps over the lazy dog".getBytes(StandardCharsets.UTF_8);
        String signature = "f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8";

        assertThat(SchoolGatewayService.matches(payload, signature, "key")).isTrue();
        assertThat(SchoolGatewayService.matches(payload, signature, "another key")).isFalse();
        payload[0] = 't';
        assertThat(SchoolGatewayService.matches(payload, signature, "key")).isFalse();
        assertThat(SchoolGatewayService.matches(payload, null, "key")).isFalse();
    }
}
