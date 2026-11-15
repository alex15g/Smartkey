package com.smartkey.messaging.domain;

public record EncryptedPayload(String keyId, byte[] nonce, byte[] ciphertext) {
}
