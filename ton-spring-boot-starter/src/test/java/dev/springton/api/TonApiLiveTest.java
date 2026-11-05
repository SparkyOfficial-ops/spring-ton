package dev.springton.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.springton.Network;
import dev.springton.TonPaymentProperties;
import dev.springton.address.KnownAssets;
import dev.springton.address.TonAddress;
import dev.springton.monitor.EventParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;

@EnabledIfSystemProperty(named = "ton.live", matches = "true")
class TonApiLiveTest {

    @Test
    void testnetUsdtMasterDerivesAWalletAndRecentEventsParse() {
        TonPaymentProperties properties = new TonPaymentProperties();
        properties.setNetwork(Network.TESTNET);
        RestTonApiClient client = new RestTonApiClient(properties, new ObjectMapper());
        TonAddress master = TonAddress.parse(KnownAssets.USDT_TESTNET);
        TonAddress wallet = client.resolveJettonWallet(master, TonAddress.parse("0:" + "ab".repeat(32))).orElseThrow();
        assertEquals(0, wallet.workchain());
        assertEquals(64, wallet.toRaw().substring(wallet.toRaw().indexOf(':') + 1).length());

        JsonNode events = client.getEvents(master.toRaw(), null, null, "desc", 5);
        assertFalse(events.path("events").isEmpty());
        assertNotNull(EventParser.parse(events));
    }
}
