package dev.springton;

import java.math.BigDecimal;
import java.util.Optional;

public interface TonPaymentService {

    /**
     * Creates a bill for {@code orderId}. Calling it again while that bill is still payable returns the same invoice.
     */
    Invoice createInvoice(BigDecimal amount, Currency currency, String orderId);

    Optional<Invoice> findByOrderId(String orderId);
}
