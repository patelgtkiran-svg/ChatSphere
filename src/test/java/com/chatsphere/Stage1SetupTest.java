package com.chatsphere;

import com.chatsphere.config.ConfigManager;
import com.google.gson.Gson;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.mindrot.jbcrypt.BCrypt;

import java.net.ServerSocket;
import java.net.Socket;
import java.util.concurrent.ExecutorService;
import javax.swing.SwingUtilities;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage 1 verification tests: validates Maven project configuration,
 * resource loading, and required library dependencies.
 */
class Stage1SetupTest {

    @Test
    void loadsDefaultConfigurationProperties() {
        ConfigManager config = new ConfigManager();
        assertEquals("ChatSphere", config.getAppName());
        assertEquals("1.0.0", config.getAppVersion());
        assertEquals("127.0.0.1", config.getServerHost());
        assertEquals(5000, config.getServerPort());
        assertTrue(config.getServerMaxThreads() >= 5);
        assertTrue(config.getServerSocketBacklog() >= 5);
        assertTrue(config.getDbUrl().contains("chatsphere_db"));
    }

    @Test
    void verifiesGsonUtf8Serialization() {
        Gson gson = new Gson();
        JsonObject payload = new JsonObject();
        payload.addProperty("type", "PRIVATE_MESSAGE");
        payload.addProperty("content", "Hello ChatSphere! नमस्ते 🚀");

        String json = gson.toJson(payload);
        JsonObject decoded = gson.fromJson(json, JsonObject.class);

        assertEquals("PRIVATE_MESSAGE", decoded.get("type").getAsString());
        assertEquals("Hello ChatSphere! नमस्ते 🚀", decoded.get("content").getAsString());
    }

    @Test
    void verifiesBcryptHashingAndVerification() {
        String rawPassword = "StrongPassword#2026";
        String hashed = BCrypt.hashpw(rawPassword, BCrypt.gensalt(10));

        assertNotNull(hashed);
        assertNotEquals(rawPassword, hashed);
        assertTrue(BCrypt.checkpw(rawPassword, hashed));
        assertFalse(BCrypt.checkpw("WrongPassword", hashed));
    }

    @Test
    void verifiesMySqlJdbcDriverIsOnClasspath() {
        assertDoesNotThrow(() -> Class.forName("com.mysql.cj.jdbc.Driver"));
    }

    @Test
    void verifiesCoreNetworkingAndSwingApisAvailable() {
        assertNotNull(ServerSocket.class);
        assertNotNull(Socket.class);
        assertNotNull(ExecutorService.class);
        assertNotNull(SwingUtilities.class);
    }
}
