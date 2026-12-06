package com.chatsphere;

import com.chatsphere.client.ChatClient;
import com.chatsphere.client.MessageListener;
import com.chatsphere.database.InMemoryChatRepository;
import com.chatsphere.models.ChatMessage;
import com.chatsphere.models.User;
import com.chatsphere.protocol.Message;
import com.chatsphere.protocol.MessageType;
import com.chatsphere.protocol.ProtocolCodec;
import com.chatsphere.server.ChatServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Stages 2-4 tests: validates framed TCP protocol parsing, authentication,
 * private messaging, group messaging, security checks, and graceful shutdown.
 */
class NetworkingAndRoutingTest {

    private ChatServer server;
    private int port;

    @BeforeEach
    void setUp() throws IOException {
        ChatServer.configureLogging();
        server = new ChatServer(0, 20, 20, new InMemoryChatRepository());
        server.start();
        port = server.getActualPort();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void protocolFramingHandlesCoalescedAndPartialTcpReads() throws IOException {
        ByteArrayOutputStream outBytes = new ByteArrayOutputStream();
        DataOutputStream dos = new DataOutputStream(outBytes);

        Message m1 = Message.withNewRequestId(MessageType.PRIVATE_MESSAGE);
        m1.setSender("alice");
        m1.setReceiver("bob");
        m1.setContent("Line 1\nLine 2 with UTF-8: नमस्ते 🚀");

        Message m2 = Message.withNewRequestId(MessageType.GROUP_MESSAGE);
        m2.setSender("bob");
        m2.setGroupId(7);
        m2.setContent("Second coalesced frame");

        ProtocolCodec.writeFrame(dos, m1);
        ProtocolCodec.writeFrame(dos, m2);
        byte[] raw = outBytes.toByteArray();

        // Wrap bytes in an InputStream that yields at most 3 bytes per read() call
        InputStream fragmentedStream = new InputStream() {
            private final ByteArrayInputStream delegate = new ByteArrayInputStream(raw);

            @Override
            public int read() {
                return delegate.read();
            }

            @Override
            public int read(byte[] b, int off, int len) {
                int chunk = Math.min(len, 3);
                return delegate.read(b, off, chunk);
            }
        };

        DataInputStream dis = new DataInputStream(fragmentedStream);
        Message decoded1 = ProtocolCodec.readFrame(dis);
        Message decoded2 = ProtocolCodec.readFrame(dis);

        assertEquals(MessageType.PRIVATE_MESSAGE, decoded1.getType());
        assertEquals("Line 1\nLine 2 with UTF-8: नमस्ते 🚀", decoded1.getContent());
        assertEquals(MessageType.GROUP_MESSAGE, decoded2.getType());
        assertEquals(7, decoded2.getGroupId());
        assertEquals("Second coalesced frame", decoded2.getContent());
    }

    @Test
    void protocolCodecRejectsInvalidFrames() throws IOException {
        ByteArrayOutputStream badLength = new ByteArrayOutputStream();
        new DataOutputStream(badLength).writeInt(-5);
        assertThrows(IOException.class, () ->
                ProtocolCodec.readFrame(new DataInputStream(new ByteArrayInputStream(badLength.toByteArray()))));

        assertThrows(IOException.class, () -> ProtocolCodec.fromJson("{not-valid-json"));
        assertThrows(IOException.class, () -> ProtocolCodec.fromJson("{\"content\":\"missing type\"}"));
    }

    @Test
    void registrationLoginValidationAndLogoutFlow() throws Exception {
        try (ChatClient client = new ChatClient();
             ChatClient secondClient = new ChatClient()) {
            client.connect("127.0.0.1", port);
            secondClient.connect("127.0.0.1", port);

            // Invalid username & weak password rejected
            assertEquals(MessageType.ERROR, client.register("ab", "Pass123").getType());
            assertEquals(MessageType.ERROR, client.register("alice", "123").getType());

            // Valid registration
            Message regOk = client.register("alice", "Secret#123");
            assertEquals(MessageType.SUCCESS, regOk.getType());

            // Duplicate username rejected (case-insensitive)
            assertEquals(MessageType.ERROR, client.register("Alice", "Another#123").getType());

            // Wrong password rejected
            assertEquals(MessageType.ERROR, client.login("alice", "WrongPass").getType());

            // Valid login succeeds
            Message loginOk = client.login("alice", "Secret#123");
            assertEquals(MessageType.SUCCESS, loginOk.getType());
            assertNotNull(client.getCurrentUser());
            assertEquals("alice", client.getCurrentUser().getUsername());

            // Duplicate simultaneous login rejected
            assertEquals(MessageType.ERROR, secondClient.login("alice", "Secret#123").getType());

            // Logout updates presence and allows logging in from second client
            assertEquals(MessageType.SUCCESS, client.logout().getType());
            assertEquals(MessageType.SUCCESS, secondClient.login("alice", "Secret#123").getType());
        }
    }

    @Test
    void privateMessagingOfflineDeliveryAndHistoryIsolation() throws Exception {
        BlockingQueue<Message> bobInbox = new LinkedBlockingQueue<>();

        try (ChatClient alice = new ChatClient();
             ChatClient bob = new ChatClient();
             ChatClient charlie = new ChatClient();
             ChatClient eve = new ChatClient()) {

            alice.connect("127.0.0.1", port);
            bob.connect("127.0.0.1", port);
            charlie.connect("127.0.0.1", port);
            eve.connect("127.0.0.1", port);

            bob.addMessageListener(msg -> {
                if (msg.getType() == MessageType.PRIVATE_MESSAGE) {
                    bobInbox.offer(msg);
                }
            });

            alice.register("alice", "Password@1");
            bob.register("bob", "Password@2");
            charlie.register("charlie", "Password@3");
            eve.register("eve", "Password@4");

            alice.login("alice", "Password@1");
            bob.login("bob", "Password@2");
            eve.login("eve", "Password@4");

            // Online private message
            Message ackOnline = alice.sendPrivateMessage("bob", "Hi Bob over TCP!");
            assertEquals(MessageType.DELIVERY_STATUS, ackOnline.getType());
            assertEquals("DELIVERED", ackOnline.getDeliveryStatus());

            Message receivedByBob = bobInbox.poll(3, TimeUnit.SECONDS);
            assertNotNull(receivedByBob);
            assertEquals("alice", receivedByBob.getSender());
            assertEquals("Hi Bob over TCP!", receivedByBob.getContent());

            // Offline private message (charlie not logged in yet)
            Message ackOffline = alice.sendPrivateMessage("charlie", "Hey Charlie, read when online!");
            assertEquals("SENT", ackOffline.getDeliveryStatus());

            // Charlie logs in and loads private history with Alice
            charlie.login("charlie", "Password@3");
            Message charlieHistory = charlie.requestPrivateHistory("alice");
            assertEquals(MessageType.CHAT_HISTORY, charlieHistory.getType());
            assertEquals(1, charlieHistory.getHistory().size());
            assertEquals("Hey Charlie, read when online!", charlieHistory.getHistory().get(0).getMessageContent());

            // Security check: Eve requesting history with Bob cannot see Alice<->Bob messages
            Message eveHistory = eve.requestPrivateHistory("bob");
            assertEquals(MessageType.CHAT_HISTORY, eveHistory.getType());
            assertTrue(eveHistory.getHistory().isEmpty());
        }
    }

    @Test
    void groupCreationMembershipBroadcastAndAuthorization() throws Exception {
        BlockingQueue<Message> bobGroupInbox = new LinkedBlockingQueue<>();
        BlockingQueue<Message> daveGroupInbox = new LinkedBlockingQueue<>();

        try (ChatClient alice = new ChatClient();
             ChatClient bob = new ChatClient();
             ChatClient dave = new ChatClient()) {

            alice.connect("127.0.0.1", port);
            bob.connect("127.0.0.1", port);
            dave.connect("127.0.0.1", port);

            bob.addMessageListener(msg -> {
                if (msg.getType() == MessageType.GROUP_MESSAGE) {
                    bobGroupInbox.offer(msg);
                }
            });
            dave.addMessageListener(msg -> {
                if (msg.getType() == MessageType.GROUP_MESSAGE) {
                    daveGroupInbox.offer(msg);
                }
            });

            alice.register("alice", "Password@1");
            bob.register("bob", "Password@2");
            dave.register("dave", "Password@3");

            alice.login("alice", "Password@1");
            bob.login("bob", "Password@2");
            dave.login("dave", "Password@3");

            Message created = alice.createGroup("Networks Lab");
            assertEquals(MessageType.SUCCESS, created.getType());
            int groupId = created.getGroupId();

            // Bob joins, Dave does not
            Message joined = bob.joinGroup(groupId);
            assertEquals(MessageType.SUCCESS, joined.getType());
            assertNotNull(joined.getGroups());
            assertTrue(joined.getGroups().stream()
                    .filter(g -> g.getGroupId() == groupId)
                    .findFirst()
                    .map(g -> g.getMemberUsernames().contains("alice") && g.getMemberUsernames().contains("bob"))
                    .orElse(false));

            // Dave cannot send or read history without joining
            assertEquals(MessageType.ERROR, dave.sendGroupMessage(groupId, "Intruder!").getType());
            assertEquals(MessageType.ERROR, dave.requestGroupHistory(groupId).getType());

            // Alice sends group message -> Bob receives it, Dave does not
            Message groupAck = alice.sendGroupMessage(groupId, "Welcome to Networks Lab!");
            assertEquals(MessageType.DELIVERY_STATUS, groupAck.getType());
            assertEquals("DELIVERED", groupAck.getDeliveryStatus());

            Message bobMsg = bobGroupInbox.poll(3, TimeUnit.SECONDS);
            assertNotNull(bobMsg);
            assertEquals("alice", bobMsg.getSender());
            assertEquals("Welcome to Networks Lab!", bobMsg.getContent());

            assertEquals(null, daveGroupInbox.poll(300, TimeUnit.MILLISECONDS));

            // Bob fetches group history
            List<ChatMessage> history = bob.requestGroupHistory(groupId).getHistory();
            assertEquals(1, history.size());
            assertEquals("Welcome to Networks Lab!", history.get(0).getMessageContent());
        }
    }

    @Test
    void disconnectUpdatesPresenceAndLastSeenAndShutdownClosesGracefully() throws Exception {
        BlockingQueue<Message> aliceStatusEvents = new LinkedBlockingQueue<>();

        ChatClient alice = new ChatClient();
        ChatClient bob = new ChatClient();
        try {
            alice.connect("127.0.0.1", port);
            bob.connect("127.0.0.1", port);

            alice.addMessageListener(new MessageListener() {
                @Override
                public void onMessageReceived(Message message) {
                    if (message.getType() == MessageType.STATUS_UPDATE) {
                        aliceStatusEvents.offer(message);
                    }
                }
            });

            alice.register("alice", "Password@1");
            bob.register("bob", "Password@2");

            alice.login("alice", "Password@1");
            bob.login("bob", "Password@2");

            Message onlineEvent = aliceStatusEvents.poll(3, TimeUnit.SECONDS);
            assertNotNull(onlineEvent);
            assertEquals("ONLINE", onlineEvent.getAction());
            assertEquals("bob", onlineEvent.getSender());

            // Abruptly close Bob's TCP socket
            bob.close();

            Message offlineEvent = aliceStatusEvents.poll(3, TimeUnit.SECONDS);
            assertNotNull(offlineEvent);
            assertEquals("OFFLINE", offlineEvent.getAction());
            assertEquals("bob", offlineEvent.getSender());

            // Verify user list reflects Bob offline with non-zero lastSeen
            List<User> users = alice.requestUserList().getUsers();
            User bobEntry = users.stream()
                    .filter(u -> "bob".equals(u.getUsername()))
                    .findFirst()
                    .orElseThrow();
            assertFalse(bobEntry.isOnline());
            assertTrue(bobEntry.getLastSeen() > 0);
        } finally {
            alice.close();
            bob.close();
        }
    }
}
