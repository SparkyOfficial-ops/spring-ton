package dev.springton.monitor;

import dev.springton.address.TonAddress;

import java.math.BigInteger;

public record IncomingPayment(
        String eventId,
        String txHash,
        long logicalTime,
        long timestamp,
        boolean inProgress,
        boolean scam,
        String status,
        Kind kind,
        BigInteger amount,
        String comment,
        TonAddress sender,
        TonAddress recipient,
        TonAddress jettonMaster,
        TonAddress recipientJettonWallet,
        Integer jettonDecimals
) {
    public enum Kind {
        TON,
        JETTON
    }
}
