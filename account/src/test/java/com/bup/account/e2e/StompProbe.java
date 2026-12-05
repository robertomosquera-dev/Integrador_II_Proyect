package com.bup.account.e2e;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

final class StompProbe implements WebSocket.Listener, AutoCloseable {
    private final LinkedBlockingQueue<String> frames = new LinkedBlockingQueue<>();
    private final CompletableFuture<Integer> closed = new CompletableFuture<>();
    private final StringBuilder pending = new StringBuilder();
    private final WebSocket socket;

    StompProbe(HttpClient client, String gateway, String path) {
        socket = client.newWebSocketBuilder().subprotocols("v12.stomp")
                .header("Origin", gateway)
                .buildAsync(URI.create(gateway.replaceFirst("^http", "ws") + path), this)
                .orTimeout(8, TimeUnit.SECONDS).join();
        assertEquals("v12.stomp", socket.getSubprotocol());
    }

    void connect(String token) throws Exception {
        send("CONNECT\naccept-version:1.2\nheart-beat:0,0\nAuthorization:Bearer " + token + "\n\n");
        await("CONNECTED");
    }

    void subscribe(String destination, String id) throws Exception {
        send("SUBSCRIBE\nid:" + id + "\nreceipt:" + id + "\ndestination:" + destination + "\n\n");
        assertTrue(await("RECEIPT").contains("receipt-id:" + id));
    }

    void observe(String product) throws Exception {
        send("SEND\ndestination:/app/admin/products/observe\nreceipt:observe\ncontent-type:application/json\n\n{\"productId\":\"" + product + "\"}");
        await("RECEIPT");
    }

    void send(String frame) {
        socket.sendText(frame + "\0", true).join();
    }

    String await(String command) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(12);
        while (System.nanoTime() < deadline) {
            String frame = frames.poll(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
            assertNotNull(frame, "Timed out waiting for STOMP " + command);
            if (frame.startsWith(command + "\n")) return frame;
            assertFalse(frame.startsWith("ERROR"), "Unexpected STOMP rejection");
        }
        throw new AssertionError("Timed out waiting for STOMP " + command);
    }

    String message() throws Exception {
        String frame = await("MESSAGE");
        return frame.substring(frame.indexOf("\n\n") + 2);
    }

    void expectQuiet() throws InterruptedException {
        assertNull(frames.poll(600, TimeUnit.MILLISECONDS), "Unexpected message on private subscription");
    }

    void expectPolicyClose() throws Exception {
        assertEquals(1008, closed.get(12, TimeUnit.SECONDS));
    }

    @Override
    public CompletionStage<?> onText(WebSocket socket, CharSequence data, boolean last) {
        pending.append(data);
        int end;
        while ((end = pending.indexOf("\0")) >= 0) {
            frames.add(pending.substring(0, end).stripLeading());
            pending.delete(0, end + 1);
        }
        if (pending.toString().isBlank()) pending.setLength(0);
        socket.request(1);
        return null;
    }

    @Override
    public CompletionStage<?> onClose(WebSocket socket, int code, String reason) {
        closed.complete(code);
        frames.add("CLOSE " + code + "\n");
        return null;
    }

    @Override
    public void onError(WebSocket socket, Throwable error) {
        closed.completeExceptionally(error);
        frames.add("CLOSE\n");
    }

    @Override
    public void close() {
        socket.abort();
    }
}
