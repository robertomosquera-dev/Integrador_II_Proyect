package com.bup.account.realtime;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import org.springframework.messaging.simp.stomp.BufferingStompDecoder;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompDecoder;
import org.springframework.messaging.simp.stomp.StompEncoder;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.SubProtocolCapable;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.adapter.standard.StandardWebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.databind.ObjectMapper;

/** Private STOMP 1.2 transport. Only server-side publishers can send business messages. */
public final class PrivateStompChannel extends TextWebSocketHandler implements SubProtocolCapable {
    static final int FRAME_LIMIT = 16 * 1024;
    static final String ADMIN_MOVEMENTS = "/user/queue/admin-movements";
    static final String ADMIN_CONTROL = "/user/queue/admin-control";
    private static final CloseStatus AUTH_EXPIRED = new CloseStatus(1008, "authentication expired");

    private final Map<String, Client> sessions = new ConcurrentHashMap<>();
    private final StompEncoder encoder = new StompEncoder();
    private final JwtDecoder tokens;
    private final ObjectMapper json;
    private final String personalDestination;
    private final Predicate<UUID> observableProduct;
    private final long authTimeout;
    private final long heartbeat;

    public PrivateStompChannel(JwtDecoder tokens, ObjectMapper json, String destination,
                               Predicate<UUID> observableProduct, long authTimeout, long heartbeat) {
        this.tokens = tokens;
        this.json = json;
        this.personalDestination = destination;
        this.observableProduct = observableProduct;
        this.authTimeout = authTimeout;
        this.heartbeat = heartbeat;
        if (authTimeout <= 0 || heartbeat <= 0) throw new IllegalArgumentException("Invalid socket timing");
    }

    @Override
    public List<String> getSubProtocols() {
        return List.of("v12.stomp");
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) throws IOException {
        if (!"v12.stomp".equals(session.getAcceptedProtocol())) {
            session.close(CloseStatus.PROTOCOL_ERROR);
            return;
        }
        session.setTextMessageSizeLimit(FRAME_LIMIT);
        session.setBinaryMessageSizeLimit(FRAME_LIMIT);
        if (session instanceof StandardWebSocketSession standard) {
            var transport = standard.getNativeSession(jakarta.websocket.Session.class);
            if (transport != null) transport.getUserProperties().put("org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT", 5000L);
        }
        sessions.put(session.getId(), new Client(session, System.currentTimeMillis() + authTimeout));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage text) {
        Client client = sessions.get(session.getId());
        if (client == null) return;
        synchronized (client) {
            if (!live(client)) return;
            try {
                client.lastReceived = System.currentTimeMillis();
                for (var message : client.decoder.decode(ByteBuffer.wrap(text.asBytes()))) {
                    var header = StompHeaderAccessor.wrap(message);
                    if (header.getCommand() != null) process(client, header, message.getPayload());
                    if (!sessions.containsKey(session.getId())) break;
                }
            } catch (RuntimeException failure) {
                reject(client);
            }
        }
    }

    private void process(Client client, StompHeaderAccessor header, byte[] payload) {
        var command = header.getCommand();
        if (client.owner == null) {
            if (command != StompCommand.CONNECT && command != StompCommand.STOMP) throw new IllegalArgumentException();
            authenticate(client, header);
            return;
        }
        switch (command) {
            case SUBSCRIBE -> {
                String destination = header.getDestination();
                String id = header.getSubscriptionId();
                boolean allowed = client.admin ? ADMIN_MOVEMENTS.equals(destination) || ADMIN_CONTROL.equals(destination)
                        : personalDestination.equals(destination);
                String ack = header.getFirstNativeHeader("ack");
                if (!allowed || id == null || id.isBlank() || id.length() > 128
                        || (ack != null && !"auto".equals(ack))
                        || client.subscriptions.containsKey(id) || client.subscriptions.containsValue(destination)) {
                    throw new IllegalArgumentException();
                }
                client.subscriptions.put(id, destination);
                receipt(client, header);
            }
            case UNSUBSCRIBE -> {
                if (client.subscriptions.remove(header.getSubscriptionId()) == null) throw new IllegalArgumentException();
                receipt(client, header);
            }
            case SEND -> observe(client, header, payload);
            case DISCONNECT -> {
                receipt(client, header);
                close(client, CloseStatus.NORMAL);
            }
            default -> throw new IllegalArgumentException();
        }
    }

    private void authenticate(Client client, StompHeaderAccessor header) {
        var bearer = header.getNativeHeader("Authorization");
        if (bearer == null || bearer.size() != 1 || !bearer.getFirst().startsWith("Bearer ")
                || !header.getAcceptVersion().contains("1.2")) throw new IllegalArgumentException();
        var jwt = tokens.decode(bearer.getFirst().substring(7));
        var permissions = jwt.getClaimAsStringList("permissions");
        String kind = jwt.getClaimAsString("principal_type");
        boolean admin = "admin".equals(kind) && observableProduct != null && permissions.contains("admins.read");
        if (!admin && !("user".equals(kind) && permissions.contains("users.read"))) throw new IllegalArgumentException();
        if (!jwt.getExpiresAt().isAfter(Instant.now()) || System.currentTimeMillis() >= client.authDeadline)
            throw new IllegalArgumentException();

        var offered = header.getHeartbeat();
        if (offered[0] < 0 || offered[1] < 0 || offered[0] > 60000 || offered[1] > 60000)
            throw new IllegalArgumentException();
        client.outgoingHeartbeat = offered[1] > 0 ? Math.max(heartbeat, offered[1]) : 0;
        client.incomingHeartbeat = offered[0] > 0 ? Math.max(heartbeat, offered[0]) : 0;
        client.owner = UUID.fromString(jwt.getSubject());
        client.admin = admin;
        client.expires = jwt.getExpiresAt();
        var connected = StompHeaderAccessor.create(StompCommand.CONNECTED);
        connected.setVersion("1.2");
        connected.setHeartbeat(heartbeat, heartbeat);
        frame(client, connected, new byte[0]);
    }

    private void observe(Client client, StompHeaderAccessor header, byte[] body) {
        String destination = header.getDestination();
        boolean observe = "/app/admin/products/observe".equals(destination);
        if (!client.admin || (!observe && !"/app/admin/products/unobserve".equals(destination)))
            throw new IllegalArgumentException();
        var request = json.readTree(body);
        if (!request.isObject() || request.size() != 1 || !request.path("productId").isTextual())
            throw new IllegalArgumentException();
        String value = request.path("productId").asString();
        UUID product = UUID.fromString(value);
        if (!product.toString().equalsIgnoreCase(value)) throw new IllegalArgumentException();
        if (observe) {
            if (!observableProduct.test(product)) throw new IllegalArgumentException();
            client.observed = product;
        } else if (product.equals(client.observed)) {
            client.observed = null;
        }
        deliver(client, ADMIN_CONTROL, json.writeValueAsBytes(Map.of(
                "productId", product, "status", observe ? "OBSERVING" : "UNOBSERVED")));
        receipt(client, header);
    }

    public void publish(UUID owner, UUID product, Object event) {
        byte[] body = json.writeValueAsBytes(event);
        for (var client : sessions.values()) {
            synchronized (client) {
                if (!live(client) || client.owner == null) continue;
                if (!client.admin && client.owner.equals(owner)) deliver(client, personalDestination, body);
                if (client.admin && product != null && product.equals(client.observed)) deliver(client, ADMIN_MOVEMENTS, body);
            }
        }
    }

    private void deliver(Client client, String destination, byte[] body) {
        for (var entry : client.subscriptions.entrySet()) {
            if (!destination.equals(entry.getValue())) continue;
            var header = StompHeaderAccessor.create(StompCommand.MESSAGE);
            header.setDestination(destination);
            header.setSubscriptionId(entry.getKey());
            header.setMessageId(UUID.randomUUID().toString());
            header.setContentType(org.springframework.util.MimeTypeUtils.APPLICATION_JSON);
            header.setContentLength(body.length);
            frame(client, header, body);
        }
    }

    public void tick() {
        for (var client : sessions.values()) {
            synchronized (client) {
                if (!live(client) || client.owner == null) continue;
                long now = System.currentTimeMillis();
                if (client.incomingHeartbeat > 0 && now - client.lastReceived > client.incomingHeartbeat * 2) {
                    close(client, CloseStatus.SESSION_NOT_RELIABLE);
                } else if (client.outgoingHeartbeat > 0 && now - client.lastSent >= client.outgoingHeartbeat) {
                    send(client, new TextMessage("\n"));
                }
            }
        }
    }

    private boolean live(Client client) {
        if (!client.socket.isOpen() || !sessions.containsKey(client.socket.getId())) return false;
        if (client.owner == null ? System.currentTimeMillis() >= client.authDeadline : !Instant.now().isBefore(client.expires)) {
            close(client, AUTH_EXPIRED);
            return false;
        }
        return true;
    }

    private void receipt(Client client, StompHeaderAccessor source) {
        if (source.getReceipt() == null) return;
        var receipt = StompHeaderAccessor.create(StompCommand.RECEIPT);
        receipt.setReceiptId(source.getReceipt());
        frame(client, receipt, new byte[0]);
    }

    private void reject(Client client) {
        var error = StompHeaderAccessor.create(StompCommand.ERROR);
        error.setMessage("STOMP command denied");
        frame(client, error, new byte[0]);
        close(client, CloseStatus.POLICY_VIOLATION);
    }

    private void frame(Client client, StompHeaderAccessor header, byte[] body) {
        send(client, new TextMessage(encoder.encode(header.getMessageHeaders(), body)));
    }

    private void send(Client client, TextMessage message) {
        try {
            if (message.getPayloadLength() > FRAME_LIMIT) {
                close(client, CloseStatus.TOO_BIG_TO_PROCESS);
                return;
            }
            client.socket.sendMessage(message);
            client.lastSent = System.currentTimeMillis();
        } catch (IOException | RuntimeException closed) {
            close(client, CloseStatus.SESSION_NOT_RELIABLE);
        }
    }

    private void close(Client client, CloseStatus status) {
        sessions.remove(client.socket.getId(), client);
        try {
            client.socket.close(status);
        } catch (IOException | RuntimeException ignored) {
            // The transport may already be gone.
        }
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        sessions.remove(session.getId());
    }

    private static final class Client {
        final WebSocketSession socket;
        final BufferingStompDecoder decoder = new BufferingStompDecoder(new StompDecoder(), FRAME_LIMIT);
        final Map<String, String> subscriptions = new HashMap<>();
        final long authDeadline;
        long lastSent = System.currentTimeMillis(), lastReceived = lastSent;
        long incomingHeartbeat, outgoingHeartbeat;
        UUID owner, observed;
        Instant expires;
        boolean admin;

        Client(WebSocketSession socket, long authDeadline) {
            this.socket = new ConcurrentWebSocketSessionDecorator(socket, 5000, 64 * 1024);
            this.authDeadline = authDeadline;
        }
    }
}
