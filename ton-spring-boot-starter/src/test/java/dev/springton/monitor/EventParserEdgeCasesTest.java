package dev.springton.monitor;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EventParserEdgeCasesTest {

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void nullBodyReturnsEmpty() {
        assertTrue(EventParser.parse(null).isEmpty());
    }

    @Test
    void emptyEventsArrayReturnsEmpty() {
        ObjectNode body = mapper.createObjectNode();
        body.putArray("events");
        assertTrue(EventParser.parse(body).isEmpty());
    }

    @Test
    void unknownActionTypeIsIgnored() {
        ObjectNode body = mapper.createObjectNode();
        ObjectNode event = body.putArray("events").addObject();
        event.put("event_id", "evt-1");
        event.put("timestamp", 1000L);
        event.put("lt", 500L);
        event.put("in_progress", false);
        event.put("is_scam", false);
        event.putArray("actions").addObject().put("type", "NftItemTransfer");

        List<IncomingPayment> payments = EventParser.parse(body);
        assertTrue(payments.isEmpty(), "NftItemTransfer should be silently ignored");
    }

    @Test
    void inProgressFlagIsPreserved() {
        ObjectNode body = mapper.createObjectNode();
        ObjectNode event = body.putArray("events").addObject();
        event.put("event_id", "evt-ip");
        event.put("timestamp", 2000L);
        event.put("lt", 600L);
        event.put("in_progress", true);
        event.put("is_scam", false);
        ObjectNode action = event.putArray("actions").addObject();
        action.put("type", "TonTransfer");
        action.put("status", "ok");
        ObjectNode body2 = action.putObject("TonTransfer");
        body2.put("amount", 1_000_000_000L);
        body2.put("comment", "pay-xyz");
        body2.putObject("sender").put("address", "0:" + "aa".repeat(32));
        body2.putObject("recipient").put("address", "0:" + "bb".repeat(32));
        action.putArray("base_transactions").add("tx-ip");

        List<IncomingPayment> payments = EventParser.parse(body);
        assertEquals(1, payments.size());
        assertTrue(payments.get(0).inProgress());
    }

    @Test
    void scamFlagIsPreserved() {
        ObjectNode body = mapper.createObjectNode();
        ObjectNode event = body.putArray("events").addObject();
        event.put("event_id", "evt-scam");
        event.put("timestamp", 3000L);
        event.put("lt", 700L);
        event.put("in_progress", false);
        event.put("is_scam", true);
        ObjectNode action = event.putArray("actions").addObject();
        action.put("type", "TonTransfer");
        action.put("status", "ok");
        ObjectNode body2 = action.putObject("TonTransfer");
        body2.put("amount", 1_000_000_000L);
        body2.put("comment", "pay-scam");
        body2.putObject("sender").put("address", "0:" + "aa".repeat(32));
        body2.putObject("recipient").put("address", "0:" + "bb".repeat(32));

        List<IncomingPayment> payments = EventParser.parse(body);
        assertEquals(1, payments.size());
        assertTrue(payments.get(0).scam());
    }

    @Test
    void malformedJettonAmountDoesNotDropTheRestOfThePage() {
        ObjectNode body = mapper.createObjectNode();
        ArrayNode events = body.putArray("events");
        ObjectNode broken = events.addObject();
        broken.put("event_id", "evt-bad");
        broken.put("timestamp", 4000L);
        broken.put("lt", 800L);
        ObjectNode jettonAction = broken.putArray("actions").addObject();
        jettonAction.put("type", "JettonTransfer");
        jettonAction.put("status", "ok");
        ObjectNode jetton = jettonAction.putObject("JettonTransfer");
        jetton.put("amount", "not-a-number");
        jetton.put("comment", "pay-bad");
        jetton.putObject("jetton").put("address", "0:" + "ee".repeat(32));

        ObjectNode valid = events.addObject();
        valid.put("event_id", "evt-ok");
        valid.put("timestamp", 4001L);
        valid.put("lt", 801L);
        ObjectNode ton = valid.putArray("actions").addObject();
        ton.put("type", "TonTransfer");
        ton.put("status", "ok");
        ObjectNode transfer = ton.putObject("TonTransfer");
        transfer.put("amount", "1000000000");
        transfer.put("comment", "pay-ok");

        List<IncomingPayment> payments = EventParser.parse(body);
        assertEquals(2, payments.size());
        assertNull(payments.get(0).amount());
        assertEquals("pay-ok", payments.get(1).comment());
        assertEquals(new java.math.BigInteger("1000000000"), payments.get(1).amount());
    }
}
