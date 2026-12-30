package dev.springton;

import dev.springton.internal.Hex;

import java.security.SecureRandom;

final class MemoGenerator {

    private final SecureRandom random = new SecureRandom();

    String next(java.util.function.Predicate<String> taken) {
        for (int attempt = 0; attempt < 5; attempt++) {
            byte[] bytes = new byte[5];
            random.nextBytes(bytes);
            String memo = "pay-" + Hex.encode(bytes);
            if (!taken.test(memo)) {
                return memo;
            }
        }
        throw new TonPaymentException("Could not allocate a payment memo");
    }
}
