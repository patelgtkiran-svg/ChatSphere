package com.chatsphere.web;

import com.chatsphere.client.ChatClient;
import com.chatsphere.client.MessageListener;
import com.chatsphere.config.ConfigManager;
import com.chatsphere.protocol.Message;
import com.chatsphere.protocol.MessageType;
import com.chatsphere.protocol.ProtocolCodec;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Lightweight HTTP + RFC 6455 WebSocket bridge serving the browser UI and connecting
 * each browser tab over a genuine TCP {@link ChatClient} socket to {@code ChatServer}.
 */
public class WebBridgeServer {

    private static final Logger LOGGER = Logger.getLogger(WebBridgeServer.class.getName());
    private static final String WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int MAX_HTTP_HEADER_BYTES = 16 * 1024;
    private static final int HTTP_READ_TIMEOUT_MS = 10_000;

    private static final Map<String, StaticAsset> STATIC_ASSETS = Map.of(
            "/", new StaticAsset("web/index.html", "text/html; charset=utf-8"),
            "/index.html", new StaticAsset("web/index.html", "text/html; charset=utf-8"),
            "/styles.css", new StaticAsset("web/styles.css", "text/css; charset=utf-8"),
            "/app.js", new StaticAsset("web/app.js", "application/javascript; charset=utf-8")
    );

    private final int configuredPort;
    private final String defaultTcpHost;
    private final int defaultTcpPort;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Set<Socket> activeSockets = ConcurrentHashMap.newKeySet();

    private ServerSocket serverSocket;
    private ExecutorService connectionPool;
    private Thread acceptThread;

    public WebBridgeServer(int webPort, String defaultTcpHost, int defaultTcpPort) {
        this.configuredPort = webPort;
        this.defaultTcpHost = defaultTcpHost;
        this.defaultTcpPort = defaultTcpPort;
    }

    /**
     * Starts listening for HTTP and WebSocket connections on the configured port.
     */
    public synchronized void start() throws IOException {
        if (running.get()) {
            return;
        }
        serverSocket = new ServerSocket(configuredPort, 50);
        connectionPool = Executors.newCachedThreadPool();
        running.set(true);
        acceptThread = new Thread(this::acceptLoop, "chatsphere-web-accept-" + getActualPort());
        acceptThread.setDaemon(true);
        acceptThread.start();
        LOGGER.info("ChatSphere Web UI available at http://localhost:" + getActualPort()
                + " (bridging to TCP " + defaultTcpHost + ":" + defaultTcpPort + ")");
    }

    public int getActualPort() {
        return serverSocket != null ? serverSocket.getLocalPort() : configuredPort;
    }

    public boolean isRunning() {
        return running.get();
    }

    private void acceptLoop() {
        while (running.get()) {
            try {
                Socket socket = serverSocket.accept();
                activeSockets.add(socket);
                connectionPool.execute(() -> handleConnection(socket));
            } catch (SocketException ex) {
                if (running.get()) {
                    LOGGER.log(Level.WARNING, "WebBridge ServerSocket error", ex);
                }
                break;
            } catch (Exception ex) {
                if (running.get()) {
                    LOGGER.log(Level.WARNING, "Failed to accept web connection", ex);
                }
            }
        }
    }

    private void handleConnection(Socket socket) {
        try {
            socket.setTcpNoDelay(true);
            socket.setSoTimeout(HTTP_READ_TIMEOUT_MS);
            BufferedInputStream rawIn = new BufferedInputStream(socket.getInputStream());
            BufferedOutputStream rawOut = new BufferedOutputStream(socket.getOutputStream());

            HttpRequest request = readHttpRequest(rawIn);
            if (request == null) {
                return;
            }

            if (isWebSocketUpgrade(request)) {
                handleWebSocketUpgrade(socket, rawIn, rawOut, request);
                return;
            }

            serveStaticHttp(rawOut, request);
        } catch (IOException ex) {
            LOGGER.fine("Web connection closed: " + ex.getMessage());
        } finally {
            activeSockets.remove(socket);
            closeQuietly(socket);
        }
    }

    private static HttpRequest readHttpRequest(InputStream in) throws IOException {
        ByteArrayOutputStream headerBytes = new ByteArrayOutputStream();
        int matched = 0;
        while (headerBytes.size() < MAX_HTTP_HEADER_BYTES) {
            int b = in.read();
            if (b < 0) {
                return null;
            }
            headerBytes.write(b);
            if ((matched == 0 && b == '\r')
                    || (matched == 1 && b == '\n')
                    || (matched == 2 && b == '\r')
                    || (matched == 3 && b == '\n')) {
                matched++;
                if (matched == 4) {
                    break;
                }
            } else {
                matched = (b == '\r') ? 1 : 0;
            }
        }
        if (matched != 4) {
            throw new IOException("HTTP header too large or incomplete");
        }

        String headerText = headerBytes.toString(StandardCharsets.ISO_8859_1);
        String[] lines = headerText.split("\r\n");
        if (lines.length == 0) {
            return null;
        }
        String[] reqParts = lines[0].split(" ");
        if (reqParts.length < 2) {
            throw new IOException("Malformed HTTP request line");
        }

        String method = reqParts[0].toUpperCase(Locale.ROOT);
        String rawTarget = reqParts[1];
        int queryIdx = rawTarget.indexOf('?');
        String path = queryIdx >= 0 ? rawTarget.substring(0, queryIdx) : rawTarget;

        Map<String, String> headers = new HashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int colon = lines[i].indexOf(':');
            if (colon > 0) {
                String name = lines[i].substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String val = lines[i].substring(colon + 1).trim();
                headers.put(name, val);
            }
        }
        return new HttpRequest(method, path, headers);
    }

    private static boolean isWebSocketUpgrade(HttpRequest request) {
        String upgrade = request.headers.get("upgrade");
        String connection = request.headers.get("connection");
        String key = request.headers.get("sec-websocket-key");
        return "GET".equals(request.method)
                && upgrade != null && "websocket".equalsIgnoreCase(upgrade)
                && connection != null && connection.toLowerCase(Locale.ROOT).contains("upgrade")
                && key != null && !key.isBlank();
    }

    private static void serveStaticHttp(OutputStream out, HttpRequest request) throws IOException {
        if (!"GET".equals(request.method) && !"HEAD".equals(request.method)) {
            writeHttpResponse(out, 405, "Method Not Allowed", "text/plain; charset=utf-8",
                    "Method Not Allowed".getBytes(StandardCharsets.UTF_8), false);
            return;
        }
        StaticAsset asset = STATIC_ASSETS.get(request.path);
        if (asset == null) {
            writeHttpResponse(out, 404, "Not Found", "text/plain; charset=utf-8",
                    "Not Found".getBytes(StandardCharsets.UTF_8), "HEAD".equals(request.method));
            return;
        }
        byte[] content = loadClasspathBytes(asset.resourcePath);
        if (content == null) {
            writeHttpResponse(out, 404, "Not Found", "text/plain; charset=utf-8",
                    "Asset missing".getBytes(StandardCharsets.UTF_8), "HEAD".equals(request.method));
            return;
        }
        writeHttpResponse(out, 200, "OK", asset.contentType, content, "HEAD".equals(request.method));
    }

    private static void writeHttpResponse(
            OutputStream out, int statusCode, String reason, String contentType, byte[] body, boolean headOnly)
            throws IOException {
        String headers = "HTTP/1.1 " + statusCode + " " + reason + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(headers.getBytes(StandardCharsets.ISO_8859_1));
        if (!headOnly) {
            out.write(body);
        }
        out.flush();
    }

    private static byte[] loadClasspathBytes(String resourcePath) throws IOException {
        try (InputStream stream = WebBridgeServer.class.getClassLoader().getResourceAsStream(resourcePath)) {
            return stream != null ? stream.readAllBytes() : null;
        }
    }

    private void handleWebSocketUpgrade(
            Socket socket, BufferedInputStream rawIn, BufferedOutputStream rawOut, HttpRequest request)
            throws IOException {
        String key = request.headers.get("sec-websocket-key").trim();
        String accept = computeAcceptKey(key);

        String handshake = "HTTP/1.1 101 Switching Protocols\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
        rawOut.write(handshake.getBytes(StandardCharsets.ISO_8859_1));
        rawOut.flush();

        socket.setSoTimeout(0);
        WebSocketSession session = new WebSocketSession(socket, rawIn, rawOut);
        session.run();
    }

    private static String computeAcceptKey(String key) {
        try {
            MessageDigest sha1 = MessageDigest.getInstance("SHA-1");
            byte[] digest = sha1.digest((key + WS_GUID).getBytes(StandardCharsets.US_ASCII));
            return Base64.getEncoder().encodeToString(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-1 unavailable", ex);
        }
    }

    public synchronized void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
            }
        }
        for (Socket s : activeSockets) {
            closeQuietly(s);
        }
        activeSockets.clear();
        if (connectionPool != null) {
            connectionPool.shutdownNow();
            try {
                connectionPool.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void closeQuietly(Socket socket) {
        if (socket != null && !socket.isClosed()) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private record StaticAsset(String resourcePath, String contentType) {
    }

    private record HttpRequest(String method, String path, Map<String, String> headers) {
    }

    /**
     * Bridges one browser WebSocket connection to one dedicated TCP {@link ChatClient}.
     */
    private final class WebSocketSession implements MessageListener {
        private final Socket wsSocket;
        private final DataInputStream wsIn;
        private final OutputStream wsOut;
        private final Object writeLock = new Object();
        private final ExecutorService actionExecutor = Executors.newSingleThreadExecutor();
        private final AtomicBoolean closed = new AtomicBoolean(false);
        private final AtomicBoolean intentionalLogout = new AtomicBoolean(false);

        private volatile ChatClient tcpClient;

        WebSocketSession(Socket wsSocket, InputStream in, OutputStream out) {
            this.wsSocket = wsSocket;
            this.wsIn = new DataInputStream(in);
            this.wsOut = out;
        }

        void run() {
            sendBridgeInfo();
            try {
                ByteArrayOutputStream fragmented = new ByteArrayOutputStream();
                while (!closed.get() && running.get()) {
                    WsFrame frame = readWsFrame(wsIn);
                    if (frame == null) {
                        break;
                    }
                    if (frame.opcode == 0x8) {
                        sendWsControl(0x8, new byte[0]);
                        break;
                    }
                    if (frame.opcode == 0x9) {
                        sendWsControl(0xA, frame.payload);
                        continue;
                    }
                    if (frame.opcode == 0xA) {
                        continue;
                    }
                    if (frame.opcode == 0x1 || frame.opcode == 0x0) {
                        if (fragmented.size() + frame.payload.length > ProtocolCodec.MAX_FRAME_BYTES) {
                            throw new IOException("WebSocket message exceeds maximum allowed size");
                        }
                        fragmented.write(frame.payload);
                        if (frame.fin) {
                            String json = fragmented.toString(StandardCharsets.UTF_8);
                            fragmented.reset();
                            actionExecutor.execute(() -> handleClientCommand(json));
                        }
                    }
                }
            } catch (EOFException | SocketException ignored) {
            } catch (IOException ex) {
                LOGGER.fine("WebSocket session ended: " + ex.getMessage());
            } finally {
                cleanup();
            }
        }

        private void handleClientCommand(String json) {
            String reqId = null;
            try {
                JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
                Message msg = ProtocolCodec.fromJson(json);
                reqId = msg.getRequestId();

                String tcpHost = extractHost(obj);
                int tcpPort = extractPort(obj);

                switch (msg.getType()) {
                    case REGISTER -> handleRegister(msg, tcpHost, tcpPort);
                    case LOGIN -> handleLogin(msg, tcpHost, tcpPort);
                    case LOGOUT -> handleLogout(msg, reqId);
                    case PRIVATE_MESSAGE, GROUP_MESSAGE, CREATE_GROUP, JOIN_GROUP, USER_LIST, GROUP_LIST, CHAT_HISTORY ->
                            requireClient(reqId).sendRequest(msg);
                    default -> sendProtocolMessage(Message.error(reqId, "Unsupported type: " + msg.getType()));
                }
            } catch (Exception ex) {
                sendProtocolMessage(Message.error(reqId, ex.getMessage() != null ? ex.getMessage() : "Request failed"));
            }
        }

        private void handleRegister(Message msg, String host, int port) throws IOException {
            try (ChatClient regClient = new ChatClient()) {
                regClient.connect(host, port);
                Message response = regClient.sendRequest(msg);
                sendProtocolMessage(response);
            }
        }

        private void handleLogin(Message msg, String host, int port) throws IOException {
            closeActiveTcpClient(false);
            intentionalLogout.set(false);
            ChatClient client = new ChatClient();
            client.addMessageListener(this);
            try {
                client.connect(host, port);
                this.tcpClient = client;
                Message response = client.sendRequest(msg);
                if (response.getType() != MessageType.SUCCESS) {
                    closeActiveTcpClient(false);
                }
            } catch (IOException ex) {
                client.close();
                this.tcpClient = null;
                throw ex;
            }
        }

        private void handleLogout(Message msg, String reqId) throws IOException {
            ChatClient client = this.tcpClient;
            if (client == null || !client.isConnected()) {
                sendProtocolMessage(Message.success(reqId, "Logged out."));
                return;
            }
            intentionalLogout.set(true);
            try {
                client.sendRequest(msg);
            } finally {
                closeActiveTcpClient(false);
            }
        }

        private ChatClient requireClient(String reqId) throws IOException {
            ChatClient client = this.tcpClient;
            if (client == null || !client.isConnected()) {
                throw new IOException("Not connected to ChatSphere TCP server. Please sign in first.");
            }
            return client;
        }

        private String extractHost(JsonObject obj) {
            if (obj.has("tcpHost") && !obj.get("tcpHost").isJsonNull()) {
                String raw = obj.get("tcpHost").getAsString().trim();
                if (!raw.isEmpty()) {
                    return raw;
                }
            }
            return defaultTcpHost;
        }

        private int extractPort(JsonObject obj) throws IOException {
            if (obj.has("tcpPort") && !obj.get("tcpPort").isJsonNull()) {
                try {
                    int port = obj.get("tcpPort").getAsInt();
                    if (port < 1 || port > 65535) {
                        throw new IOException("TCP port must be between 1 and 65535.");
                    }
                    return port;
                } catch (RuntimeException ex) {
                    throw new IOException("Invalid TCP port.");
                }
            }
            return defaultTcpPort;
        }

        @Override
        public void onMessageReceived(Message message) {
            sendProtocolMessage(message);
        }

        @Override
        public void onConnectionLost(String reason) {
            if (closed.get() || intentionalLogout.get()) {
                return;
            }
            JsonObject notice = new JsonObject();
            notice.addProperty("type", "CONNECTION_LOST");
            notice.addProperty("content", reason != null ? reason : "TCP connection lost");
            sendTextSafe(notice.toString());
        }

        private void sendBridgeInfo() {
            JsonObject info = new JsonObject();
            info.addProperty("type", "BRIDGE_INFO");
            info.addProperty("tcpHost", defaultTcpHost);
            info.addProperty("tcpPort", defaultTcpPort);
            sendTextSafe(info.toString());
        }

        private void sendProtocolMessage(Message message) {
            if (message != null && message.getType() != null) {
                sendTextSafe(ProtocolCodec.toJson(message));
            }
        }

        private void sendTextSafe(String json) {
            if (closed.get()) {
                return;
            }
            try {
                byte[] utf8 = json.getBytes(StandardCharsets.UTF_8);
                synchronized (writeLock) {
                    wsOut.write(0x81);
                    if (utf8.length <= 125) {
                        wsOut.write(utf8.length);
                    } else if (utf8.length <= 65535) {
                        wsOut.write(126);
                        wsOut.write((utf8.length >>> 8) & 0xFF);
                        wsOut.write(utf8.length & 0xFF);
                    } else {
                        wsOut.write(127);
                        long len = utf8.length;
                        for (int shift = 56; shift >= 0; shift -= 8) {
                            wsOut.write((int) ((len >>> shift) & 0xFF));
                        }
                    }
                    wsOut.write(utf8);
                    wsOut.flush();
                }
            } catch (IOException ex) {
                cleanup();
            }
        }

        private void sendWsControl(int opcode, byte[] payload) throws IOException {
            int len = Math.min(payload.length, 125);
            synchronized (writeLock) {
                wsOut.write(0x80 | (opcode & 0x0F));
                wsOut.write(len);
                if (len > 0) {
                    wsOut.write(payload, 0, len);
                }
                wsOut.flush();
            }
        }

        private void closeActiveTcpClient(boolean sendLogout) {
            ChatClient client = this.tcpClient;
            this.tcpClient = null;
            if (client != null) {
                client.removeMessageListener(this);
                if (sendLogout && client.isConnected() && client.getCurrentUser() != null) {
                    try {
                        client.logout();
                    } catch (Exception ignored) {
                    }
                }
                client.close();
            }
        }

        private void cleanup() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            intentionalLogout.set(true);
            closeActiveTcpClient(true);
            actionExecutor.shutdownNow();
            closeQuietly(wsSocket);
        }
    }

    private record WsFrame(boolean fin, int opcode, byte[] payload) {
    }

    private static WsFrame readWsFrame(DataInputStream in) throws IOException {
        int b0;
        try {
            b0 = in.readUnsignedByte();
        } catch (EOFException ex) {
            return null;
        }
        int b1 = in.readUnsignedByte();
        boolean fin = (b0 & 0x80) != 0;
        int opcode = b0 & 0x0F;
        boolean masked = (b1 & 0x80) != 0;
        long len = b1 & 0x7F;
        if (len == 126) {
            len = in.readUnsignedShort();
        } else if (len == 127) {
            len = in.readLong();
        }
        if (len < 0 || len > ProtocolCodec.MAX_FRAME_BYTES) {
            throw new IOException("Invalid WebSocket frame length: " + len);
        }
        byte[] mask = new byte[4];
        if (masked) {
            in.readFully(mask);
        }
        byte[] payload = new byte[(int) len];
        in.readFully(payload);
        if (masked) {
            for (int i = 0; i < payload.length; i++) {
                payload[i] = (byte) (payload[i] ^ mask[i % 4]);
            }
        }
        return new WsFrame(fin, opcode, payload);
    }

    public static void main(String[] args) throws IOException {
        ConfigManager config = new ConfigManager();
        int webPort = args.length > 0 ? Integer.parseInt(args[0]) : config.getWebPort();
        String tcpHost = args.length > 1 ? args[1] : config.getServerHost();
        int tcpPort = args.length > 2 ? Integer.parseInt(args[2]) : config.getServerPort();

        WebBridgeServer bridge = new WebBridgeServer(webPort, tcpHost, tcpPort);
        bridge.start();
        Runtime.getRuntime().addShutdownHook(new Thread(bridge::stop, "chatsphere-web-shutdown"));
        try {
            Thread.currentThread().join();
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } finally {
            bridge.stop();
        }
    }
}
