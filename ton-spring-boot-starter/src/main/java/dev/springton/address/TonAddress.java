package dev.springton.address;

import java.util.Arrays;
import java.util.Base64;
import java.util.Locale;
import java.util.Objects;

/**
 * A TON account address. Equality ignores bounceable and URL-safe spelling, so {@code UQ...}, {@code EQ...} and {@code 0:...} of the same account match.
 */
public final class TonAddress {

    private static final int HASH_BYTES = 32;
    private static final int FRIENDLY_BYTES = 36;

    private final int workchain;
    private final byte[] hash;
    private final boolean testnet;

    private TonAddress(int workchain, byte[] hash, boolean testnet) {
        this.workchain = workchain;
        this.hash = hash;
        this.testnet = testnet;
    }

    public static TonAddress parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("TON address is empty");
        }
        String trimmed = value.trim();
        if (trimmed.indexOf(':') >= 0) {
            return parseRaw(trimmed);
        }
        return parseFriendly(trimmed);
    }

    public int workchain() {
        return workchain;
    }

    public boolean isTestnet() {
        return testnet;
    }

    public String toRaw() {
        return workchain + ":" + toHex(hash);
    }

    /**
     * User-friendly base64url form without padding. Bounceable addresses start with {@code EQ} on mainnet, non-bounceable with {@code UQ}.
     */
    public String toFriendly(boolean bounceable, boolean testnetFlag) {
        if (workchain < Byte.MIN_VALUE || workchain > Byte.MAX_VALUE) {
            throw new IllegalArgumentException("Workchain does not fit into a friendly address: " + workchain);
        }
        byte[] data = new byte[FRIENDLY_BYTES];
        int tag = bounceable ? 0x11 : 0x51;
        if (testnetFlag) {
            tag |= 0x80;
        }
        data[0] = (byte) tag;
        data[1] = (byte) workchain;
        System.arraycopy(hash, 0, data, 2, HASH_BYTES);
        int crc = crc16(data, FRIENDLY_BYTES - 2);
        data[34] = (byte) (crc >> 8);
        data[35] = (byte) crc;
        return Base64.getUrlEncoder().withoutPadding().encodeToString(data);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TonAddress that)) {
            return false;
        }
        return workchain == that.workchain && Arrays.equals(hash, that.hash);
    }

    @Override
    public int hashCode() {
        return Objects.hash(workchain, Arrays.hashCode(hash));
    }

    @Override
    public String toString() {
        return toRaw();
    }

    private static TonAddress parseRaw(String value) {
        int colon = value.indexOf(':');
        int workchain;
        try {
            workchain = Integer.parseInt(value.substring(0, colon).trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid TON address (bad workchain): " + value);
        }
        String hex = value.substring(colon + 1).trim().toLowerCase(Locale.ROOT);
        if (hex.isEmpty()) {
            throw new IllegalArgumentException("Invalid TON address (empty hash part): " + value);
        }
        if (!hex.matches("[0-9a-f]{64}")) {
            throw new IllegalArgumentException("Invalid TON address (hash must be 64 hex chars): " + value);
        }
        return new TonAddress(workchain, decodeHex(hex), false);
    }

    private static TonAddress parseFriendly(String value) {
        String base64 = value.replace('-', '+').replace('_', '/');
        int padding = base64.length() % 4;
        if (padding != 0) {
            base64 = base64 + "=".repeat(4 - padding);
        }
        byte[] data;
        try {
            data = Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid TON address: " + value);
        }
        if (data.length != FRIENDLY_BYTES) {
            throw new IllegalArgumentException("Invalid TON address: " + value);
        }
        int flags = data[0] & 0xFF;
        int tag = flags & 0x7F;
        if (tag != 0x11 && tag != 0x51) {
            throw new IllegalArgumentException("Invalid TON address tag: " + value);
        }
        int expected = ((data[34] & 0xFF) << 8) | (data[35] & 0xFF);
        if (expected != crc16(data, FRIENDLY_BYTES - 2)) {
            throw new IllegalArgumentException("Invalid TON address checksum: " + value);
        }
        byte[] hash = Arrays.copyOfRange(data, 2, 2 + HASH_BYTES);
        return new TonAddress(data[1], hash, (flags & 0x80) != 0);
    }

    static int crc16(byte[] data, int length) {
        int crc = 0;
        for (int i = 0; i < length; i++) {
            crc ^= (data[i] & 0xFF) << 8;
            for (int bit = 0; bit < 8; bit++) {
                if ((crc & 0x8000) != 0) {
                    crc = (crc << 1) ^ 0x1021;
                } else {
                    crc <<= 1;
                }
                crc &= 0xFFFF;
            }
        }
        return crc;
    }

    private static byte[] decodeHex(String hex) {
        byte[] bytes = new byte[hex.length() / 2];
        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return bytes;
    }

    private static String toHex(byte[] bytes) {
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
