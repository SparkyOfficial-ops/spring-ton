package dev.springton.api;

import org.junit.jupiter.api.Test;

import java.net.http.WebSocket;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;

class TonApiWebSocketReconnectTest {

    @Test
    void onOpenDropsAPartialFrameFromThePreviousConnection() {
        AtomicInteger wakes = new AtomicInteger();
        TonApiWebSocket socket = new TonApiWebSocket("https://tonapi.io", "", wakes::incrementAndGet);
        WebSocket webSocket = mock(WebSocket.class);
        try {
            socket.onText(webSocket, "{\"method\":\"account_tx", false);
            socket.onOpen(webSocket);
            socket.onText(webSocket, "{\"method\":\"account_transaction\"}", true);
            assertEquals(1, wakes.get());
        } finally {
            socket.stop();
        }
    }

    @Test
    void fragmentedMessageStillAssembles() {
        AtomicInteger wakes = new AtomicInteger();
        TonApiWebSocket socket = new TonApiWebSocket("https://tonapi.io", "", wakes::incrementAndGet);
        WebSocket webSocket = mock(WebSocket.class);
        try {
            socket.onText(webSocket, "{\"method\":", false);
            socket.onText(webSocket, "\"account_transaction\"}", true);
            assertEquals(1, wakes.get());
        } finally {
            socket.stop();
        }
    }
}
