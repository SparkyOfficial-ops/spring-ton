package dev.springton;

import dev.springton.address.TonAddress;

import java.math.BigInteger;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

final class PaymentLinks {

    private final TonAddress merchant;
    private final TonAddress usdtMaster;
    private final boolean testnet;

    PaymentLinks(TonAddress merchant, TonAddress usdtMaster, boolean testnet) {
        this.merchant = merchant;
        this.usdtMaster = usdtMaster;
        this.testnet = testnet;
    }

    String tonLink(Currency currency, BigInteger amountUnits, String memo) {
        return "ton://transfer/" + merchant.toFriendly(false, testnet) + "?" + query(currency, amountUnits, memo);
    }

    String tonkeeperLink(Currency currency, BigInteger amountUnits, String memo) {
        return "https://app.tonkeeper.com/transfer/" + merchant.toFriendly(false, testnet) + "?" + query(currency, amountUnits, memo);
    }

    private String query(Currency currency, BigInteger amountUnits, String memo) {
        StringBuilder query = new StringBuilder();
        if (currency == Currency.USDT) {
            query.append("jetton=").append(encode(usdtMaster.toFriendly(true, testnet))).append('&');
        }
        query.append("amount=").append(amountUnits.toString());
        query.append("&text=").append(encode(memo));
        return query.toString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }
}
