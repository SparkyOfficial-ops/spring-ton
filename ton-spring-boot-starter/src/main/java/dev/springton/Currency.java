package dev.springton;

/**
 * Asset the merchant is willing to accept.
 * TON is the native coin (9 decimals). USDT is the official Tether jetton (6 decimals).
 */
public enum Currency {
    TON(9),
    USDT(6);

    private final int decimals;

    Currency(int decimals) {
        this.decimals = decimals;
    }

    public int decimals() {
        return decimals;
    }
}
