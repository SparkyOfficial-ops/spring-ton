package dev.springton;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class InMemoryInvoiceRepository implements InvoiceRepository {

    private final Map<String, Invoice> byMemo = new HashMap<>();
    private final Map<String, List<Invoice>> byOrderId = new HashMap<>();

    @Override
    public synchronized void save(Invoice invoice) {
        byMemo.put(invoice.getMemo(), invoice);
        byOrderId.computeIfAbsent(invoice.getOrderId(), key -> new ArrayList<>()).add(invoice);
    }

    @Override
    public synchronized Optional<Invoice> findByMemo(String memo) {
        return Optional.ofNullable(byMemo.get(memo));
    }

    @Override
    public synchronized List<Invoice> findByOrderId(String orderId) {
        return List.copyOf(byOrderId.getOrDefault(orderId, List.of()));
    }

    @Override
    public synchronized boolean memoExists(String memo) {
        return byMemo.containsKey(memo);
    }

    @Override
    public synchronized boolean markPaid(Invoice invoice, String txHash, String eventId, String senderAddress, Instant paidAt) {
        return invoice.markPaid(txHash, eventId, senderAddress, paidAt);
    }

    @Override
    public synchronized int deleteExpiredBefore(Instant cutoff) {
        List<Invoice> candidates = byMemo.values().stream()
                .filter(inv -> !inv.isPaid() && inv.getExpiresAt().isBefore(cutoff))
                .toList();
        for (Invoice inv : candidates) {
            byMemo.remove(inv.getMemo());
            List<Invoice> bucket = byOrderId.get(inv.getOrderId());
            if (bucket != null) {
                bucket.remove(inv);
                if (bucket.isEmpty()) {
                    byOrderId.remove(inv.getOrderId());
                }
            }
        }
        return candidates.size();
    }
}
