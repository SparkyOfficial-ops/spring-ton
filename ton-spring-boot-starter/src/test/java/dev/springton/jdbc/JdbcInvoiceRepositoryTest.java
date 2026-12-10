package dev.springton.jdbc;

import dev.springton.Currency;
import dev.springton.DefaultTonPaymentService;
import dev.springton.Invoice;
import dev.springton.InvoiceStatus;
import dev.springton.Network;
import dev.springton.TonPaymentProperties;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabase;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JdbcInvoiceRepositoryTest {

    @Test
    void aRestartReadsTheSameInvoiceAndItsPayment() {
        EmbeddedDatabase database = new EmbeddedDatabaseBuilder()
                .generateUniqueName(true)
                .setType(EmbeddedDatabaseType.H2)
                .build();
        try {
            TonPaymentProperties properties = new TonPaymentProperties();
            properties.setMerchantWallet("0:" + "ab".repeat(32));
            properties.setNetwork(Network.MAINNET);
            JdbcInvoiceRepository first = new JdbcInvoiceRepository(database);
            DefaultTonPaymentService service = new DefaultTonPaymentService(properties, first, Clock.systemUTC());
            Invoice created = service.createInvoice(new BigDecimal("15"), Currency.USDT, "order_777");
            assertSame(created, first.findByMemo(created.getMemo()).orElseThrow());
            assertEquals(1, first.cachedInvoiceCount());
            assertTrue(first.markPaid(created, "tx-1", "evt-1", "0:" + "11".repeat(32), Instant.parse("2026-11-05T12:00:00Z")));
            assertEquals(InvoiceStatus.PAID, created.getStatus());
            assertEquals(0, first.cachedInvoiceCount());
            Invoice reread = first.findByMemo(created.getMemo()).orElseThrow();
            assertEquals(InvoiceStatus.PAID, reread.getStatus());
            assertEquals(0, first.cachedInvoiceCount());
            assertFalse(first.markPaid(created, "tx-2", "evt-2", "0:" + "22".repeat(32), Instant.parse("2026-11-05T12:05:00Z")));

            JdbcInvoiceRepository restarted = new JdbcInvoiceRepository(database);
            Invoice loaded = restarted.findByMemo(created.getMemo()).orElseThrow();
            assertEquals(InvoiceStatus.PAID, loaded.getStatus());
            assertEquals("order_777", loaded.getOrderId());
            assertEquals(created.getPaymentLink(), loaded.getPaymentLink());
            assertEquals("tx-1", loaded.getTxHash());
            assertTrue(loaded.getQrPng().length > 8);
            assertEquals(loaded.getId(), restarted.findByOrderId("order_777").get(0).getId());
        } finally {
            database.shutdown();
        }
    }
}
