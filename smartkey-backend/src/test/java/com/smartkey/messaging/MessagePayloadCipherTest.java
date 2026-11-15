package com.smartkey.messaging;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.Base64;

import org.junit.jupiter.api.Test;

import com.smartkey.messaging.config.MessagingProperties;
import com.smartkey.messaging.domain.EncryptedPayload;
import com.smartkey.messaging.service.MessagePayloadCipher;
import com.smartkey.messaging.service.MessagePayloadException;

class MessagePayloadCipherTest {

    private static final Instant NOW = Instant.parse("2026-11-13T10:00:00Z");

    @Test
    void encryptsAndDecryptsWithFreshGcmNonces() {
        MessagingProperties properties = properties();
        MessagePayloadCipher cipher = new MessagePayloadCipher(properties, clock());

        EncryptedPayload first = cipher.encrypt("message:one", "body", NOW.plusSeconds(60));
        EncryptedPayload second = cipher.encrypt("message:two", "body", NOW.plusSeconds(60));

        assertThat(first.nonce()).hasSize(12).isNotEqualTo(second.nonce());
        assertThat(cipher.decrypt("message:one", first, NOW.plusSeconds(60))).isEqualTo("body");
    }

    @Test
    void rejectsTamperedCiphertextAndWrongContext() {
        MessagePayloadCipher cipher = new MessagePayloadCipher(properties(), clock());
        EncryptedPayload encrypted = cipher.encrypt("message:one", "body", NOW.plusSeconds(60));
        byte[] tampered = encrypted.ciphertext().clone();
        tampered[0] ^= 1;
        EncryptedPayload changed = new EncryptedPayload(encrypted.keyId(), encrypted.nonce(), tampered);

        assertThatThrownBy(() -> cipher.decrypt("message:one", changed, NOW.plusSeconds(60)))
                .isInstanceOf(MessagePayloadException.class).hasMessage("CIPHERTEXT_INVALID");
        assertThatThrownBy(() -> cipher.decrypt("message:two", encrypted, NOW.plusSeconds(60)))
                .isInstanceOf(MessagePayloadException.class).hasMessage("CIPHERTEXT_INVALID");
    }

    @Test
    void rejectsExpiredPayloadAndMissingOrRotatedKey() {
        MessagingProperties properties = properties();
        MessagePayloadCipher cipher = new MessagePayloadCipher(properties, clock());
        EncryptedPayload encrypted = cipher.encrypt("message:one", "body", NOW.plusSeconds(5));

        MessagePayloadCipher expiredCipher = new MessagePayloadCipher(properties,
                Clock.offset(clock(), Duration.ofSeconds(5)));
        assertThatThrownBy(() -> expiredCipher.decrypt("message:one", encrypted, NOW.plusSeconds(5)))
                .isInstanceOf(MessagePayloadException.class).hasMessage("PAYLOAD_EXPIRED");
        properties.setEncryptionKeyId("v2");
        assertThatThrownBy(() -> cipher.decrypt("message:one", encrypted, NOW.plusSeconds(5)))
                .isInstanceOf(MessagePayloadException.class).hasMessage("DECRYPTION_KEY_UNAVAILABLE");
        properties.setEncryptionKey("");
        assertThatThrownBy(() -> cipher.encrypt("message:two", "body", NOW.plusSeconds(10)))
                .isInstanceOf(MessagePayloadException.class).hasMessage("ENCRYPTION_KEY_UNAVAILABLE");
    }

    private static MessagingProperties properties() {
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        MessagingProperties properties = new MessagingProperties();
        properties.setEncryptionKey(Base64.getEncoder().encodeToString(key));
        return properties;
    }

    private static Clock clock() {
        return Clock.fixed(NOW, ZoneOffset.UTC);
    }
}
