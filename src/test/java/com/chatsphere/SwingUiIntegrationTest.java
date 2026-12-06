package com.chatsphere;

import com.chatsphere.client.ChatClient;
import com.chatsphere.database.InMemoryChatRepository;
import com.chatsphere.gui.ChatFrame;
import com.chatsphere.gui.ContactPanel;
import com.chatsphere.gui.LoginFrame;
import com.chatsphere.gui.MessagePanel;
import com.chatsphere.gui.RegisterFrame;
import com.chatsphere.models.ChatGroup;
import com.chatsphere.models.ChatMessage;
import com.chatsphere.models.User;
import com.chatsphere.protocol.Message;
import com.chatsphere.protocol.MessageType;
import com.chatsphere.server.ChatServer;
import org.junit.jupiter.api.Test;

import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JList;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsEnvironment;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

/**
 * Verifies Swing UI layout geometry, button wiring, non-stretched message bubbles,
 * and live ChatFrame TCP dashboard integration.
 */
class SwingUiIntegrationTest {

    @Test
    void loginAndRegisterFramesRenderWithoutButtonClipping() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop toolkit");

        SwingUtilities.invokeAndWait(() -> {
            LoginFrame login = new LoginFrame("alice", "127.0.0.1", 5000);
            try {
                login.addNotify();
                login.validate();

                List<JButton> buttons = findAll(login.getContentPane(), JButton.class);
                assertTrue(buttons.stream().anyMatch(b -> "Sign In".equals(b.getText())));
                assertTrue(buttons.stream().anyMatch(b -> "Create an Account".equals(b.getText())));
                for (JButton btn : buttons) {
                    if (btn.isVisible() && btn.getText() != null && !btn.getText().isEmpty()) {
                        Rectangle r = SwingUtilities.convertRectangle(btn.getParent(), btn.getBounds(), login.getContentPane());
                        assertTrue(r.width > 80 && r.height >= 30, "Button clipped: " + btn.getText() + " -> " + r);
                        assertTrue(r.y + r.height <= login.getContentPane().getHeight(),
                                "Button overflows bottom: " + btn.getText());
                    }
                }

                List<JCheckBox> checks = findAll(login.getContentPane(), JCheckBox.class);
                assertEquals(1, checks.size());
                assertTrue(checks.get(0).getActionListeners().length > 0);
                JPasswordField loginPass = findAll(login.getContentPane(), JPasswordField.class).get(0);
                assertFalse(loginPass.getEchoChar() == (char) 0);
                checks.get(0).doClick();
                assertEquals((char) 0, loginPass.getEchoChar());
                checks.get(0).doClick();
                assertFalse(loginPass.getEchoChar() == (char) 0);
            } finally {
                login.dispose();
            }

            RegisterFrame register = new RegisterFrame("127.0.0.1", 5000);
            try {
                register.addNotify();
                register.validate();

                List<JButton> buttons = findAll(register.getContentPane(), JButton.class);
                assertTrue(buttons.stream().anyMatch(b -> "Create Account".equals(b.getText())));
                assertTrue(buttons.stream().anyMatch(b -> "Back to Sign In".equals(b.getText())));
                for (JButton btn : buttons) {
                    if (btn.isVisible() && btn.getText() != null && !btn.getText().isEmpty()) {
                        Rectangle r = SwingUtilities.convertRectangle(btn.getParent(), btn.getBounds(), register.getContentPane());
                        assertTrue(r.width > 80 && r.height >= 30, "Button clipped: " + btn.getText() + " -> " + r);
                        assertTrue(r.y + r.height <= register.getContentPane().getHeight(),
                                "Button overflows bottom: " + btn.getText());
                    }
                }

                List<JCheckBox> checks = findAll(register.getContentPane(), JCheckBox.class);
                assertEquals(1, checks.size());
                assertTrue(checks.get(0).getActionListeners().length > 0);
                List<JPasswordField> regPasswords = findAll(register.getContentPane(), JPasswordField.class);
                assertEquals(2, regPasswords.size());
                checks.get(0).doClick();
                assertEquals((char) 0, regPasswords.get(0).getEchoChar());
                assertEquals((char) 0, regPasswords.get(1).getEchoChar());
            } finally {
                register.dispose();
            }
        });
    }

    @Test
    void messageBubblesStayCompactWithoutVerticalStretching() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop toolkit");

        SwingUtilities.invokeAndWait(() -> {
            MessagePanel panel = new MessagePanel("alice", text -> {}, () -> {}, () -> {});
            panel.setSize(700, 600);
            panel.setConversationHeader("bob", "Online", false, true, true);

            long now = System.currentTimeMillis();
            List<ChatMessage> msgs = List.of(
                    new ChatMessage(1L, 1, "alice", 2, "bob", null, null, "Hello Bob!", now - 5000, "DELIVERED"),
                    new ChatMessage(2L, 2, "bob", 1, "alice", null, null, "Hey Alice!\nGood to see you.", now, "DELIVERED")
            );
            panel.setMessages(msgs, false);
            panel.doLayout();
            panel.validate();

            List<JScrollPane> scrolls = findAll(panel, JScrollPane.class);
            JScrollPane msgScroll = scrolls.get(0);
            Component container = msgScroll.getViewport().getView();
            ((Container) container).doLayout();

            for (Component child : ((Container) container).getComponents()) {
                assertTrue(child.getHeight() < 140,
                        "Message component stretched vertically: height=" + child.getHeight()
                                + " class=" + child.getClass().getSimpleName());
            }

            // Group mode toggles Members button visibility
            panel.setConversationHeader("Lab", "Group • 2 members", true, true, true);
            List<JButton> buttons = findAll(panel, JButton.class);
            JButton membersBtn = buttons.stream()
                    .filter(b -> "Members".equals(b.getText()))
                    .findFirst()
                    .orElseThrow();
            assertTrue(membersBtn.isVisible());
            JButton sendBtn = buttons.stream()
                    .filter(b -> "Send".equals(b.getText()))
                    .findFirst()
                    .orElseThrow();
            assertTrue(sendBtn.isEnabled());
        });
    }

    @Test
    void chatFrameDashboardWiresTcpContactsGroupsMessagingAndHistory() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Requires desktop toolkit");

        ChatServer.configureLogging();
        ChatServer server = new ChatServer(0, 15, 15, new InMemoryChatRepository());
        server.start();
        int port = server.getActualPort();

        ChatClient aliceClient = new ChatClient();
        ChatClient bobClient = new ChatClient();
        AtomicReference<ChatFrame> aliceFrameRef = new AtomicReference<>();

        try {
            aliceClient.connect("127.0.0.1", port);
            bobClient.connect("127.0.0.1", port);

            assertEquals(MessageType.SUCCESS, aliceClient.register("alice", "Alice#123").getType());
            assertEquals(MessageType.SUCCESS, bobClient.register("bob", "Bob#12345").getType());

            Message aliceLogin = aliceClient.login("alice", "Alice#123");
            assertEquals(MessageType.SUCCESS, aliceLogin.getType());
            assertEquals(MessageType.SUCCESS, bobClient.login("bob", "Bob#12345").getType());

            SwingUtilities.invokeAndWait(() -> {
                ChatFrame frame = new ChatFrame(aliceClient, aliceLogin, "127.0.0.1", port);
                frame.addNotify();
                frame.validate();
                aliceFrameRef.set(frame);
            });

            ChatFrame frame = aliceFrameRef.get();
            assertNotNull(frame);

            // Bob sends a real-time TCP private message to Alice
            assertEquals("DELIVERED", bobClient.sendPrivateMessage("alice", "Live Swing test!").getDeliveryStatus());
            awaitEdtCondition(() -> findAll(frame.getContentPane(), JList.class).get(0).getModel().getSize() == 1);

            SwingUtilities.invokeAndWait(() -> {
                ContactPanel contactPanel = findAll(frame.getContentPane(), ContactPanel.class).get(0);
                List<JList> lists = findAll(contactPanel, JList.class);
                assertFalse(lists.isEmpty());
                JList<?> userList = lists.get(0);
                assertEquals(1, userList.getModel().getSize());
                User listedBob = (User) userList.getModel().getElementAt(0);
                assertEquals("bob", listedBob.getUsername());
                assertTrue(listedBob.isOnline());

                // Select Bob in the ContactPanel to open private conversation and load history
                userList.setSelectedIndex(0);

                List<JButton> buttons = findAll(frame.getContentPane(), JButton.class);
                assertTrue(buttons.stream().anyMatch(b -> "Logout".equals(b.getText()) && b.isEnabled()));
                assertTrue(buttons.stream().anyMatch(b -> "+ New Group".equals(b.getText()) && b.isEnabled()));
                assertTrue(buttons.stream().anyMatch(b -> "Refresh History".equals(b.getText()) && b.isEnabled()));
                assertTrue(buttons.stream().anyMatch(b -> "Send".equals(b.getText()) && b.isEnabled()));

                // Type and send reply via UI Send button (pick the editable composer JTextArea)
                MessagePanel msgPanel = findAll(frame.getContentPane(), MessagePanel.class).get(0);
                JTextArea input = findAll(msgPanel, JTextArea.class).stream()
                        .filter(JTextArea::isEditable)
                        .findFirst()
                        .orElseThrow();
                input.setText("Reply from ChatFrame!");
                JButton sendBtn = buttons.stream().filter(b -> "Send".equals(b.getText())).findFirst().orElseThrow();
                sendBtn.doClick();
                assertEquals("", input.getText(), "triggerSend did not clear inputArea!");
            });

            awaitCondition(() -> {
                try {
                    return bobClient.requestPrivateHistory("alice").getHistory().size() == 2;
                } catch (Exception ex) {
                    return false;
                }
            });
            List<ChatMessage> history = bobClient.requestPrivateHistory("alice").getHistory();
            assertEquals(2, history.size());
            assertEquals("Live Swing test!", history.get(0).getMessageContent());
            assertEquals("Reply from ChatFrame!", history.get(1).getMessageContent());

            // Verify group list synchronization in UI
            Message grp = bobClient.createGroup("Swing Verification Room");
            assertEquals(MessageType.SUCCESS, grp.getType());
            awaitEdtCondition(() -> findAll(frame.getContentPane(), JList.class).get(1).getModel().getSize() == 1);

            SwingUtilities.invokeAndWait(() -> {
                ContactPanel contactPanel = findAll(frame.getContentPane(), ContactPanel.class).get(0);
                JList<?> groupList = findAll(contactPanel, JList.class).get(1);
                assertEquals(1, groupList.getModel().getSize());
                ChatGroup group = (ChatGroup) groupList.getModel().getElementAt(0);
                assertEquals("Swing Verification Room", group.getGroupName());
                assertFalse(group.isJoined());

                // Search filter works
                JTextField search = findAll(contactPanel, JTextField.class).get(0);
                search.setText("nonexistent");
                assertEquals(0, findAll(contactPanel, JList.class).get(0).getModel().getSize());
                assertEquals(0, groupList.getModel().getSize());
                search.setText("");
                assertEquals(1, findAll(contactPanel, JList.class).get(0).getModel().getSize());
                assertEquals(1, groupList.getModel().getSize());
            });
        } finally {
            ChatFrame frame = aliceFrameRef.get();
            if (frame != null) {
                SwingUtilities.invokeAndWait(frame::dispose);
            }
            aliceClient.close();
            bobClient.close();
            server.stop();
        }
    }

    private static void awaitEdtCondition(BooleanSupplier condition) throws Exception {
        awaitCondition(() -> {
            AtomicBoolean result = new AtomicBoolean(false);
            try {
                SwingUtilities.invokeAndWait(() -> result.set(condition.getAsBoolean()));
            } catch (Exception ignored) {
                return false;
            }
            return result.get();
        });
    }

    private static void awaitCondition(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 4000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(40);
        }
        assertTrue(condition.getAsBoolean(), "Condition did not become true within timeout");
    }

    private static <T extends Component> List<T> findAll(Container root, Class<T> type) {
        List<T> found = new ArrayList<>();
        for (Component child : root.getComponents()) {
            if (type.isInstance(child)) {
                found.add(type.cast(child));
            }
            if (child instanceof Container sub) {
                found.addAll(findAll(sub, type));
            }
        }
        return found;
    }
}
