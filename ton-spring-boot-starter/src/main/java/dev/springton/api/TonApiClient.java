package dev.springton.api;

import com.fasterxml.jackson.databind.JsonNode;
import dev.springton.address.TonAddress;

import java.util.Optional;

public interface TonApiClient {

    JsonNode getEvents(String accountId, Long afterLt, Long beforeLt, String sortOrder, int limit);

    /**
     * Address of the merchant's jetton wallet, derived by calling {@code get_wallet_address} on the jetton master.
     */
    Optional<TonAddress> resolveJettonWallet(TonAddress jettonMaster, TonAddress owner);
}
