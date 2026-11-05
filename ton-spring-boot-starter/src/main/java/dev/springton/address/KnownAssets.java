package dev.springton.address;

import dev.springton.Network;

/**
 * Official jetton masters. Identity is the address. A token named USDT at any other address is a different asset.
 */
public final class KnownAssets {

    public static final String USDT_MAINNET = "EQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id_sDs";
    public static final String USDT_TESTNET = "kQD0GKBM8ZbryVk2aESmzfU6b9b_8era_IkvBSELujFZPsyy";

    private KnownAssets() {
    }

    public static TonAddress usdtMaster(Network network, String override) {
        if (override != null && !override.isBlank()) {
            return TonAddress.parse(override);
        }
        return TonAddress.parse(network == Network.TESTNET ? USDT_TESTNET : USDT_MAINNET);
    }
}
