package dev.springton.internal;

/**
 * Internal hexadecimal encoding helper shared across packages.
 */
public final class Hex {

    private Hex() {
    }

    public static String encode(byte[] bytes) {
        char[] digits = new char[bytes.length * 2];
        char[] alphabet = "0123456789abcdef".toCharArray();
        for (int i = 0; i < bytes.length; i++) {
            int value = bytes[i] & 0xFF;
            digits[i * 2] = alphabet[value >>> 4];
            digits[i * 2 + 1] = alphabet[value & 0x0F];
        }
        return new String(digits);
    }
}
