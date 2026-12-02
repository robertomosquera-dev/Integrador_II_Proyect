package com.bup.account.e2e;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

/** Forwards bytes unchanged and records only HTTP request-line and framing headers. */
final class RequestHeaderCaptureProxy implements AutoCloseable {
    private final ServerSocket listener;
    private final int targetPort;
    private final CountDownLatch registrationSeen = new CountDownLatch(1);
    private final AtomicReference<Map<String, String>> registrationHeaders = new AtomicReference<>();
    private volatile boolean closed;

    RequestHeaderCaptureProxy(int targetPort) throws IOException {
        this.targetPort = targetPort;
        listener = new ServerSocket(0, 16, java.net.InetAddress.getLoopbackAddress());
        Thread.ofVirtual().start(this::acceptConnections);
    }

    String baseUrl() {
        return "http://127.0.0.1:" + listener.getLocalPort();
    }

    Map<String, String> awaitRegistrationHeaders() throws InterruptedException {
        if (!registrationSeen.await(30, TimeUnit.SECONDS)) {
            throw new AssertionError("Gateway did not send a registration request to the real Uvicorn process");
        }
        return registrationHeaders.get();
    }

    private void acceptConnections() {
        while (!closed) {
            try {
                Socket client = listener.accept();
                Thread.ofVirtual().start(() -> relay(client));
            } catch (IOException exception) {
                if (!closed) throw new IllegalStateException("Header capture proxy failed", exception);
            }
        }
    }

    private void relay(Socket client) {
        try (client; Socket upstream = new Socket(java.net.InetAddress.getLoopbackAddress(), targetPort)) {
            upstream.setSoTimeout(30_000);
            client.setSoTimeout(30_000);
            byte[] header = readHeader(client);
            Map<String, String> safeHeaders = safeHeaders(header);
            if (new String(header, StandardCharsets.ISO_8859_1).startsWith("POST /auth/register/user ")) {
                registrationHeaders.compareAndSet(null, safeHeaders);
                registrationSeen.countDown();
            }
            upstream.getOutputStream().write(header);
            upstream.getOutputStream().flush();
            Thread toUpstream = Thread.ofVirtual().start(() -> copy(client, upstream));
            Thread toClient = Thread.ofVirtual().start(() -> copy(upstream, client));
            toUpstream.join();
            toClient.join();
        } catch (Exception ignored) {
            // The client/upstream closes after the response; request bodies and exceptions are never logged.
        }
    }

    private static byte[] readHeader(Socket socket) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(1024);
        int matched = 0;
        int value;
        while ((value = socket.getInputStream().read()) != -1) {
            bytes.write(value);
            matched = switch (matched) {
                case 0 -> value == '\r' ? 1 : 0;
                case 1 -> value == '\n' ? 2 : value == '\r' ? 1 : 0;
                case 2 -> value == '\r' ? 3 : 0;
                case 3 -> value == '\n' ? 4 : 0;
                default -> matched;
            };
            if (matched == 4) return bytes.toByteArray();
            if (bytes.size() > 65_536) throw new IOException("HTTP request headers exceed capture limit");
        }
        throw new IOException("Client closed before completing HTTP headers");
    }

    private static Map<String, String> safeHeaders(byte[] header) {
        String[] lines = new String(header, StandardCharsets.ISO_8859_1).split("\\r\\n");
        Map<String, String> safe = new LinkedHashMap<>();
        safe.put("request-line", lines[0]);
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String name = line.substring(0, colon).trim().toLowerCase(java.util.Locale.ROOT);
            if (name.equals("content-type") || name.equals("content-length") || name.equals("transfer-encoding")
                    || name.equals("host") || name.equals("connection") || name.equals("expect")
                    || name.equals("upgrade") || name.equals("http2-settings")) {
                safe.put(name, line.substring(colon + 1).trim());
            }
        }
        return Map.copyOf(safe);
    }

    private static void copy(Socket source, Socket destination) {
        try {
            source.getInputStream().transferTo(destination.getOutputStream());
            destination.shutdownOutput();
        } catch (IOException ignored) { }
    }

    @Override
    public void close() throws IOException {
        closed = true;
        listener.close();
    }
}
