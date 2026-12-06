package com.chatsphere.server;

import com.chatsphere.config.ConfigManager;
import com.chatsphere.database.ChatRepository;
import com.chatsphere.database.DatabaseConnection;
import com.chatsphere.database.InMemoryChatRepository;
import com.chatsphere.database.MySqlChatRepository;
import com.chatsphere.web.WebBridgeServer;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.ConsoleHandler;
import java.util.logging.Formatter;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Central multithreaded TCP ChatServer listening on a configurable port and
 * dispatching client connections across an ExecutorService worker pool.
 */
public class ChatServer {

    private static final Logger LOGGER = Logger.getLogger(ChatServer.class.getName());

    private final int configuredPort;
    private final int backlog;
    private final int maxThreads;
    private final ChatRepository repository;
    private final ServerManager serverManager;
    private final MessageRouter messageRouter;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final CountDownLatch stopLatch = new CountDownLatch(1);

    private ServerSocket serverSocket;
    private ExecutorService clientExecutor;
    private Thread acceptThread;

    public ChatServer(int port, int maxThreads, int backlog, ChatRepository repository) {
        this.configuredPort = port;
        this.maxThreads = Math.max(5, maxThreads);
        this.backlog = Math.max(5, backlog);
        this.repository = repository;
        this.serverManager = new ServerManager();
        this.messageRouter = new MessageRouter(serverManager, repository);
    }

    /**
     * Starts the TCP server and binds the {@link ServerSocket}.
     */
    public synchronized void start() throws IOException {
        if (running.get()) {
            return;
        }
        serverSocket = new ServerSocket(configuredPort, backlog);
        clientExecutor = Executors.newFixedThreadPool(maxThreads);
        running.set(true);

        acceptThread = new Thread(this::acceptLoop, "chatsphere-accept-" + getActualPort());
        acceptThread.start();
        LOGGER.info("ChatSphere TCP Server started on port " + getActualPort()
                + " (maxThreads=" + maxThreads + ")");
    }

    private void acceptLoop() {
        while (running.get()) {
            try {
                Socket clientSocket = serverSocket.accept();
                ClientHandler handler = new ClientHandler(clientSocket, messageRouter);
                serverManager.addConnection(handler);
                try {
                    clientExecutor.execute(handler);
                } catch (RejectedExecutionException ex) {
                    handler.close();
                    serverManager.removeConnection(handler);
                    if (running.get()) {
                        LOGGER.log(Level.WARNING, "Client rejected by executor", ex);
                    }
                    break;
                }
            } catch (SocketException ex) {
                if (running.get()) {
                    LOGGER.log(Level.WARNING, "ServerSocket error in accept loop", ex);
                }
                break;
            } catch (IOException ex) {
                if (running.get()) {
                    LOGGER.log(Level.WARNING, "Failed to initialize client handler", ex);
                }
            }
        }
    }

    /**
     * Returns the actual TCP port bound by the ServerSocket (supports ephemeral port 0 in tests).
     */
    public int getActualPort() {
        return serverSocket != null ? serverSocket.getLocalPort() : configuredPort;
    }

    public boolean isRunning() {
        return running.get();
    }

    public ServerManager getServerManager() {
        return serverManager;
    }

    /**
     * Gracefully shuts down the ServerSocket, client handlers, thread pool, and repository.
     */
    public synchronized void stop() {
        if (!running.compareAndSet(true, false)) {
            return;
        }
        LOGGER.info("Shutting down ChatSphere TCP Server...");

        if (serverSocket != null && !serverSocket.isClosed()) {
            try {
                serverSocket.close();
            } catch (IOException ex) {
                LOGGER.log(Level.WARNING, "Error closing ServerSocket", ex);
            }
        }

        serverManager.closeAllConnections();

        if (clientExecutor != null) {
            clientExecutor.shutdownNow();
            try {
                if (!clientExecutor.awaitTermination(3, TimeUnit.SECONDS)) {
                    LOGGER.warning("Some client worker threads did not terminate immediately.");
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        if (acceptThread != null && acceptThread != Thread.currentThread()) {
            try {
                acceptThread.join(2000);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
        }

        try {
            repository.close();
        } catch (Exception ex) {
            LOGGER.log(Level.WARNING, "Error closing repository", ex);
        }

        stopLatch.countDown();
        LOGGER.info("ChatSphere TCP Server stopped cleanly.");
    }

    public void awaitShutdown() throws InterruptedException {
        stopLatch.await();
    }

    /**
     * Configures clean single-line timestamped console logging for the server.
     */
    public static void configureLogging() {
        Logger root = Logger.getLogger("com.chatsphere");
        root.setUseParentHandlers(false);
        for (Handler existing : root.getHandlers()) {
            root.removeHandler(existing);
        }
        ConsoleHandler console = new ConsoleHandler();
        console.setLevel(Level.INFO);
        console.setFormatter(new Formatter() {
            private final SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss");

            @Override
            public synchronized String format(LogRecord record) {
                return String.format("[%s] [%-7s] %s - %s%n",
                        fmt.format(new Date(record.getMillis())),
                        record.getLevel().getName(),
                        record.getLoggerName().substring(record.getLoggerName().lastIndexOf('.') + 1),
                        formatMessage(record));
            }
        });
        root.addHandler(console);
        root.setLevel(Level.INFO);
    }

    public static void main(String[] args) {
        configureLogging();
        ConfigManager config = new ConfigManager();
        int port = config.getServerPort();
        int webPort = config.getWebPort();
        boolean webEnabled = config.isWebEnabled();
        boolean inMemoryMode = false;
        boolean requireMysql = false;

        for (String arg : args) {
            if ("--in-memory".equalsIgnoreCase(arg)) {
                inMemoryMode = true;
            } else if ("--require-mysql".equalsIgnoreCase(arg)) {
                requireMysql = true;
            } else if ("--no-web".equalsIgnoreCase(arg)) {
                webEnabled = false;
            } else if (arg.startsWith("--web-port=")) {
                try {
                    webPort = Integer.parseInt(arg.substring("--web-port=".length()));
                } catch (NumberFormatException ignored) {
                    LOGGER.warning("Ignoring invalid --web-port argument: " + arg);
                }
            } else {
                try {
                    port = Integer.parseInt(arg);
                } catch (NumberFormatException ignored) {
                    LOGGER.warning("Ignoring unrecognized argument: " + arg);
                }
            }
        }

        ChatRepository repository;
        if (inMemoryMode) {
            LOGGER.info("Starting ChatSphere Server in in-memory repository mode (--in-memory).");
            repository = new InMemoryChatRepository();
        } else {
            DatabaseConnection dbConnection = new DatabaseConnection(config);
            try {
                dbConnection.initializeSchema();
                repository = new MySqlChatRepository(dbConnection);
                LOGGER.info("Connected to MySQL database (chatsphere_db) and verified schema.");
            } catch (SQLException ex) {
                if (requireMysql) {
                    LOGGER.log(Level.SEVERE,
                            "Unable to connect to MySQL database (--require-mysql). Verify MySQL is running and configure "
                                    + "CHATSPHERE_DB_PASSWORD (or db.password in config.properties). Error: " + ex.getMessage());
                    System.exit(1);
                    return;
                }
                LOGGER.log(Level.WARNING,
                        "MySQL database unavailable (" + ex.getMessage() + "). Falling back to in-memory mode. "
                                + "To persist history in MySQL, start MySQL 8.0+ and configure CHATSPHERE_DB_PASSWORD "
                                + "(or db.password in config.properties).");
                repository = new InMemoryChatRepository();
            }
        }

        ChatServer server = new ChatServer(
                port,
                config.getServerMaxThreads(),
                config.getServerSocketBacklog(),
                repository);

        final WebBridgeServer[] webBridgeRef = new WebBridgeServer[1];
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            if (webBridgeRef[0] != null) {
                webBridgeRef[0].stop();
            }
            server.stop();
        }, "chatsphere-shutdown-hook"));

        try {
            server.start();
            if (webEnabled) {
                WebBridgeServer webBridge = new WebBridgeServer(webPort, "127.0.0.1", server.getActualPort());
                try {
                    webBridge.start();
                    webBridgeRef[0] = webBridge;
                    System.out.println("ChatSphere Web UI available at http://localhost:" + webBridge.getActualPort());
                } catch (IOException ex) {
                    LOGGER.log(Level.WARNING,
                            "Unable to start Web UI bridge on port " + webPort + ": " + ex.getMessage());
                }
            }
            System.out.println("ChatSphere Server listening on port " + server.getActualPort()
                    + ". Type 'status' or 'quit' to manage.");
            try (BufferedReader consoleReader =
                         new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8))) {
                boolean interactive = true;
                while (server.isRunning() && interactive) {
                    String line = consoleReader.readLine();
                    if (line == null) {
                        interactive = false;
                        LOGGER.info("No interactive console attached; server running until shutdown signal.");
                        server.awaitShutdown();
                        break;
                    }
                    String cmd = line.trim().toLowerCase();
                    if ("quit".equals(cmd) || "exit".equals(cmd) || "shutdown".equals(cmd)) {
                        break;
                    } else if ("status".equals(cmd)) {
                        List<String> onlineNames = server.getServerManager().getAllOnlineHandlers().stream()
                                .map(ClientHandler::getAuthenticatedUser)
                                .filter(u -> u != null)
                                .map(u -> u.getUsername())
                                .sorted(String.CASE_INSENSITIVE_ORDER)
                                .toList();
                        System.out.printf("Connected sockets: %d | Online users (%d): %s%n",
                                server.getServerManager().getConnectedClientCount(),
                                server.getServerManager().getOnlineUserCount(),
                                onlineNames.isEmpty() ? "none" : String.join(", ", onlineNames));
                    }
                }
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ex) {
            LOGGER.log(Level.SEVERE, "Failed to run ChatSphere TCP Server", ex);
        } finally {
            if (webBridgeRef[0] != null) {
                webBridgeRef[0].stop();
            }
            server.stop();
        }
    }
}
