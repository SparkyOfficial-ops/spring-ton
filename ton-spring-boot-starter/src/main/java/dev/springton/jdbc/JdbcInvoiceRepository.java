package dev.springton.jdbc;

import dev.springton.Currency;
import dev.springton.Invoice;
import dev.springton.InvoiceRepository;
import dev.springton.TonPaymentException;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Stores invoices in the application's database. A second process start reads the same rows.
 * Open invoices created in this process are reused, so {@link Invoice#getStatus()} on a held reference follows the payment.
 * Paid invoices leave the in-process map: each one keeps a QR image, and archival never deletes paid rows.
 */
public class JdbcInvoiceRepository implements InvoiceRepository {

    private static final String CREATE_TABLE = """
            CREATE TABLE IF NOT EXISTS ton_invoice (
                id VARCHAR(36) NOT NULL PRIMARY KEY,
                order_id VARCHAR(200) NOT NULL,
                amount VARCHAR(80) NOT NULL,
                amount_units VARCHAR(80) NOT NULL,
                currency VARCHAR(16) NOT NULL,
                memo VARCHAR(64) NOT NULL UNIQUE,
                payment_link VARCHAR(2000) NOT NULL,
                tonkeeper_link VARCHAR(2000) NOT NULL,
                created_at BIGINT NOT NULL,
                expires_at BIGINT NOT NULL,
                tx_hash VARCHAR(128),
                event_id VARCHAR(128),
                sender_address VARCHAR(128),
                paid_at BIGINT
            )
            """;

    private static final String CREATE_ORDER_INDEX = """
            CREATE INDEX IF NOT EXISTS ton_invoice_order_idx ON ton_invoice (order_id)
            """;

    private static final String INSERT = """
            INSERT INTO ton_invoice (
                id, order_id, amount, amount_units, currency, memo, payment_link, tonkeeper_link,
                created_at, expires_at, tx_hash, event_id, sender_address, paid_at
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """;

    private static final String SELECT = """
            SELECT id, order_id, amount, amount_units, currency, memo, payment_link, tonkeeper_link,
                   created_at, expires_at, tx_hash, event_id, sender_address, paid_at
            FROM ton_invoice
            """;

    private final JdbcTemplate jdbc;
    /** Open invoices only. Paid rows stay in the table and are loaded from it on demand. */
    private final ConcurrentMap<String, Invoice> byMemo = new ConcurrentHashMap<>();

    public JdbcInvoiceRepository(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
        try {
            jdbc.execute(CREATE_TABLE);
            jdbc.execute(CREATE_ORDER_INDEX);
        } catch (RuntimeException e) {
            throw new TonPaymentException("Could not create the ton_invoice table", e);
        }
    }

    @Override
    public void save(Invoice invoice) {
        jdbc.update(INSERT,
                invoice.getId(),
                invoice.getOrderId(),
                invoice.getAmount().toPlainString(),
                invoice.getAmountUnits().toString(),
                invoice.getCurrency().name(),
                invoice.getMemo(),
                invoice.getPaymentLink(),
                invoice.getTonkeeperLink(),
                invoice.getCreatedAt().toEpochMilli(),
                invoice.getExpiresAt().toEpochMilli(),
                invoice.getTxHash(),
                invoice.getEventId(),
                invoice.getSenderAddress(),
                invoice.getPaidAt() == null ? null : invoice.getPaidAt().toEpochMilli());
        byMemo.put(invoice.getMemo(), invoice);
    }

    @Override
    public Optional<Invoice> findByMemo(String memo) {
        Invoice cached = byMemo.get(memo);
        if (cached != null) {
            return Optional.of(cached);
        }
        Invoice loaded = selectByMemo(memo);
        if (loaded == null || loaded.isPaid()) {
            return Optional.ofNullable(loaded);
        }
        Invoice shared = byMemo.putIfAbsent(loaded.getMemo(), loaded);
        if (shared != null) {
            return Optional.of(shared);
        }
        // markPaid may have committed between the SELECT and this insert. Drop the stale
        // unpaid copy and return the row that is actually stored.
        if (loaded.isPaid() || paidInDatabase(memo)) {
            byMemo.remove(memo, loaded);
            return Optional.ofNullable(selectByMemo(memo));
        }
        return Optional.of(loaded);
    }

    @Override
    public List<Invoice> findByOrderId(String orderId) {
        List<String> memos = jdbc.query(
                "SELECT memo FROM ton_invoice WHERE order_id = ? ORDER BY created_at",
                (rs, row) -> rs.getString(1),
                orderId);
        return memos.stream().map(this::findByMemo).flatMap(Optional::stream).toList();
    }

    @Override
    public boolean memoExists(String memo) {
        if (byMemo.containsKey(memo)) {
            return true;
        }
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM ton_invoice WHERE memo = ?", Integer.class, memo);
        return count != null && count > 0;
    }

    @Override
    public boolean markPaid(Invoice invoice, String txHash, String eventId, String senderAddress, Instant paidAt) {
        int updated = jdbc.update("""
                UPDATE ton_invoice
                SET tx_hash = ?, event_id = ?, sender_address = ?, paid_at = ?
                WHERE id = ? AND paid_at IS NULL
                """, txHash, eventId, senderAddress, paidAt.toEpochMilli(), invoice.getId());
        if (updated != 1) {
            return false;
        }
        Invoice cached = byMemo.remove(invoice.getMemo());
        boolean settled = false;
        if (cached != null) {
            settled = cached.markPaid(txHash, eventId, senderAddress, paidAt);
        }
        if (cached != invoice) {
            settled = invoice.markPaid(txHash, eventId, senderAddress, paidAt) || settled;
        }
        return settled;
    }

    /** Visible to tests. Counts open invoices kept in this process, not rows in the table. */
    int cachedInvoiceCount() {
        return byMemo.size();
    }

    private Invoice selectByMemo(String memo) {
        List<Invoice> rows = jdbc.query(SELECT + " WHERE memo = ?", this::mapRow, memo);
        return rows.isEmpty() ? null : rows.get(0);
    }

    private boolean paidInDatabase(String memo) {
        Integer count = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ton_invoice WHERE memo = ? AND paid_at IS NOT NULL",
                Integer.class,
                memo);
        return count != null && count > 0;
    }

    @Override
    public int deleteExpiredBefore(Instant cutoff) {
        // Collect the memos of rows we are about to remove so the in-process cache stays consistent.
        List<String> memos = jdbc.query(
                "SELECT memo FROM ton_invoice WHERE paid_at IS NULL AND expires_at < ?",
                (rs, row) -> rs.getString(1),
                cutoff.toEpochMilli());
        if (memos.isEmpty()) {
            return 0;
        }
        int deleted = jdbc.update(
                "DELETE FROM ton_invoice WHERE paid_at IS NULL AND expires_at < ?",
                cutoff.toEpochMilli());
        memos.forEach(byMemo::remove);
        return deleted;
    }

    private Invoice mapRow(ResultSet rs, int row) throws SQLException {
        long paidMillis = rs.getLong("paid_at");
        Instant paidAt = rs.wasNull() ? null : Instant.ofEpochMilli(paidMillis);
        return Invoice.restore(
                rs.getString("id"),
                rs.getString("order_id"),
                new BigDecimal(rs.getString("amount")),
                new BigInteger(rs.getString("amount_units")),
                Currency.valueOf(rs.getString("currency")),
                rs.getString("memo"),
                rs.getString("payment_link"),
                rs.getString("tonkeeper_link"),
                Instant.ofEpochMilli(rs.getLong("created_at")),
                Instant.ofEpochMilli(rs.getLong("expires_at")),
                rs.getString("tx_hash"),
                rs.getString("event_id"),
                rs.getString("sender_address"),
                paidAt);
    }
}
