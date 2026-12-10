package com.school.erp.service.finance;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;

@Component
class GatewaySecretCipher {
    private final String key;
    private final SecureRandom random = new SecureRandom();

    GatewaySecretCipher(@Value("${app.payment.byog.encryption-key:}") String key) {
        this.key = key;
    }

    String encrypt(String secret, String binding) {
        byte[] nonce = new byte[12];
        random.nextBytes(nonce);
        byte[] encrypted = transform(Cipher.ENCRYPT_MODE, nonce, secret.getBytes(StandardCharsets.UTF_8), binding);
        return Base64.getEncoder().encodeToString(ByteBuffer.allocate(nonce.length + encrypted.length)
                .put(nonce).put(encrypted).array());
    }

    String decrypt(String secret, String binding) {
        ByteBuffer data = ByteBuffer.wrap(Base64.getDecoder().decode(secret));
        byte[] nonce = new byte[12];
        data.get(nonce);
        byte[] encrypted = new byte[data.remaining()];
        data.get(encrypted);
        return new String(transform(Cipher.DECRYPT_MODE, nonce, encrypted, binding), StandardCharsets.UTF_8);
    }

    private byte[] transform(int mode, byte[] nonce, byte[] input, String binding) {
        try {
            byte[] decoded = Base64.getDecoder().decode(key);
            if (decoded.length != 32) {
                throw new IllegalStateException("School gateway encryption requires a 256-bit key");
            }
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(mode, new SecretKeySpec(decoded, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(binding.getBytes(StandardCharsets.UTF_8));
            return cipher.doFinal(input);
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new IllegalStateException("School gateway secret could not be processed");
        }
    }
}
