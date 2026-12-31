package dev.springton.jdbc;

import dev.springton.Currency;
import dev.springton.Invoice;
import dev.springton.InvoiceRepository;
import dev.springton.TonPaymentException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Stores invoices in the application's database. A second process start reads the same rows.
 * Open invoices created in this process are reused, so {@link Invoice#getStatus()} on a held reference follows the payment.
 * Paid and expired invoices leave the in-process map: each one keeps a QR image, and archival never deletes paid rows.
 */
public class JdbcInvoiceRepository implements InvoiceRepository {

    private static final int MAX_CACHED_INVOICES = 10_000;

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

    private static final String INDEX_NAME = "ton_invoice_order_idx";

    private static final String CREATE_ORDER_INDEX = """
            CREATE INDEX ton_invoice_order_idx ON ton_invoice (order_id)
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
    private final Clock clock;
    /** Open, unexpired invoices only. Paid and expired rows are loaded from the table on demand. */
    private final Map<String, Invoice> byMemo = new LinkedHashMap<>();

    public JdbcInvoiceRepository(DataSource dataSource) {
        this(dataSource, Clock.systemUTC());
    }

    public JdbcInvoiceRepository(DataSource dataSource, Clock clock) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.clock = clock == null ? Clock.systemUTC() : clock;
        try {
            jdbc.execute(CREATE_TABLE);
            ensureOrderIndex();
        } catch (RuntimeException e) {
            throw new TonPaymentException("Could not create the ton_invoice table", e);
        }
    }

    @Override
    public synchronized void save(Invoice invoice) {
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
        Instant now = clock.instant();
        pruneCache(now);
        if (!invoice.isPaid() && !now.isAfter(invoice.getExpiresAt())) {
            byMemo.put(invoice.getMemo(), invoice);
            enforceLimit();
        } else {
            byMemo.remove(invoice.getMemo());
        }
    }

    @Override
    public synchronized Optional<Invoice> findByMemo(String memo) {
        Instant now = clock.instant();
        pruneCache(now);
        Invoice cached = byMemo.get(memo);
        if (cached != null) {
            return Optional.of(cached);
        }
        Invoice loaded = selectByMemo(memo);
        if (loaded == null || loaded.isPaid() || now.isAfter(loaded.getExpiresAt())) {
            return Optional.ofNullable(loaded);
        }
        byMemo.put(memo, loaded);
        // markPaid from another process may have committed between the SELECT and this insert.
        // Drop the stale unpaid copy and return the row that is actually stored.
        if (paidInDatabase(memo)) {
            byMemo.remove(memo);
            return Optional.ofNullable(selectByMemo(memo));
        }
        enforceLimit();
        return Optional.of(loaded);
    }

    @Override
    public synchronized List<Invoice> findByOrderId(String orderId) {
        Instant now = clock.instant();
        pruneCache(now);
        List<Invoice> rows = jdbc.query(
                SELECT + " WHERE order_id = ? ORDER BY created_at",
                this::mapRow,
                orderId);
        List<Invoice> result = new ArrayList<>(rows.size());
        for (Invoice row : rows) {
            Invoice cached = byMemo.get(row.getMemo());
            if (cached != null && !row.isPaid()) {
                result.add(cached);
            } else if (!row.isPaid() && !now.isAfter(row.getExpiresAt())) {
                byMemo.put(row.getMemo(), row);
                result.add(row);
            } else {
                result.add(row);
            }
        }
        enforceLimit();
        return result;
    }

    @Override
    public synchronized boolean memoExists(String memo) {
        if (byMemo.containsKey(memo)) {
            return true;
        }
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM ton_invoice WHERE memo = ?", Integer.class, memo);
        return count != null && count > 0;
    }

    @Override
    public synchronized boolean markPaid(Invoice invoice, String txHash, String eventId, String senderAddress, Instant paidAt) {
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
    synchronized int cachedInvoiceCount() {
        return byMemo.size();
    }

    private void ensureOrderIndex() {
        if (orderIndexExists()) {
            return;
        }
        try {
            jdbc.execute(CREATE_ORDER_INDEX);
        } catch (RuntimeException e) {
            if (!orderIndexExists()) {
                throw e;
            }
        }
    }

    private boolean orderIndexExists() {
        Boolean exists = jdbc.execute((ConnectionCallback<Boolean>) connection -> {
            DatabaseMetaData meta = connection.getMetaData();
            String catalog = connection.getCatalog();
            String schema = connection.getSchema();
            return hasIndex(meta, catalog, schema, "ton_invoice")
                    || hasIndex(meta, catalog, schema, "TON_INVOICE");
        });
        return Boolean.TRUE.equals(exists);
    }

    private static boolean hasIndex(DatabaseMetaData meta, String catalog, String schema, String tableName) throws SQLException {
        try (ResultSet indexes = meta.getIndexInfo(catalog, schema, tableName, false, true)) {
            while (indexes.next()) {
                String name = indexes.getString("INDEX_NAME");
                if (name != null && INDEX_NAME.equalsIgnoreCase(name)) {
                    return true;
                }
            }
        }
        return false;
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

    private void pruneCache(Instant now) {
        byMemo.entrySet().removeIf(entry -> {
            Invoice invoice = entry.getValue();
            return invoice.isPaid() || now.isAfter(invoice.getExpiresAt());
        });
    }

    private void enforceLimit() {
        if (byMemo.size() <= MAX_CACHED_INVOICES) {
            return;
        }
        Iterator<Map.Entry<String, Invoice>> iterator = byMemo.entrySet().iterator();
        while (byMemo.size() > MAX_CACHED_INVOICES && iterator.hasNext()) {
            iterator.next();
            iterator.remove();
        }
    }

    @Override
    public synchronized int deleteExpiredBefore(Instant cutoff) {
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
                paidAt,
                clock);
    }
}
