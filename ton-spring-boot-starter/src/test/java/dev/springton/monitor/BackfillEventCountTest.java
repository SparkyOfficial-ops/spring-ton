package dev.springton.monitor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
        body.putArray("events")
                .addObject().putArray("actions").addObject().put("type", "ContractDeploy");
        ((ObjectNode) body.get("events")).addObject().putArray("actions").addObject().put("type", "NftItemTransfer");
        ((ObjectNode) body.get("events")).addObject().putArray("actions").addObject().put("type", "TonTransfer");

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
}
