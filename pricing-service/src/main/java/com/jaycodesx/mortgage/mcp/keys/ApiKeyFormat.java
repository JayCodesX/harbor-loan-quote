package com.jaycodesx.mortgage.mcp.keys;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/**
 * What a key looks like and how it is hashed (ADR-0059).
 *
 * <p>A key is {@code hbr_<prefix>_<secret>}. The prefix is 8 lowercase letters and digits and
 * is public: it is stored in the clear and shown in the owner's list. The secret is 32 random
 * bytes, base64url encoded. Only the SHA-256 of the whole key is stored.
 *
 * <p>SHA-256 with no work factor is deliberate. A slow hash protects short, guessable
 * passwords. A key with 256 bits of randomness cannot be guessed, so a fast hash loses nothing
 * and keeps the check cheap on every request.
 */
final class ApiKeyFormat {

    static final String MARKER = "hbr_";
    static final int PREFIX_LENGTH = 8;
    private static final int SECRET_BYTES = 32;
    private static final String PREFIX_ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789";
    /** Longest text worth looking at. A real key is 56 characters. */
    private static final int MAX_LENGTH = 128;

    private ApiKeyFormat() {
    }

    static String newPrefix(SecureRandom random) {
        StringBuilder prefix = new StringBuilder(PREFIX_LENGTH);
        for (int i = 0; i < PREFIX_LENGTH; i++) {
            prefix.append(PREFIX_ALPHABET.charAt(random.nextInt(PREFIX_ALPHABET.length())));
        }
        return prefix.toString();
    }

    static String newKey(String prefix, SecureRandom random) {
        byte[] secret = new byte[SECRET_BYTES];
        random.nextBytes(secret);
        return MARKER + prefix + "_" + Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
    }

    /** The public prefix of something presented as a key, or empty if it is not shaped like one. */
    static Optional<String> prefixOf(String presented) {
        if (presented == null || presented.length() > MAX_LENGTH || !presented.startsWith(MARKER)) {
            return Optional.empty();
        }
        int prefixEnd = MARKER.length() + PREFIX_LENGTH;
        if (presented.length() <= prefixEnd + 1 || presented.charAt(prefixEnd) != '_') {
            return Optional.empty();
        }
        String prefix = presented.substring(MARKER.length(), prefixEnd);
        for (int i = 0; i < prefix.length(); i++) {
            if (PREFIX_ALPHABET.indexOf(prefix.charAt(i)) < 0) {
                return Optional.empty();
            }
        }
        return Optional.of(prefix);
    }

    static String hash(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(key.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    /** Compares a presented key against a stored hash without leaking where they differ. */
    static boolean matches(String presented, String storedHash) {
        return MessageDigest.isEqual(
                hash(presented).getBytes(StandardCharsets.US_ASCII),
                storedHash.getBytes(StandardCharsets.US_ASCII));
    }
}
