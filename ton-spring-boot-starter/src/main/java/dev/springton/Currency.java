package dev.springton;

import java.util.Locale;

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

    /**
     * Case-insensitive lookup by symbol name.
     *
     * @throws IllegalArgumentException if no currency matches {@code symbol}
     */
    public static Currency fromSymbol(String symbol) {
        if (symbol == null) {
            throw new IllegalArgumentException("Currency symbol must not be null");
        }
        return valueOf(symbol.toUpperCase(Locale.ROOT));
    }
}
