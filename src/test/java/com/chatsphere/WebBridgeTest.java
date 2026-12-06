package com.chatsphere;

import com.chatsphere.client.ChatClient;
import com.chatsphere.database.InMemoryChatRepository;
import com.chatsphere.protocol.Message;
import com.chatsphere.protocol.MessageType;
import com.chatsphere.server.ChatServer;
import com.chatsphere.web.WebBridgeServer;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Verifies HTTP static frontend serving and live RFC 6455 WebSocket-to-TCP bridging
 * between browser clients and native Java TCP clients through the central ChatServer.
 */
class WebBridgeTest {

    @Test
    void servesFrontendHtmlCssAndJsOverHttp() throws Exception {
        WebBridgeServer bridge = new WebBridgeServer(0, "127.0.0.1", 5000);
        bridge.start();
        try {
            int webPort = bridge.getActualPort();
            HttpClient http = HttpClient.newHttpClient();

            HttpResponse<String> html = http.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + webPort + "/")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, html.statusCode());
            assertTrue(html.body().contains("ChatSphere"));
            assertTrue(html.body().contains("/app.js"));

            HttpResponse<String> css = http.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + webPort + "/styles.css")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, css.statusCode());
            assertTrue(css.body().contains("--accent-blue"));

            HttpResponse<String> js = http.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + webPort + "/app.js")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(200, js.statusCode());
            assertTrue(js.body().contains("WebSocket"));

            HttpResponse<String> missing = http.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + webPort + "/../../etc/passwd")).GET().build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(404, missing.statusCode());
        } finally {
            bridge.stop();
        }
    }

    @Test
    void bridgesWebSocketClientToCentralTcpServerWithSwingDesktopPeer() throws Exception {
        ChatServer.configureLogging();
        ChatServer tcpServer = new ChatServer(0, 20, 20, new InMemoryChatRepository());
        tcpServer.start();
        int tcpPort = tcpServer.getActualPort();

        WebBridgeServer bridge = new WebBridgeServer(0, "127.0.0.1", tcpPort);
        bridge.start();
        int webPort = bridge.getActualPort();

        BlockingQueue<JsonObject> wsInbox = new LinkedBlockingQueue<>();
        BlockingQueue<Message> desktopInbox = new LinkedBlockingQueue<>();
        StringBuilder partialBuffer = new StringBuilder();

        WebSocket ws = HttpClient.newHttpClient().newWebSocketBuilder()
                .buildAsync(URI.create("ws://127.0.0.1:" + webPort + "/ws"), new WebSocket.Listener() {
                    @Override
                    public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
                        partialBuffer.append(data);
                        if (last) {
                            String raw = partialBuffer.toString();
                            partialBuffer.setLength(0);
                            wsInbox.offer(JsonParser.parseString(raw).getAsJsonObject());
                        }
                        webSocket.request(1);
                        return null;
                    }
                })
                .get(5, TimeUnit.SECONDS);

        try (ChatClient desktopClient = new ChatClient()) {
            // Expect initial BRIDGE_INFO event
            JsonObject info = pollType(wsInbox, "BRIDGE_INFO", null);
            assertNotNull(info);
            assertEquals(tcpPort, info.get("tcpPort").getAsInt());

            // Native TCP client connects and registers
            desktopClient.connect("127.0.0.1", tcpPort);
            desktopClient.addMessageListener(msg -> {
                if (msg.getType() == MessageType.PRIVATE_MESSAGE || msg.getType() == MessageType.GROUP_MESSAGE) {
                    desktopInbox.offer(msg);
                }
            });
            assertEquals(MessageType.SUCCESS, desktopClient.register("desktopuser", "Desk#123").getType());
            assertEquals(MessageType.SUCCESS, desktopClient.login("desktopuser", "Desk#123").getType());

            // WebSocket client registers over TCP bridge
            ws.sendText("""
                    {"type":"REGISTER","requestId":"r1","sender":"webuser","password":"Web#12345"}""", true).get();
            JsonObject regResp = pollType(wsInbox, "SUCCESS", "r1");
            assertNotNull(regResp);

            // WebSocket client logs in over TCP bridge
            ws.sendText("""
                    {"type":"LOGIN","requestId":"r2","sender":"webuser","password":"Web#12345"}""", true).get();
            JsonObject loginResp = pollType(wsInbox, "SUCCESS", "r2");
            assertNotNull(loginResp);
            assertEquals("webuser", loginResp.getAsJsonObject("currentUser").get("username").getAsString());

            // WebSocket user sends private message to desktop TCP client
            ws.sendText("""
                    {"type":"PRIVATE_MESSAGE","requestId":"r3","receiver":"desktopuser","content":"Hello from Browser!"}""", true).get();
            JsonObject pmAck = pollType(wsInbox, "DELIVERY_STATUS", "r3");
            assertNotNull(pmAck);
            assertEquals("DELIVERED", pmAck.get("deliveryStatus").getAsString());

            Message desktopReceived = desktopInbox.poll(3, TimeUnit.SECONDS);
            assertNotNull(desktopReceived);
            assertEquals("webuser", desktopReceived.getSender());
            assertEquals("Hello from Browser!", desktopReceived.getContent());

            // Desktop TCP client sends reply -> WebSocket user receives PRIVATE_MESSAGE push
            assertEquals("DELIVERED", desktopClient.sendPrivateMessage("webuser", "Hello from Swing!").getDeliveryStatus());
            JsonObject wsReceived = pollType(wsInbox, "PRIVATE_MESSAGE", null);
            assertNotNull(wsReceived);
            assertEquals("desktopuser", wsReceived.get("sender").getAsString());
            assertEquals("Hello from Swing!", wsReceived.get("content").getAsString());

            // WebSocket user creates group and broadcasts to desktop client
            ws.sendText("""
                    {"type":"CREATE_GROUP","requestId":"r4","groupName":"Web and Swing Room"}""", true).get();
            JsonObject grpCreated = pollType(wsInbox, "SUCCESS", "r4");
            assertNotNull(grpCreated);
            int groupId = grpCreated.get("groupId").getAsInt();
            assertEquals(MessageType.SUCCESS, desktopClient.joinGroup(groupId).getType());

            ws.sendText("""
                    {"type":"GROUP_MESSAGE","requestId":"r5","groupId":%d,"content":"Cross-platform group hi!"}"""
                    .formatted(groupId), true).get();
            JsonObject gmAck = pollType(wsInbox, "DELIVERY_STATUS", "r5");
            assertNotNull(gmAck);
            Message desktopGroupMsg = desktopInbox.poll(3, TimeUnit.SECONDS);
            assertNotNull(desktopGroupMsg);
            assertEquals("Cross-platform group hi!", desktopGroupMsg.getContent());

            // Logout cleanly
            ws.sendText("""
                    {"type":"LOGOUT","requestId":"r6"}""", true).get();
            JsonObject logoutResp = pollType(wsInbox, "SUCCESS", "r6");
            assertNotNull(logoutResp);
        } finally {
            try {
                ws.sendClose(WebSocket.NORMAL_CLOSURE, "done").get(2, TimeUnit.SECONDS);
            } catch (Exception ignored) {
            }
            bridge.stop();
            tcpServer.stop();
        }
    }

    private static JsonObject pollType(
            BlockingQueue<JsonObject> queue, String expectedType, String expectedReqId) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < deadline) {
            JsonObject item = queue.poll(300, TimeUnit.MILLISECONDS);
            if (item == null || !item.has("type")) {
                continue;
            }
            if (!expectedType.equals(item.get("type").getAsString())) {
                continue;
            }
            if (expectedReqId != null) {
                if (!item.has("requestId") || !expectedReqId.equals(item.get("requestId").getAsString())) {
                    continue;
                }
            }
            return item;
        }
        return null;
    }
}
