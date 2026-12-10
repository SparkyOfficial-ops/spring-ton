package dev.springton.monitor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies that rawEventCount counts all events in the response regardless of
 * whether they are TonTransfer / JettonTransfer actions.
 */
class BackfillEventCountTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void countsAllEventsNotJustPayments() {
        ObjectNode body = mapper.createObjectNode();
        // Three events: two have unknown action types, one has TonTransfer.
        ArrayNode events = body.putArray("events");
        events.addObject().putArray("actions").addObject().put("type", "ContractDeploy");
        events.addObject().putArray("actions").addObject().put("type", "NftItemTransfer");
        events.addObject().putArray("actions").addObject().put("type", "TonTransfer");

        assertEquals(3, TonPaymentMonitor.rawEventCount(body));
    }

    @Test
    void returnsZeroForEmptyEvents() {
        ObjectNode body = mapper.createObjectNode();
        body.putArray("events");
        assertEquals(0, TonPaymentMonitor.rawEventCount(body));
    }

    @Test
    void returnsZeroForNullBody() {
        assertEquals(0, TonPaymentMonitor.rawEventCount(null));
    }

    @Test
    void returnsZeroWhenEventsFieldMissing() {
        assertEquals(0, TonPaymentMonitor.rawEventCount(mapper.createObjectNode()));
    }

    @Test
    void oldestCursorComesFromRawEventsWhenNoneArePayments() {
        ObjectNode body = mapper.createObjectNode();
        ArrayNode events = body.putArray("events");
        ObjectNode nft = events.addObject();
        nft.put("timestamp", 1_700_000_100L);
        nft.put("lt", 90L);
        nft.putArray("actions").addObject().put("type", "NftItemTransfer");
        ObjectNode deploy = events.addObject();
        deploy.put("timestamp", 1_700_000_000L);
        deploy.put("lt", 80L);
        deploy.putArray("actions").addObject().put("type", "ContractDeploy");

        assertTrue(EventParser.parse(body).isEmpty());
        assertEquals(1_700_000_000L, TonPaymentMonitor.oldestTimestamp(body));
        assertEquals(80L, TonPaymentMonitor.oldestLogicalTime(body));
    }

    @Test
    void missingCursorFieldsStayUnset() {
        ObjectNode body = mapper.createObjectNode();
        body.putArray("events").addObject().putArray("actions").addObject().put("type", "NftItemTransfer");
        assertEquals(Long.MAX_VALUE, TonPaymentMonitor.oldestTimestamp(body));
        assertEquals(Long.MAX_VALUE, TonPaymentMonitor.oldestLogicalTime(body));
    }
}
