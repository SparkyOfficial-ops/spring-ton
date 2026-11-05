package dev.springton.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import dev.springton.TonPaymentProperties;
import dev.springton.address.TonAddress;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RestTonApiClientTest {

    @Test
    void readsTheJettonWalletAndSendsTheApiKey() throws Exception {
        AtomicReference<String> authorization = new AtomicReference<>();
        AtomicReference<String> path = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/v2/blockchain/accounts/", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            path.set(exchange.getRequestURI().getRawPath() + "?" + exchange.getRequestURI().getRawQuery());
            byte[] body = """
                    {"success":true,"exit_code":0,"stack":[],"decoded":{"jetton_wallet_address":"0:e655d099d9200bbf27c20d594f2ebd21a0f854c608cd16d4c0c5e9b3f55fc2e7"}}
                    """.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            TonPaymentProperties properties = new TonPaymentProperties();
            properties.setApiBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            properties.setApiKey("secret-token");
            RestTonApiClient client = new RestTonApiClient(properties, new ObjectMapper());
            TonAddress wallet = client.resolveJettonWallet(
                    TonAddress.parse("EQCxE6mUtQJKFnGfaROTKOt1lZbDiiX1kCixRv7Nw2Id_sDs"),
                    TonAddress.parse("0:" + "ab".repeat(32))).orElseThrow();
            assertEquals("0:e655d099d9200bbf27c20d594f2ebd21a0f854c608cd16d4c0c5e9b3f55fc2e7", wallet.toRaw());
            assertEquals("Bearer secret-token", authorization.get());
            assertTrue(path.get().contains("/methods/get_wallet_address"));
            assertTrue(path.get().contains("args="));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void websocketUrlFollowsTheApiHost() {
        assertEquals("wss://tonapi.io/v2/websocket", TonApiWebSocket.toWebSocketUrl("https://tonapi.io"));
        assertEquals("wss://testnet.tonapi.io/v2/websocket", TonApiWebSocket.toWebSocketUrl("https://testnet.tonapi.io/"));
    }
}
