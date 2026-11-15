package dev.springton.demo;

import dev.springton.Currency;
import dev.springton.Invoice;
import dev.springton.InvoiceStatus;
import dev.springton.TonPaymentException;
import dev.springton.TonPaymentService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Instant;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(InvoiceController.class)
class InvoiceControllerTest {

    @Autowired
    MockMvc mvc;

    @Autowired
    TonPaymentService payments;

    @TestConfiguration
    static class Cfg {
        @Bean
        TonPaymentService tonPaymentService() {
            return mock(TonPaymentService.class);
        }
    }

    @Test
    void postCreatesInvoiceAndReturnsView() throws Exception {
        Invoice invoice = stubInvoice("order_1");
        when(payments.createInvoice(eq(new BigDecimal("15.00")), eq(Currency.USDT), eq("order_1")))
                .thenReturn(invoice);

        mvc.perform(post("/api/orders/order_1/invoices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":\"15.00\",\"currency\":\"USDT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value("order_1"))
                .andExpect(jsonPath("$.currency").value("USDT"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.memo").isNotEmpty())
                .andExpect(jsonPath("$.paymentLink").isNotEmpty());
    }

    @Test
    void postWithTonCurrencyWorks() throws Exception {
        Invoice invoice = stubInvoiceTon("order_ton");
        when(payments.createInvoice(eq(new BigDecimal("1.5")), eq(Currency.TON), eq("order_ton")))
                .thenReturn(invoice);

        mvc.perform(post("/api/orders/order_ton/invoices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":\"1.5\",\"currency\":\"TON\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.currency").value("TON"));
    }

    @Test
    void getReturnsLatestInvoiceForOrder() throws Exception {
        Invoice invoice = stubInvoice("order_get");
        when(payments.findByOrderId("order_get")).thenReturn(Optional.of(invoice));

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/orders/order_get"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.orderId").value("order_get"))
                .andExpect(jsonPath("$.status").value("PENDING"));
    }

    @Test
    void getMissingOrderReturns404() throws Exception {
        when(payments.findByOrderId("missing")).thenReturn(Optional.empty());

        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/api/orders/missing"))
                .andExpect(status().isNotFound());
    }

    @Test
    void postAlreadyPaidOrderReturns409() throws Exception {
        when(payments.createInvoice(any(), any(), eq("paid_order")))
                .thenThrow(new TonPaymentException("Order paid_order is already paid"));

        mvc.perform(post("/api/orders/paid_order/invoices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":\"10\",\"currency\":\"TON\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    @Test
    void postDifferentAmountReturns409() throws Exception {
        when(payments.createInvoice(any(), any(), eq("diff_order")))
                .thenThrow(new TonPaymentException("Order diff_order already has an open invoice for a different amount"));

        mvc.perform(post("/api/orders/diff_order/invoices")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amount\":\"99\",\"currency\":\"TON\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    // ---- helpers ----

    static Invoice stubInvoice(String orderId) {
        return new Invoice(
                "id-1", orderId,
                new BigDecimal("15.00"), new BigInteger("15000000"),
                Currency.USDT, "pay-abc",
                "ton://transfer/mock?amount=15000000&text=pay-abc",
                "https://app.tonkeeper.com/transfer/mock?amount=15000000&text=pay-abc",
                new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A},
                "data:image/png;base64,mock",
                Instant.parse("2026-11-01T10:00:00Z"),
                Instant.parse("2026-11-01T10:30:00Z"));
    }

    static Invoice stubInvoiceTon(String orderId) {
        return new Invoice(
                "id-2", orderId,
                new BigDecimal("1.5"), new BigInteger("1500000000"),
                Currency.TON, "pay-def",
                "ton://transfer/mock?amount=1500000000&text=pay-def",
                "https://app.tonkeeper.com/transfer/mock?amount=1500000000&text=pay-def",
                new byte[]{(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A},
                "data:image/png;base64,mock2",
                Instant.parse("2026-11-01T10:00:00Z"),
                Instant.parse("2026-11-01T10:30:00Z"));
    }
}
