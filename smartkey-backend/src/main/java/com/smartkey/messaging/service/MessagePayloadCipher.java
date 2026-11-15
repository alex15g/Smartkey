package com.smartkey.messaging.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;

import javax.crypto.AEADBadTagException;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import com.smartkey.messaging.config.MessagingProperties;
import com.smartkey.messaging.domain.EncryptedPayload;

@Component
public class MessagePayloadCipher {

    private static final int NONCE_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;

    private final MessagingProperties properties;
    private final Clock clock;
    private final SecureRandom random = new SecureRandom();

    public MessagePayloadCipher(MessagingProperties properties, Clock clock) {
        this.properties = properties;
        this.clock = clock;
    }

    public EncryptedPayload encrypt(String context, String plaintext, Instant expiresAt) {
        if (expiresAt == null || !expiresAt.isAfter(clock.instant())) {
            throw new MessagePayloadException("PAYLOAD_EXPIRED");
        }
        if (properties.getEncryptionKeyId() == null || properties.getEncryptionKeyId().isBlank()) {
            throw new MessagePayloadException("ENCRYPTION_KEY_ID_INVALID");
        }
        byte[] key = encryptionKey();
        byte[] nonce = new byte[NONCE_LENGTH];
        random.nextBytes(nonce);
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(TAG_LENGTH_BITS, nonce));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return new EncryptedPayload(properties.getEncryptionKeyId(), nonce,
                    cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException ex) {
            throw new MessagePayloadException("ENCRYPTION_FAILED");
        }
    }

    public String decrypt(String context, EncryptedPayload payload, Instant expiresAt) {
        if (expiresAt == null || !expiresAt.isAfter(clock.instant())) {
            throw new MessagePayloadException("PAYLOAD_EXPIRED");
        }
        if (payload.keyId() == null || !payload.keyId().equals(properties.getEncryptionKeyId())) {
            throw new MessagePayloadException("DECRYPTION_KEY_UNAVAILABLE");
        }
        if (payload.nonce() == null || payload.nonce().length != NONCE_LENGTH
                || payload.ciphertext() == null || payload.ciphertext().length < 16) {
            throw new MessagePayloadException("CIPHERTEXT_INVALID");
        }
        byte[] key = encryptionKey();
        try {
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(key, "AES"),
                    new GCMParameterSpec(TAG_LENGTH_BITS, payload.nonce()));
            cipher.updateAAD(context.getBytes(StandardCharsets.UTF_8));
            return new String(cipher.doFinal(payload.ciphertext()), StandardCharsets.UTF_8);
        } catch (AEADBadTagException ex) {
            throw new MessagePayloadException("CIPHERTEXT_INVALID");
        } catch (GeneralSecurityException | IllegalArgumentException ex) {
            throw new MessagePayloadException("DECRYPTION_FAILED");
        }
    }

    private byte[] encryptionKey() {
        String configured = properties.getEncryptionKey();
        if (configured == null || configured.isBlank()) {
            throw new MessagePayloadException("ENCRYPTION_KEY_UNAVAILABLE");
        }
        try {
            byte[] key = Base64.getDecoder().decode(configured);
            if (key.length != 32) {
                throw new MessagePayloadException("ENCRYPTION_KEY_INVALID");
            }
            return key;
        } catch (IllegalArgumentException ex) {
            throw new MessagePayloadException("ENCRYPTION_KEY_INVALID");
        }
    }
}
