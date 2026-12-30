package dev.springton.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Subscribes to account transactions on {@code wss://<tonapi>/v2/websocket}.
 * A pushed transaction is only a wake-up: the caller re-reads the account events and applies the same checks as polling.
 */
public final class TonApiWebSocket implements WebSocket.Listener {

    private static final Logger log = LoggerFactory.getLogger(TonApiWebSocket.class);

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(10))
            .build();
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final String url;
    private final String apiKey;
    private final Runnable onTransaction;
    private final ScheduledExecutorService reconnects = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "ton-payment-websocket");
        thread.setDaemon(true);
        return thread;
    });

    private final AtomicBoolean running = new AtomicBoolean();
    private final StringBuilder partial = new StringBuilder();
    private volatile WebSocket socket;
    private volatile String accountRaw;
    private int backoffSeconds = 1;

    public TonApiWebSocket(String apiBaseUrl, String apiKey, Runnable onTransaction) {
        this.url = toWebSocketUrl(apiBaseUrl);
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.onTransaction = onTransaction;
    }

    public void start(String accountRaw) {
        this.accountRaw = accountRaw;
        if (!running.compareAndSet(false, true)) {
            return;
        }
        connect();
    }

    public void stop() {
        running.set(false);
        WebSocket current = socket;
        socket = null;
        if (current != null) {
            current.sendClose(WebSocket.NORMAL_CLOSURE, "bye");
        }
        reconnects.shutdownNow();
    }

    @Override
    public void onOpen(WebSocket webSocket) {
        // A dropped socket can close after the first fragment of a long frame (last == false).
        // That fragment must not be prefixed onto the next connection's JSON.
        synchronized (partial) {
            partial.setLength(0);
        }
        socket = webSocket;
        backoffSeconds = 1;
        webSocket.request(1);
        String subscribe = "{\"id\":1,\"jsonrpc\":\"2.0\",\"method\":\"subscribe_account\",\"params\":[\"" + accountRaw + "\"]}";
        webSocket.sendText(subscribe, true);
        log.info("Subscribed to TON account transactions");
    }

    @Override
    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
        String message = null;
        synchronized (partial) {
            partial.append(data);
            if (last) {
                message = partial.toString();
                partial.setLength(0);
            }
        }
        if (message != null && isTransaction(message)) {
            onTransaction.run();
        }
        webSocket.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
        synchronized (partial) {
            partial.setLength(0);
        }
        socket = null;
        scheduleReconnect();
        return null;
    }

    @Override
    public void onError(WebSocket webSocket, Throwable error) {
        log.warn("TON websocket error: {}", error.toString());
        synchronized (partial) {
            partial.setLength(0);
        }
        socket = null;
        scheduleReconnect();
    }

    private void connect() {
        if (!running.get()) {
            return;
        }
        var builder = httpClient.newWebSocketBuilder().connectTimeout(Duration.ofSeconds(10));
        if (!apiKey.isBlank()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
        builder.buildAsync(URI.create(url), this).whenComplete((webSocket, error) -> {
            if (error != null && running.get()) {
                log.warn("TON websocket connect failed: {}", error.toString());
                scheduleReconnect();
            }
        });
    }

    private void scheduleReconnect() {
        if (!running.get()) {
            return;
        }
        int delay = backoffSeconds;
        backoffSeconds = Math.min(backoffSeconds * 2, 30);
        reconnects.schedule(this::connect, delay, TimeUnit.SECONDS);
    }

    private boolean isTransaction(String message) {
        try {
            JsonNode node = objectMapper.readTree(message);
            return node.hasNonNull("method");
        } catch (Exception e) {
            log.debug("Ignored a websocket frame that is not JSON", e);
            return false;
        }
    }

    static String toWebSocketUrl(String apiBaseUrl) {
        String base = apiBaseUrl.endsWith("/") ? apiBaseUrl.substring(0, apiBaseUrl.length() - 1) : apiBaseUrl;
        if (base.startsWith("https://")) {
            return "wss://" + base.substring("https://".length()) + "/v2/websocket";
        }
        if (base.startsWith("http://")) {
            return "ws://" + base.substring("http://".length()) + "/v2/websocket";
        }
        return base + "/v2/websocket";
    }
}
