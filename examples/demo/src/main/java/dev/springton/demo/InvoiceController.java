package dev.springton.demo;

import dev.springton.Currency;
import dev.springton.Invoice;
import dev.springton.TonPaymentException;
import dev.springton.TonPaymentService;
import dev.springton.TonPaymentSuccessEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Map;

@RestController
class InvoiceController {

    private final TonPaymentService payments;

    InvoiceController(TonPaymentService payments) {
        this.payments = payments;
    }

    @PostMapping("/api/orders/{orderId}/invoices")
    InvoiceView create(@PathVariable String orderId, @RequestBody CreateInvoice request) {
        Invoice invoice = payments.createInvoice(request.amount(), request.currency(), orderId);
        return InvoiceView.from(invoice);
    }

    /**
     * Turns a rejected bill into a conflict the page can show, instead of a stack trace.
     */
    @ExceptionHandler(TonPaymentException.class)
    ResponseEntity<Map<String, String>> rejected(TonPaymentException exception) {
        String message = exception.getMessage() == null ? "" : exception.getMessage();
        String text = message.contains("already paid")
                ? "Этот заказ уже оплачен."
                : message.contains("different amount")
                ? "У этого заказа уже есть открытый счёт на другую сумму."
                : message;
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("message", text));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    ResponseEntity<Map<String, String>> badRequest(IllegalArgumentException exception) {
        String message = exception.getMessage() == null ? "Invalid request" : exception.getMessage();
        return ResponseEntity.badRequest().body(Map.of("message", message));
    }

    @GetMapping("/api/orders/{orderId}")
    InvoiceView find(@PathVariable String orderId) {
        return payments.findByOrderId(orderId)
                .map(InvoiceView::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
    }

    record CreateInvoice(BigDecimal amount, Currency currency) {
    }

    record InvoiceView(String orderId,
                       String amount,
                       String currency,
                       String memo,
                       String status,
                       String paymentLink,
                       String tonkeeperLink,
                       String qrDataUri) {

        static InvoiceView from(Invoice invoice) {
            return new InvoiceView(
                    invoice.getOrderId(),
                    invoice.getAmount().toPlainString(),
                    invoice.getCurrency().name(),
                    invoice.getMemo(),
                    invoice.getStatus().name(),
                    invoice.getPaymentLink(),
                    invoice.getTonkeeperLink(),
                    invoice.getQrDataUri());
        }
    }
}

@Component
class PaymentLog {

    private static final Logger log = LoggerFactory.getLogger(PaymentLog.class);

    @EventListener
    public void onPayment(TonPaymentSuccessEvent event) {
        log.info("Order {} is paid, tx {}", event.getOrderId(), event.getTxHash());
    }
}
