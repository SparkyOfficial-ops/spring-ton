package dev.springton.monitor;

import com.fasterxml.jackson.databind.JsonNode;
import dev.springton.address.TonAddress;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

public final class EventParser {

    private static final Logger log = LoggerFactory.getLogger(EventParser.class);

    private EventParser() {
    }

    public static List<IncomingPayment> parse(JsonNode body) {
        if (body == null) {
            return List.of();
        }
        JsonNode events = body.get("events");
        if (events == null || !events.isArray()) {
            return List.of();
        }
        List<IncomingPayment> payments = new ArrayList<>();
        for (JsonNode event : events) {
            long timestamp = event.path("timestamp").asLong(0);
            long logicalTime = event.path("lt").asLong(0);
            boolean inProgress = event.path("in_progress").asBoolean(false);
            boolean scam = event.path("is_scam").asBoolean(false);
            String eventId = text(event, "event_id");
            JsonNode actions = event.get("actions");
            if (actions == null || !actions.isArray()) {
                continue;
            }
            for (JsonNode action : actions) {
                IncomingPayment payment = action(eventId, logicalTime, timestamp, inProgress, scam, action);
                if (payment != null) {
                    payments.add(payment);
                }
            }
        }
        return payments;
    }

    private static IncomingPayment action(String eventId, long logicalTime, long timestamp, boolean inProgress, boolean scam, JsonNode action) {
        String type = text(action, "type");
        if (type == null) {
            return null;
        }
        JsonNode body = action.get(type);
        if (body == null || body.isNull()) {
            body = action;
        }
        String txHash = firstTransaction(action);
        String status = text(action, "status");
        return switch (type) {
            case "TonTransfer" -> new IncomingPayment(
                    eventId,
                    txHash,
                    logicalTime,
                    timestamp,
                    inProgress,
                    scam,
                    status,
                    IncomingPayment.Kind.TON,
                    integer(body.get("amount")),
                    text(body, "comment"),
                    address(body.get("sender")),
                    address(body.get("recipient")),
                    null,
                    null,
                    null);
            case "JettonTransfer" -> jetton(eventId, txHash, logicalTime, timestamp, inProgress, scam, status, body, integer(body.get("amount")));
            case "FlawedJettonTransfer" -> jetton(eventId, txHash, logicalTime, timestamp, inProgress, scam, status, body, integer(body.get("received_amount")));
            default -> null;
        };
    }

    private static IncomingPayment jetton(String eventId,
                                          String txHash,
                                          long logicalTime,
                                          long timestamp,
                                          boolean inProgress,
                                          boolean scam,
                                          String status,
                                          JsonNode body,
                                          BigInteger amount) {
        JsonNode jetton = body.get("jetton");
        Integer decimals = null;
        if (jetton != null && jetton.has("decimals") && jetton.get("decimals").canConvertToInt()) {
            decimals = jetton.get("decimals").asInt();
        }
        return new IncomingPayment(
                eventId,
                txHash,
                logicalTime,
                timestamp,
                inProgress,
                scam,
                status,
                IncomingPayment.Kind.JETTON,
                amount,
                text(body, "comment"),
                address(body.get("sender")),
                address(body.get("recipient")),
                address(jetton == null ? null : jetton.get("address")),
                address(body.get("recipients_wallet")),
                decimals);
    }

    private static String firstTransaction(JsonNode action) {
        JsonNode transactions = action.get("base_transactions");
        if (transactions != null && transactions.isArray() && !transactions.isEmpty() && transactions.get(0).isTextual()) {
            return transactions.get(0).asText();
        }
        return null;
    }

    /**
     * Parses a base-unit amount. A malformed field becomes {@code null} so one bad action
     * does not abort the rest of the events page.
     */
    private static BigInteger integer(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        try {
            if (node.isTextual()) {
                String text = node.asText().trim();
                return text.isEmpty() ? null : new BigInteger(text);
            }
            if (node.isNumber()) {
                return node.bigIntegerValue();
            }
        } catch (NumberFormatException | ArithmeticException e) {
            log.debug("Ignoring a malformed base-unit amount", e);
            return null;
        }
        return null;
    }

    private static TonAddress address(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        String value = node.isTextual() ? node.asText() : text(node, "address");
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return TonAddress.parse(value);
        } catch (RuntimeException e) {
            log.debug("Ignoring an invalid TON address: {}", value, e);
            return null;
        }
    }

    private static String text(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        String text = value.asText();
        return text == null || text.isBlank() ? null : text;
    }
}
