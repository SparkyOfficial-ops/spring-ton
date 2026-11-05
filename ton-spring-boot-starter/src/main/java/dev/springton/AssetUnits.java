package dev.springton;

import java.math.BigDecimal;
import java.math.BigInteger;

public final class AssetUnits {

    private AssetUnits() {
    }

    public static BigInteger toBaseUnits(BigDecimal amount, int decimals) {
        if (amount == null) {
            throw new IllegalArgumentException("Amount is required");
        }
        if (amount.signum() <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }
        try {
            return amount.movePointRight(decimals).toBigIntegerExact();
        } catch (ArithmeticException e) {
            throw new IllegalArgumentException("Amount has more than " + decimals + " decimal places");
        }
    }

    public static BigDecimal fromBaseUnits(BigInteger units, int decimals) {
        return new BigDecimal(units).movePointLeft(decimals);
    }
}
