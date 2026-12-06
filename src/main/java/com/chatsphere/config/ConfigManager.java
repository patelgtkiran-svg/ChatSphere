package com.chatsphere.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Loads application, TCP networking, and server-side database configuration
 * from {@code config.properties} with optional external file and environment overrides.
 */
public final class ConfigManager {

    private static final String DEFAULT_CONFIG_RESOURCE = "config.properties";

    private static final String DEFAULT_APP_NAME = "ChatSphere";
    private static final String DEFAULT_APP_VERSION = "1.0.0";
    private static final String DEFAULT_SERVER_HOST = "127.0.0.1";
    private static final int DEFAULT_SERVER_PORT = 5000;
    private static final int DEFAULT_MAX_THREADS = 50;
    private static final int DEFAULT_SOCKET_BACKLOG = 50;
    private static final int DEFAULT_WEB_PORT = 8080;

    private final Properties properties;

    /**
     * Creates a ConfigManager loaded from the classpath resource and optional external overrides.
     */
    public ConfigManager() {
        this.properties = loadProperties(DEFAULT_CONFIG_RESOURCE);
    }

    /**
     * Creates a ConfigManager loaded from a specified classpath resource (primarily for testing).
     *
     * @param resourceName classpath resource name
     */
    public ConfigManager(String resourceName) {
        this.properties = loadProperties(resourceName);
    }

    private static Properties loadProperties(String resourceName) {
        Properties props = new Properties();

        try (InputStream stream = ConfigManager.class.getClassLoader().getResourceAsStream(resourceName)) {
            if (stream != null) {
                try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                    props.load(reader);
                }
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load classpath resource: " + resourceName, ex);
        }

        // Allow optional external override file via -Dchatsphere.config=/path/to/file or ./config.properties
        String externalPath = System.getProperty("chatsphere.config", "config.properties");
        Path path = Paths.get(externalPath);
        if (Files.isRegularFile(path)) {
            try (InputStream fileStream = Files.newInputStream(path);
                 InputStreamReader reader = new InputStreamReader(fileStream, StandardCharsets.UTF_8)) {
                props.load(reader);
            } catch (IOException ex) {
                throw new IllegalStateException("Failed to load external config file: " + path, ex);
            }
        }

        return props;
    }

    /**
     * Returns the configured application display name.
     */
    public String getAppName() {
        return getTrimmed("app.name", DEFAULT_APP_NAME);
    }

    /**
     * Returns the configured application version.
     */
    public String getAppVersion() {
        return getTrimmed("app.version", DEFAULT_APP_VERSION);
    }

    /**
     * Returns the TCP server hostname or IP address for client connections.
     */
    public String getServerHost() {
        return getEnvOrProperty("CHATSPHERE_SERVER_HOST", "server.host", DEFAULT_SERVER_HOST);
    }

    /**
     * Returns the TCP server listening port (1 - 65535).
     */
    public int getServerPort() {
        int port = parseIntInRange(
                getEnvOrProperty("CHATSPHERE_SERVER_PORT", "server.port", String.valueOf(DEFAULT_SERVER_PORT)),
                1, 65535, "server.port"
        );
        return port;
    }

    /**
     * Returns the maximum worker thread pool size for concurrent client handlers.
     */
    public int getServerMaxThreads() {
        return parseIntInRange(
                properties.getProperty("server.max.threads", String.valueOf(DEFAULT_MAX_THREADS)),
                5, 1000, "server.max.threads"
        );
    }

    /**
     * Returns the TCP ServerSocket connection queue backlog.
     */
    public int getServerSocketBacklog() {
        return parseIntInRange(
                properties.getProperty("server.socket.backlog", String.valueOf(DEFAULT_SOCKET_BACKLOG)),
                5, 500, "server.socket.backlog"
        );
    }

    /**
     * Returns the HTTP + WebSocket bridge port for the browser frontend (1 - 65535).
     */
    public int getWebPort() {
        return parseIntInRange(
                getEnvOrProperty("CHATSPHERE_WEB_PORT", "web.port", String.valueOf(DEFAULT_WEB_PORT)),
                1, 65535, "web.port"
        );
    }

    /**
     * Returns whether the embedded HTTP/WebSocket bridge should start alongside ChatServer.
     */
    public boolean isWebEnabled() {
        String raw = getEnvOrProperty("CHATSPHERE_WEB_ENABLED", "web.enabled", "true");
        return !"false".equalsIgnoreCase(raw);
    }

    /**
     * Returns the JDBC URL for server-side MySQL connectivity.
     * Intended strictly for server/database packages, never for client classes.
     */
    public String getDbUrl() {
        return getEnvOrProperty("CHATSPHERE_DB_URL", "db.url",
                "jdbc:mysql://localhost:3306/chatsphere_db?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&connectTimeout=3000&socketTimeout=5000");
    }

    /**
     * Returns the MySQL username for server-side connectivity.
     * Intended strictly for server/database packages, never for client classes.
     */
    public String getDbUsername() {
        return getEnvOrProperty("CHATSPHERE_DB_USERNAME", "db.username", "root");
    }

    /**
     * Returns the MySQL password for server-side connectivity.
     * Intended strictly for server/database packages, never for client classes.
     */
    public String getDbPassword() {
        return getEnvOrProperty("CHATSPHERE_DB_PASSWORD", "db.password", "");
    }

    private String getTrimmed(String key, String defaultValue) {
        String value = properties.getProperty(key);
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        return value.trim();
    }

    private String getEnvOrProperty(String envKey, String propKey, String defaultValue) {
        String envValue = System.getenv(envKey);
        if (envValue != null && !envValue.isBlank()) {
            return envValue.trim();
        }
        return getTrimmed(propKey, defaultValue);
    }

    private static int parseIntInRange(String raw, int min, int max, String key) {
        try {
            int parsed = Integer.parseInt(raw.trim());
            if (parsed < min || parsed > max) {
                throw new IllegalArgumentException(
                        key + " must be between " + min + " and " + max + ", got: " + parsed);
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid integer for " + key + ": " + raw, ex);
        }
    }
}
