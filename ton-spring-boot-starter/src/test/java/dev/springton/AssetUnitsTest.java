package dev.springton;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AssetUnitsTest {

    @Test
    void tonToNanotons() {
        assertEquals(new BigInteger("1500000000"), AssetUnits.toBaseUnits(new BigDecimal("1.5"), 9));
    }

    @Test
    void usdtToMicrousdt() {
        assertEquals(new BigInteger("15000000"), AssetUnits.toBaseUnits(new BigDecimal("15"), 6));
    }

    @Test
    void tooManyDecimalsThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> AssetUnits.toBaseUnits(new BigDecimal("1.0000001"), 6));
    }

    @Test
    void zeroAmountThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> AssetUnits.toBaseUnits(BigDecimal.ZERO, 9));
    }

    @Test
    void negativeAmountThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> AssetUnits.toBaseUnits(new BigDecimal("-1"), 9));
    }

    @Test
    void nullAmountThrows() {
        assertThrows(IllegalArgumentException.class,
                () -> AssetUnits.toBaseUnits(null, 9));
    }

    @Test
    void fromBaseUnitsRoundTrip() {
        BigDecimal original = new BigDecimal("15.500000");
        BigInteger units = AssetUnits.toBaseUnits(original, 6);
        BigDecimal back = AssetUnits.fromBaseUnits(units, 6);
        assertEquals(0, original.compareTo(back));
    }
}
