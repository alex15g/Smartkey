package com.smartkey.device.service;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

//verification data that a box can check without the backend secret
//the password is deviceId:slot:pin, so a verifier can not be reused on another box or slot
public final class Pbkdf2Verifier {

    private static final String JCA_ALGORITHM = "PBKDF2WithHmacSHA256";
    private static final int SALT_BYTES = 16;
    private static final int HASH_BITS = 256;
    private static final SecureRandom RANDOM = new SecureRandom();

    public record Verifier(String salt, String hash, int iterations) {
    }

    private Pbkdf2Verifier() {
    }

    public static Verifier create(String deviceId, int slot, String pin, int iterations) {
        byte[] salt = new byte[SALT_BYTES];
        RANDOM.nextBytes(salt);
        byte[] hash = derive(password(deviceId, slot, pin), salt, iterations);
        return new Verifier(Base64.getEncoder().encodeToString(salt), Base64.getEncoder().encodeToString(hash),
                iterations);
    }

    //constant time comparison of the derived hash
    public static boolean matches(String deviceId, int slot, String pin, Verifier verifier) {
        byte[] salt = Base64.getDecoder().decode(verifier.salt());
        byte[] expected = Base64.getDecoder().decode(verifier.hash());
        byte[] actual = derive(password(deviceId, slot, pin), salt, verifier.iterations());
        return MessageDigest.isEqual(expected, actual);
    }

    static byte[] derive(String password, byte[] salt, int iterations) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, HASH_BITS);
        try {
            return SecretKeyFactory.getInstance(JCA_ALGORITHM).generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("pbkdf2 is not available", ex);
        } finally {
            spec.clearPassword();
        }
    }

    private static String password(String deviceId, int slot, String pin) {
        return deviceId + ":" + slot + ":" + pin;
    }
}
