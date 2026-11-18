package com.smartkey.ical;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class IcalUrlCipher {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int NONCE_BYTES = 12;
    private final String encodedKey;

    public IcalUrlCipher(@Value("${smartkey.ical.encryption-key:}") String encodedKey) {
        this.encodedKey = encodedKey;
    }

    public EncryptedUrl encrypt(String url, String feedId) {
        try {
            byte[] nonce = new byte[NONCE_BYTES];
            RANDOM.nextBytes(nonce);
            Cipher cipher = cipher(Cipher.ENCRYPT_MODE, nonce, feedId);
            return new EncryptedUrl(nonce, cipher.doFinal(url.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException("iCal encryption is not configured correctly");
        }
    }

    public String decrypt(byte[] nonce, byte[] ciphertext, String feedId) {
        try {
            return new String(cipher(Cipher.DECRYPT_MODE, nonce, feedId).doFinal(ciphertext), StandardCharsets.UTF_8);
        } catch (Exception exception) {
            throw new IllegalStateException("stored iCal feed cannot be decrypted");
        }
    }

    private Cipher cipher(int mode, byte[] nonce, String feedId) throws Exception {
        byte[] key = Base64.getDecoder().decode(encodedKey);
        if (key.length != 32) throw new IllegalArgumentException("key length");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(mode, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
        cipher.updateAAD(feedId.getBytes(StandardCharsets.UTF_8));
        return cipher;
    }

    public record EncryptedUrl(byte[] nonce, byte[] ciphertext) { }
}
