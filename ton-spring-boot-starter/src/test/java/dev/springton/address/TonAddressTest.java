package dev.springton.address;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TonAddressTest {

    @Test
    void officialUsdtMasterRoundTrips() {
        TonAddress address = TonAddress.parse(KnownAssets.USDT_MAINNET);
        assertEquals("0:b113a994b5024a16719f69139328eb759596c38a25f59028b146fecdc3621dfe", address.toRaw());
        assertEquals(KnownAssets.USDT_MAINNET, address.toFriendly(true, false));
        TonAddress nonBounceable = TonAddress.parse(address.toFriendly(false, false));
        assertEquals(address, nonBounceable);
        assertEquals(address, TonAddress.parse(address.toRaw()));
    }

    @Test
    void testnetFlagIsPreserved() {
        TonAddress address = TonAddress.parse(KnownAssets.USDT_TESTNET);
        assertTrue(address.isTestnet());
        assertEquals(KnownAssets.USDT_TESTNET, address.toFriendly(true, true));
    }

    @Test
    void differentAccountsDoNotMatch() {
        TonAddress left = TonAddress.parse("0:" + "ab".repeat(32));
        TonAddress right = TonAddress.parse("0:" + "cd".repeat(32));
        assertNotEquals(left, right);
    }

    @Test
    void rejectsABrokenChecksum() {
        assertThrows(IllegalArgumentException.class, () -> TonAddress.parse(KnownAssets.USDT_MAINNET + "x"));
    }
}
