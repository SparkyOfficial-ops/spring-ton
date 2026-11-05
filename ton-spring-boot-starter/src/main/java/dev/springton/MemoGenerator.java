package dev.springton;

import java.security.SecureRandom;

final class MemoGenerator {

    private final SecureRandom random = new SecureRandom();

    String next(java.util.function.Predicate<String> taken) {
        for (int attempt = 0; attempt < 5; attempt++) {
            byte[] bytes = new byte[5];
            random.nextBytes(bytes);
            String memo = "pay-" + hex(bytes);
            if (!taken.test(memo)) {
                return memo;
            }
        }
        throw new TonPaymentException("Could not allocate a payment memo");
    }

    private static String hex(byte[] bytes) {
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
