package dev.springton;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Bound from {@code ton.*} in {@code application.yml}.
 */
@ConfigurationProperties(prefix = "ton")
public class TonPaymentProperties {

    /**
     * Wallet that receives the money. Raw ({@code 0:...}) and user-friendly ({@code UQ...}/{@code EQ...}) forms both work.
     */
    private String merchantWallet;

    /**
     * TonAPI token from tonconsole.com. Sent as a Bearer token. Empty is allowed for low-volume experiments.
     */
    private String apiKey = "";

    /**
     * Assets createInvoice will agree to bill.
     */
    private List<Currency> acceptedAssets = new ArrayList<>(List.of(Currency.TON, Currency.USDT));

    /**
     * Which TonAPI host and which official USDT master to use.
     */
    private Network network = Network.MAINNET;

    /**
     * Replaces the default TonAPI host when set.
     */
    private String apiBaseUrl = "";

    /**
     * Official USDT jetton master. Empty uses the well-known mainnet or testnet contract.
     */
    private String usdtMaster = "";

    /**
     * How often to ask TonAPI for new account events.
     */
    private Duration pollInterval = Duration.ofSeconds(5);

    /**
     * How long a fresh invoice can be paid.
     */
    private Duration invoiceTtl = Duration.ofMinutes(30);

    /**
     * Extra time after {@link #invoiceTtl} during which a transfer is still accepted.
     * Covers the gap between the wallet broadcast and the indexed event.
     */
    private Duration expiryGrace = Duration.ofMinutes(3);

    /**
     * On startup, scan the wallet this far back so a payment made while the process was down is still matched.
     * Matters once invoices live in your own {@link InvoiceRepository}. The built-in store forgets them on restart.
     */
    private Duration startupLookback = Duration.ofHours(24);

    /**
     * How far a chain timestamp may sit before the invoice was created. Absorbs clock skew.
     */
    private Duration clockSkew = Duration.ofMinutes(2);

    /**
     * When true, a transfer larger than the invoice settles it. The invoice amount is still the minimum.
     */
    private boolean acceptOverpayment = false;

    /**
     * Turn the background listener off in tests or in a process that only creates invoices.
     */
    private boolean listenerEnabled = true;

    /**
     * {@link ListenerMode#POLL} by default, every {@link #pollInterval}.
     * {@link ListenerMode#WEBSOCKET} wakes the same check as soon as TonAPI sees a transfer and still polls.
     */
    private ListenerMode listener = ListenerMode.POLL;

    /**
     * {@code auto} uses JDBC when the application has a DataSource, and memory otherwise.
     * {@code memory} forgets invoices on restart. {@code jdbc} requires a DataSource.
     */
    private String repository = "auto";

    /**
     * Unpaid invoices older than this many days are eligible for deletion by the archival job.
     * Set to 0 to disable automatic archival.
     */
    private int invoiceRetentionDays = 90;

    public String getMerchantWallet() {
        return merchantWallet;
    }

    public void setMerchantWallet(String merchantWallet) {
        this.merchantWallet = merchantWallet;
    }

    public String getApiKey() {
        return apiKey;
    }

    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
    }

    public List<Currency> getAcceptedAssets() {
        return acceptedAssets;
    }

    public void setAcceptedAssets(List<Currency> acceptedAssets) {
        this.acceptedAssets = acceptedAssets;
    }

    public Network getNetwork() {
        return network;
    }

    public void setNetwork(Network network) {
        this.network = network;
    }

    public String getApiBaseUrl() {
        return apiBaseUrl;
    }

    public void setApiBaseUrl(String apiBaseUrl) {
        this.apiBaseUrl = apiBaseUrl;
    }

    public String getUsdtMaster() {
        return usdtMaster;
    }

    public void setUsdtMaster(String usdtMaster) {
        this.usdtMaster = usdtMaster;
    }

    public Duration getPollInterval() {
        return pollInterval;
    }

    public void setPollInterval(Duration pollInterval) {
        this.pollInterval = pollInterval;
    }

    public Duration getInvoiceTtl() {
        return invoiceTtl;
    }

    public void setInvoiceTtl(Duration invoiceTtl) {
        this.invoiceTtl = invoiceTtl;
    }

    public Duration getExpiryGrace() {
        return expiryGrace;
    }

    public void setExpiryGrace(Duration expiryGrace) {
        this.expiryGrace = expiryGrace;
    }

    public Duration getStartupLookback() {
        return startupLookback;
    }

    public void setStartupLookback(Duration startupLookback) {
        this.startupLookback = startupLookback;
    }

    public Duration getClockSkew() {
        return clockSkew;
    }

    public void setClockSkew(Duration clockSkew) {
        this.clockSkew = clockSkew;
    }

    public boolean isAcceptOverpayment() {
        return acceptOverpayment;
    }

    public void setAcceptOverpayment(boolean acceptOverpayment) {
        this.acceptOverpayment = acceptOverpayment;
    }

    public boolean isListenerEnabled() {
        return listenerEnabled;
    }

    public void setListenerEnabled(boolean listenerEnabled) {
        this.listenerEnabled = listenerEnabled;
    }

    public ListenerMode getListener() {
        return listener;
    }

    public void setListener(ListenerMode listener) {
        this.listener = listener;
    }

    public String getRepository() {
        return repository;
    }

    public void setRepository(String repository) {
        this.repository = repository;
    }

    public String resolvedApiBaseUrl() {
        if (apiBaseUrl != null && !apiBaseUrl.isBlank()) {
            return stripTrailingSlash(apiBaseUrl.trim());
        }
        return network == Network.TESTNET ? "https://testnet.tonapi.io" : "https://tonapi.io";
    }

    public Duration resolvedPollInterval() {
        if (pollInterval == null || pollInterval.toMillis() < 1000) {
            return Duration.ofSeconds(1);
        }
        return pollInterval;
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    public int getInvoiceRetentionDays() {
        return invoiceRetentionDays;
    }

    public void setInvoiceRetentionDays(int invoiceRetentionDays) {
        this.invoiceRetentionDays = invoiceRetentionDays;
    }
}
