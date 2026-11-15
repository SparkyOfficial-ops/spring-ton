package dev.springton.address;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TonAddressParseEdgeCasesTest {

    @Test
    void emptyStringThrows() {
        assertThrows(IllegalArgumentException.class, () -> TonAddress.parse(""));
    }

    @Test
    void blankStringThrows() {
        assertThrows(IllegalArgumentException.class, () -> TonAddress.parse("   "));
    }

    @Test
    void nullThrows() {
        assertThrows(IllegalArgumentException.class, () -> TonAddress.parse(null));
    }

    @Test
    void shortHexThrows() {
        assertThrows(IllegalArgumentException.class, () -> TonAddress.parse("0:abcdef"));
    }

    @Test
    void emptyHashAfterColonThrows() {
        assertThrows(IllegalArgumentException.class, () -> TonAddress.parse("0:"));
    }

    @Test
    void nonNumericWorkchainThrows() {
        assertThrows(IllegalArgumentException.class, () -> TonAddress.parse("x:" + "ab".repeat(32)));
    }

    @Test
    void rawAndFriendlyFormsAreEqual() {
        String raw = "0:" + "ab".repeat(32);
        TonAddress fromRaw = TonAddress.parse(raw);
        String friendly = fromRaw.toFriendly(false, false);
        TonAddress fromFriendly = TonAddress.parse(friendly);
        assertEquals(fromRaw, fromFriendly);
    }

    @Test
    void testnetFlagDoesNotAffectEquality() {
        TonAddress a = TonAddress.parse("0:" + "cd".repeat(32));
        // toFriendly with testnet=true vs mainnet should still parse to same account
        String testnetFriendly = a.toFriendly(false, true);
        TonAddress b = TonAddress.parse(testnetFriendly);
        assertEquals(a, b);
        assertTrue(b.isTestnet());
    }

    @Test
    void bouncableAndNonBouncableAreEqual() {
        TonAddress addr = TonAddress.parse("0:" + "12".repeat(32));
        TonAddress bounceable = TonAddress.parse(addr.toFriendly(true, false));
        TonAddress nonBounceable = TonAddress.parse(addr.toFriendly(false, false));
        assertEquals(bounceable, nonBounceable);
    }
}
