package com.arthmatic.shumelahire.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;

/**
 * The reference a candidate sees for an application, e.g. {@code APP-2026-7F3K9QX2}.
 *
 * <p>Derived from the application's id rather than issued from a counter: DynamoDB has no
 * sequence, a max-plus-one scheme races under concurrent submissions, and a derived value exists
 * for every application ever filed without a backfill. The code is 8 Crockford base-32 characters
 * (40 bits) of a SHA-256 of the id, so it cannot be guessed or counted, and a collision inside one
 * tenant's yearly volume is vanishingly unlikely. The year is the year the application was made.</p>
 */
public final class ApplicationReference {

    /** Crockford base 32: no I, L, O or U, so it reads aloud and types without confusion. */
    private static final char[] ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ".toCharArray();

    private ApplicationReference() {}

    public static String of(String applicationId, LocalDateTime madeAt) {
        if (applicationId == null || applicationId.isBlank()) return null;
        String code = code(applicationId);
        return madeAt == null ? "APP-" + code : "APP-" + madeAt.getYear() + "-" + code;
    }

    static String code(String applicationId) {
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(applicationId.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
        long bits = 0;
        for (int i = 0; i < 5; i++) {
            bits = (bits << 8) | (digest[i] & 0xFF);
        }
        char[] out = new char[8];
        for (int i = 7; i >= 0; i--) {
            out[i] = ALPHABET[(int) (bits & 31)];
            bits >>>= 5;
        }
        return new String(out);
    }
}
