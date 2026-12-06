package com.chatsphere.database;

import com.chatsphere.config.ConfigManager;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Server-side JDBC connection factory and schema initializer for MySQL ({@code chatsphere_db}).
 * Never referenced or bundled for client-only logic.
 */
public class DatabaseConnection {

    private final String url;
    private final String username;
    private final String password;

    public DatabaseConnection(ConfigManager config) {
        this(config.getDbUrl(), config.getDbUsername(), config.getDbPassword());
    }

    public DatabaseConnection(String url, String username, String password) {
        this.url = url;
        this.username = username;
        this.password = password != null ? password : "";
    }

    /**
     * Opens a new JDBC connection to the configured {@code chatsphere_db} database.
     */
    public Connection getConnection() throws SQLException {
        return DriverManager.getConnection(url, username, password);
    }

    /**
     * Verifies database connectivity and ensures {@code chatsphere_db} and all required tables exist.
     */
    public void initializeSchema() throws SQLException {
        String serverLevelUrl = stripDatabaseFromUrl(url);
        try (Connection conn = DriverManager.getConnection(serverLevelUrl, username, password);
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate(
                    "CREATE DATABASE IF NOT EXISTS chatsphere_db "
                            + "CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }

        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS users (
                        user_id INT AUTO_INCREMENT PRIMARY KEY,
                        username VARCHAR(50) NOT NULL,
                        password_hash VARCHAR(100) NOT NULL,
                        last_seen BIGINT NULL DEFAULT NULL,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        CONSTRAINT uq_users_username UNIQUE (username)
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                    """);

            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS chat_groups (
                        group_id INT AUTO_INCREMENT PRIMARY KEY,
                        group_name VARCHAR(100) NOT NULL,
                        created_by INT NOT NULL,
                        created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        CONSTRAINT uq_chat_groups_name UNIQUE (group_name),
                        CONSTRAINT fk_chat_groups_creator
                            FOREIGN KEY (created_by) REFERENCES users(user_id)
                            ON DELETE RESTRICT ON UPDATE CASCADE
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                    """);

            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS group_members (
                        group_id INT NOT NULL,
                        user_id INT NOT NULL,
                        joined_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        PRIMARY KEY (group_id, user_id),
                        CONSTRAINT fk_group_members_group
                            FOREIGN KEY (group_id) REFERENCES chat_groups(group_id)
                            ON DELETE CASCADE ON UPDATE CASCADE,
                        CONSTRAINT fk_group_members_user
                            FOREIGN KEY (user_id) REFERENCES users(user_id)
                            ON DELETE CASCADE ON UPDATE CASCADE
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                    """);

            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS messages (
                        message_id BIGINT AUTO_INCREMENT PRIMARY KEY,
                        sender_id INT NOT NULL,
                        receiver_id INT NULL,
                        group_id INT NULL,
                        message_content TEXT NOT NULL,
                        timestamp TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
                        CONSTRAINT fk_messages_sender
                            FOREIGN KEY (sender_id) REFERENCES users(user_id)
                            ON DELETE CASCADE ON UPDATE CASCADE,
                        CONSTRAINT fk_messages_receiver
                            FOREIGN KEY (receiver_id) REFERENCES users(user_id)
                            ON DELETE CASCADE ON UPDATE CASCADE,
                        CONSTRAINT fk_messages_group
                            FOREIGN KEY (group_id) REFERENCES chat_groups(group_id)
                            ON DELETE CASCADE ON UPDATE CASCADE
                    ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci
                    """);

            createIndexIfMissing(stmt, "idx_messages_private_pair",
                    "CREATE INDEX idx_messages_private_pair ON messages (sender_id, receiver_id, timestamp)");
            createIndexIfMissing(stmt, "idx_messages_receiver_sender",
                    "CREATE INDEX idx_messages_receiver_sender ON messages (receiver_id, sender_id, timestamp)");
            createIndexIfMissing(stmt, "idx_messages_group_time",
                    "CREATE INDEX idx_messages_group_time ON messages (group_id, timestamp)");
            createIndexIfMissing(stmt, "idx_group_members_user",
                    "CREATE INDEX idx_group_members_user ON group_members (user_id)");
        }
    }

    private static void createIndexIfMissing(Statement stmt, String indexName, String ddl) throws SQLException {
        try {
            stmt.executeUpdate(ddl);
        } catch (SQLException ex) {
            // MySQL error 1061 = Duplicate key name (index already exists)
            if (ex.getErrorCode() != 1061) {
                throw ex;
            }
        }
    }

    /**
     * Converts {@code jdbc:mysql://host:port/dbname?params} to {@code jdbc:mysql://host:port/?params}
     * so {@code CREATE DATABASE IF NOT EXISTS} can execute before the schema exists.
     */
    static String stripDatabaseFromUrl(String jdbcUrl) {
        int schemeEnd = jdbcUrl.indexOf("://");
        if (schemeEnd < 0) {
            return jdbcUrl;
        }
        int pathStart = jdbcUrl.indexOf('/', schemeEnd + 3);
        if (pathStart < 0) {
            return jdbcUrl;
        }
        int queryStart = jdbcUrl.indexOf('?', pathStart);
        if (queryStart < 0) {
            return jdbcUrl.substring(0, pathStart + 1);
        }
        return jdbcUrl.substring(0, pathStart + 1) + jdbcUrl.substring(queryStart);
    }
}
