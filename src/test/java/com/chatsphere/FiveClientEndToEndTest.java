package com.chatsphere;

import com.chatsphere.client.ChatClient;
import com.chatsphere.client.MessageListener;
import com.chatsphere.database.DatabaseConnection;
import com.chatsphere.database.InMemoryChatRepository;
import com.chatsphere.database.MySqlChatRepository;
import com.chatsphere.gui.ContactPanel;
import com.chatsphere.gui.MessagePanel;
import com.chatsphere.gui.UiTheme;
import com.chatsphere.models.ChatMessage;
import com.chatsphere.models.User;
import com.chatsphere.protocol.Message;
import com.chatsphere.protocol.MessageType;
import com.chatsphere.server.ChatServer;
import org.junit.jupiter.api.Test;

import java.awt.GraphicsEnvironment;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stage 8 full-scenario test suite verifying 5 simultaneous TCP clients,
 * private & group messaging, disconnect/reconnect presence, history recovery,
 * server shutdown, Swing component creation, and optional live MySQL persistence.
 */
class FiveClientEndToEndTest {

    @Test
    void fullTwelveStepFiveClientScenario() throws Exception {
        ChatServer.configureLogging();
        // 1. Start the central TCP server
        ChatServer server = new ChatServer(0, 25, 25, new InMemoryChatRepository());
        server.start();
        int port = server.getActualPort();

        BlockingQueue<Message> bobPrivateQueue = new LinkedBlockingQueue<>();
        BlockingQueue<Message> aliceGroupQueue = new LinkedBlockingQueue<>();
        BlockingQueue<Message> charlieGroupQueue = new LinkedBlockingQueue<>();
        BlockingQueue<Message> dianaGroupQueue = new LinkedBlockingQueue<>();
        BlockingQueue<Message> ethanGroupQueue = new LinkedBlockingQueue<>();
        BlockingQueue<Message> aliceStatusQueue = new LinkedBlockingQueue<>();
        CountDownLatch aliceDisconnectLatch = new CountDownLatch(1);

        ChatClient c1 = new ChatClient();
        ChatClient c2 = new ChatClient();
        ChatClient c3 = new ChatClient();
        ChatClient c4 = new ChatClient();
        ChatClient c5 = new ChatClient();
        ChatClient c5Reconnect = new ChatClient();

        try {
            // 2 & 3. Connect at least five clients and register five different users
            c1.connect("127.0.0.1", port);
            c2.connect("127.0.0.1", port);
            c3.connect("127.0.0.1", port);
            c4.connect("127.0.0.1", port);
            c5.connect("127.0.0.1", port);

            assertEquals(MessageType.SUCCESS, c1.register("alice", "Alice#123").getType());
            assertEquals(MessageType.SUCCESS, c2.register("bob", "Bob#12345").getType());
            assertEquals(MessageType.SUCCESS, c3.register("charlie", "Char#1234").getType());
            assertEquals(MessageType.SUCCESS, c4.register("diana", "Diana#123").getType());
            assertEquals(MessageType.SUCCESS, c5.register("ethan", "Ethan#123").getType());

            c1.addMessageListener(new MessageListener() {
                @Override
                public void onMessageReceived(Message msg) {
                    if (msg.getType() == MessageType.GROUP_MESSAGE) {
                        aliceGroupQueue.offer(msg);
                    } else if (msg.getType() == MessageType.STATUS_UPDATE) {
                        aliceStatusQueue.offer(msg);
                    }
                }

                @Override
                public void onConnectionLost(String reason) {
                    aliceDisconnectLatch.countDown();
                }
            });
            c2.addMessageListener(msg -> {
                if (msg.getType() == MessageType.PRIVATE_MESSAGE) {
                    bobPrivateQueue.offer(msg);
                }
            });
            c3.addMessageListener(msg -> {
                if (msg.getType() == MessageType.GROUP_MESSAGE) {
                    charlieGroupQueue.offer(msg);
                }
            });
            c4.addMessageListener(msg -> {
                if (msg.getType() == MessageType.GROUP_MESSAGE) {
                    dianaGroupQueue.offer(msg);
                }
            });
            c5.addMessageListener(msg -> {
                if (msg.getType() == MessageType.GROUP_MESSAGE) {
                    ethanGroupQueue.offer(msg);
                }
            });

            // 4. Login from five different client connections
            assertEquals(MessageType.SUCCESS, c1.login("alice", "Alice#123").getType());
            assertEquals(MessageType.SUCCESS, c2.login("bob", "Bob#12345").getType());
            assertEquals(MessageType.SUCCESS, c3.login("charlie", "Char#1234").getType());
            assertEquals(MessageType.SUCCESS, c4.login("diana", "Diana#123").getType());
            assertEquals(MessageType.SUCCESS, c5.login("ethan", "Ethan#123").getType());

            assertEquals(5, server.getServerManager().getOnlineUserCount());

            // 5. Send private messages & 7. Verify message delivery
            Message pmAck = c1.sendPrivateMessage("bob", "Hello Bob from Alice!");
            assertEquals("DELIVERED", pmAck.getDeliveryStatus());
            Message bobReceived = bobPrivateQueue.poll(3, TimeUnit.SECONDS);
            assertNotNull(bobReceived);
            assertEquals("alice", bobReceived.getSender());
            assertEquals("Hello Bob from Alice!", bobReceived.getContent());

            // 6. Create group, join remaining 4 users, send group messages & 7. verify delivery
            Message groupCreated = c1.createGroup("CN Mini Project");
            assertEquals(MessageType.SUCCESS, groupCreated.getType());
            int groupId = groupCreated.getGroupId();

            assertEquals(MessageType.SUCCESS, c2.joinGroup(groupId).getType());
            assertEquals(MessageType.SUCCESS, c3.joinGroup(groupId).getType());
            assertEquals(MessageType.SUCCESS, c4.joinGroup(groupId).getType());
            assertEquals(MessageType.SUCCESS, c5.joinGroup(groupId).getType());

            Message gmAck = c2.sendGroupMessage(groupId, "Team sync at 7 PM!");
            assertEquals("DELIVERED", gmAck.getDeliveryStatus());

            assertEquals("Team sync at 7 PM!", aliceGroupQueue.poll(3, TimeUnit.SECONDS).getContent());
            assertEquals("Team sync at 7 PM!", charlieGroupQueue.poll(3, TimeUnit.SECONDS).getContent());
            assertEquals("Team sync at 7 PM!", dianaGroupQueue.poll(3, TimeUnit.SECONDS).getContent());
            assertEquals("Team sync at 7 PM!", ethanGroupQueue.poll(3, TimeUnit.SECONDS).getContent());

            // Drain earlier status updates before testing disconnect
            aliceStatusQueue.clear();

            // 8. Disconnect one client (ethan) & 9. Verify offline status
            c5.close();

            Message offlineUpdate = pollStatusFor(aliceStatusQueue, "ethan", "OFFLINE");
            assertNotNull(offlineUpdate);
            assertEquals(4, server.getServerManager().getOnlineUserCount());

            List<User> userList = c1.requestUserList().getUsers();
            User ethanStatus = userList.stream()
                    .filter(u -> "ethan".equals(u.getUsername()))
                    .findFirst()
                    .orElseThrow();
            assertFalse(ethanStatus.isOnline());
            assertTrue(ethanStatus.getLastSeen() > 0);

            // Send offline PM & group message while ethan is disconnected
            Message offlinePmAck = c1.sendPrivateMessage("ethan", "Offline note for Ethan");
            assertEquals("SENT", offlinePmAck.getDeliveryStatus());
            assertEquals("DELIVERED", c3.sendGroupMessage(groupId, "Minutes posted!").getDeliveryStatus());

            // 10. Reconnect the client & 11. Verify chat history
            c5Reconnect.connect("127.0.0.1", port);
            assertEquals(MessageType.SUCCESS, c5Reconnect.login("ethan", "Ethan#123").getType());
            assertEquals(5, server.getServerManager().getOnlineUserCount());

            List<ChatMessage> ethanPmHistory = c5Reconnect.requestPrivateHistory("alice").getHistory();
            assertEquals(1, ethanPmHistory.size());
            assertEquals("Offline note for Ethan", ethanPmHistory.get(0).getMessageContent());

            List<ChatMessage> ethanGroupHistory = c5Reconnect.requestGroupHistory(groupId).getHistory();
            assertEquals(2, ethanGroupHistory.size());
            assertEquals("Team sync at 7 PM!", ethanGroupHistory.get(0).getMessageContent());
            assertEquals("Minutes posted!", ethanGroupHistory.get(1).getMessageContent());

            // 12. Test graceful server shutdown
            server.stop();
            assertFalse(server.isRunning());
            assertEquals(0, server.getServerManager().getConnectedClientCount());
            assertTrue(aliceDisconnectLatch.await(3, TimeUnit.SECONDS));
        } finally {
            c1.close();
            c2.close();
            c3.close();
            c4.close();
            c5.close();
            c5Reconnect.close();
            server.stop();
        }
    }

    @Test
    void swingPanelsAndThemeFormattersWorkSafely() {
        assertEquals("Offline", UiTheme.formatLastSeen(0));
        assertFalse(UiTheme.formatTime(System.currentTimeMillis()).isEmpty());
        if (!GraphicsEnvironment.isHeadless()) {
            ContactPanel contacts = new ContactPanel("alice", u -> {}, g -> {}, () -> {}, () -> {});
            MessagePanel messages = new MessagePanel("alice", text -> {}, () -> {});
            assertNotNull(contacts);
            assertNotNull(messages);
        }
    }

    @Test
    void databaseConnectionHandlesUrlAndFailureCleanly() {
        DatabaseConnection badConn = new DatabaseConnection(
                "jdbc:mysql://127.0.0.1:1/chatsphere_db?connectTimeout=500&socketTimeout=500",
                "root",
                "");
        assertThrows(SQLException.class, badConn::initializeSchema);

        MySqlChatRepository repo = new MySqlChatRepository(badConn);
        assertThrows(IllegalStateException.class, repo::listAllUsers);
    }

    private static Message pollStatusFor(
            BlockingQueue<Message> queue, String username, String expectedAction) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < deadline) {
            Message msg = queue.poll(300, TimeUnit.MILLISECONDS);
            if (msg != null
                    && username.equalsIgnoreCase(msg.getSender())
                    && expectedAction.equalsIgnoreCase(msg.getAction())) {
                return msg;
            }
        }
        return null;
    }
}
