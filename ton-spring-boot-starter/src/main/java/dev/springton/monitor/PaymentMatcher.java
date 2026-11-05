package dev.springton.monitor;

import dev.springton.Currency;
import dev.springton.Invoice;
import dev.springton.InvoiceRepository;
import dev.springton.address.TonAddress;

import java.math.BigInteger;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class PaymentMatcher {

    private PaymentMatcher() {
    }

    public record Accepted(Invoice invoice, IncomingPayment payment, boolean late) {
    }

    public record Rejected(String orderId, String memo, String txHash, String reason) {
    }

    public record Report(List<Accepted> accepted, List<Rejected> rejected) {
    }

    public static Report match(List<IncomingPayment> payments,
                                InvoiceRepository repository,
                                TonAddress merchant,
                                TonAddress usdtMaster,
                                TonAddress usdtWallet,
                                boolean acceptOverpayment,
                                Duration clockSkew,
                                Duration expiryGrace) {
        List<Accepted> accepted = new ArrayList<>();
        List<Rejected> rejected = new ArrayList<>();
        for (IncomingPayment payment : payments) {
            if (payment.inProgress() || payment.comment() == null) {
                continue;
            }
            String memo = payment.comment().trim();
            Optional<Invoice> found = repository.findByMemo(memo);
            if (found.isEmpty()) {
                continue;
            }
            Invoice invoice = found.get();
            if (invoice.isPaid()) {
                if (payment.txHash() != null && !payment.txHash().equals(invoice.getTxHash())) {
                    rejected.add(new Rejected(invoice.getOrderId(), memo, payment.txHash(), "invoice is already paid"));
                }
                continue;
            }
            String reason = rejectReason(payment, invoice, merchant, usdtMaster, usdtWallet, acceptOverpayment, clockSkew, expiryGrace);
            if (reason != null) {
                rejected.add(new Rejected(invoice.getOrderId(), memo, payment.txHash(), reason));
            } else {
                Instant paidAt = Instant.ofEpochSecond(payment.timestamp());
                accepted.add(new Accepted(invoice, payment, invoice.isLate(paidAt)));
            }
        }
        return new Report(accepted, rejected);
    }

    private static String rejectReason(IncomingPayment payment,
                                       Invoice invoice,
                                       TonAddress merchant,
                                       TonAddress usdtMaster,
                                       TonAddress usdtWallet,
                                       boolean acceptOverpayment,
                                       Duration clockSkew,
                                       Duration expiryGrace) {
        if (payment.scam()) {
            return "transfer is marked as scam";
        }
        if (!"ok".equals(payment.status())) {
            return "transfer status is " + payment.status();
        }
        if (payment.recipient() == null || !payment.recipient().equals(merchant)) {
            return "recipient is not the merchant wallet";
        }
        if (payment.amount() == null) {
            return "transfer amount is missing";
        }
        if (invoice.getCurrency() == Currency.TON) {
            if (payment.kind() != IncomingPayment.Kind.TON) {
                return "invoice expects TON";
            }
        } else if (invoice.getCurrency() == Currency.USDT) {
            if (payment.kind() != IncomingPayment.Kind.JETTON) {
                return "invoice expects USDT";
            }
            if (payment.jettonMaster() == null || !payment.jettonMaster().equals(usdtMaster)) {
                return "jetton master is not the official USDT contract";
            }
            if (payment.jettonDecimals() != null && payment.jettonDecimals() != Currency.USDT.decimals()) {
                return "jetton decimals are not " + Currency.USDT.decimals();
            }
            if (usdtWallet != null && (payment.recipientJettonWallet() == null || !payment.recipientJettonWallet().equals(usdtWallet))) {
                return "jetton wallet does not belong to the merchant";
            }
        } else {
            return "unsupported invoice currency";
        }
        if (!amountMatches(payment.amount(), invoice.getAmountUnits(), acceptOverpayment)) {
            return acceptOverpayment ? "amount is lower than the invoice" : "amount does not match the invoice";
        }
        Instant paidAt = Instant.ofEpochSecond(payment.timestamp());
        if (!invoice.acceptsPaymentAt(paidAt, clockSkew, expiryGrace)) {
            return "payment is outside the invoice window";
        }
        return null;
    }

    private static boolean amountMatches(BigInteger paid, BigInteger expected, boolean acceptOverpayment) {
        int comparison = paid.compareTo(expected);
        return comparison == 0 || (comparison > 0 && acceptOverpayment);
    }
}
