package com.chatsphere.gui;

import com.chatsphere.client.ChatClient;
import com.chatsphere.client.MessageListener;
import com.chatsphere.models.ChatGroup;
import com.chatsphere.models.ChatMessage;
import com.chatsphere.models.User;
import com.chatsphere.protocol.Message;
import com.chatsphere.protocol.MessageType;

import javax.swing.BorderFactory;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Main ChatSphere desktop messaging dashboard hosting the contact/group sidebar,
 * real-time message bubble area, presence toast bar, and TCP listener wiring.
 */
public class ChatFrame extends JFrame implements MessageListener {

    private final ChatClient chatClient;
    private final String serverHost;
    private final int serverPort;
    private final User currentUser;

    private final ContactPanel contactPanel;
    private final MessagePanel messagePanel;
    private final JLabel statusBarLabel = new JLabel("Connected to ChatSphere TCP Server");

    private final Map<String, List<ChatMessage>> privateChats = new ConcurrentHashMap<>();
    private final Map<Integer, List<ChatMessage>> groupChats = new ConcurrentHashMap<>();
    private final AtomicLong tempIdCounter = new AtomicLong(-1);

    private List<User> latestUsers = new ArrayList<>();
    private List<ChatGroup> latestGroups = new ArrayList<>();

    private String activePeerUsername;
    private Integer activeGroupId;
    private volatile boolean closingManually;

    public ChatFrame(ChatClient chatClient, Message initialLoginResponse, String serverHost, int serverPort) {
        super("ChatSphere — " + chatClient.getCurrentUser().getUsername());
        this.chatClient = chatClient;
        this.serverHost = serverHost;
        this.serverPort = serverPort;
        this.currentUser = chatClient.getCurrentUser();

        this.contactPanel = new ContactPanel(
                currentUser.getUsername(),
                this::openPrivateConversation,
                this::openOrJoinGroupConversation,
                this::promptCreateGroup,
                this::performLogout);

        this.messagePanel = new MessagePanel(
                currentUser.getUsername(),
                this::sendActiveMessage,
                this::refreshActiveHistory,
                this::showGroupMembersDialog);

        buildUi();
        this.chatClient.addMessageListener(this);

        if (initialLoginResponse != null) {
            if (initialLoginResponse.getUsers() != null) {
                applyUserList(initialLoginResponse.getUsers());
            }
            if (initialLoginResponse.getGroups() != null) {
                applyGroupList(initialLoginResponse.getGroups());
            }
        }
        requestInitialSync();
    }

    private void buildUi() {
        setDefaultCloseOperation(JFrame.DO_NOTHING_ON_CLOSE);
        setMinimumSize(new Dimension(920, 620));
        setSize(1080, 700);
        setLocationRelativeTo(null);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                closingManually = true;
                new SwingWorker<Void, Void>() {
                    @Override
                    protected Void doInBackground() {
                        try {
                            if (chatClient.isConnected()) {
                                chatClient.logout();
                            }
                        } catch (Exception ignored) {
                        } finally {
                            chatClient.close();
                        }
                        return null;
                    }

                    @Override
                    protected void done() {
                        dispose();
                        System.exit(0);
                    }
                }.execute();
            }
        });

        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(UiTheme.BG_DARKEST);
        root.add(contactPanel, BorderLayout.WEST);
        root.add(messagePanel, BorderLayout.CENTER);

        JPanel footer = new JPanel(new BorderLayout());
        footer.setBackground(UiTheme.BG_DARKEST);
        footer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UiTheme.BORDER_SUBTLE),
                BorderFactory.createEmptyBorder(5, 14, 5, 14)));
        statusBarLabel.setFont(UiTheme.FONT_SMALL);
        statusBarLabel.setForeground(UiTheme.TEXT_SECONDARY);
        JLabel endpointLabel = new JLabel("TCP " + serverHost + ":" + serverPort);
        endpointLabel.setFont(UiTheme.FONT_SMALL);
        endpointLabel.setForeground(UiTheme.TEXT_MUTED);
        footer.add(statusBarLabel, BorderLayout.WEST);
        footer.add(endpointLabel, BorderLayout.EAST);

        root.add(footer, BorderLayout.SOUTH);
        setContentPane(root);
    }

    private void requestInitialSync() {
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                try {
                    chatClient.requestUserList();
                    chatClient.requestGroupList();
                } catch (Exception ignored) {
                }
                return null;
            }
        }.execute();
    }

    private void openPrivateConversation(User peer) {
        activeGroupId = null;
        activePeerUsername = peer.getUsername();

        String sub = peer.isOnline() ? "Online" : UiTheme.formatLastSeen(peer.getLastSeen());
        messagePanel.setConversationHeader(peer.getUsername(), sub, false, peer.isOnline(), true);

        List<ChatMessage> cached = privateChats.getOrDefault(
                peer.getUsername().toLowerCase(Locale.ROOT), List.of());
        messagePanel.setMessages(cached, false);
        loadPrivateHistoryAsync(peer.getUsername());
    }

    private void openOrJoinGroupConversation(ChatGroup group) {
        if (!group.isJoined()) {
            int choice = JOptionPane.showConfirmDialog(
                    this,
                    "Join group '" + group.getGroupName() + "' to read and send messages?",
                    "Join Group",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.QUESTION_MESSAGE);
            if (choice != JOptionPane.YES_OPTION) {
                contactPanel.restoreSelection(activePeerUsername, activeGroupId);
                return;
            }
            joinGroupAsync(group);
            return;
        }
        activateGroupConversation(group);
    }

    private void activateGroupConversation(ChatGroup group) {
        activePeerUsername = null;
        activeGroupId = group.getGroupId();
        String sub = "Group • " + group.getMemberCount()
                + (group.getMemberCount() == 1 ? " member" : " members");
        messagePanel.setConversationHeader(group.getGroupName(), sub, true, true, true);

        List<ChatMessage> cached = groupChats.getOrDefault(group.getGroupId(), List.of());
        messagePanel.setMessages(cached, true);
        loadGroupHistoryAsync(group.getGroupId());
    }

    private void joinGroupAsync(ChatGroup group) {
        setStatusBar("Joining group '" + group.getGroupName() + "'...", UiTheme.ACCENT_BLUE_HOVER);
        new SwingWorker<Message, Void>() {
            @Override
            protected Message doInBackground() throws Exception {
                return chatClient.joinGroup(group.getGroupId());
            }

            @Override
            protected void done() {
                try {
                    Message resp = get();
                    if (resp.getType() == MessageType.SUCCESS) {
                        if (resp.getGroups() != null) {
                            applyGroupList(resp.getGroups());
                        }
                        ChatGroup updated = findGroupById(group.getGroupId());
                        if (updated == null) {
                            group.setJoined(true);
                            updated = group;
                        }
                        setStatusBar("Joined '" + updated.getGroupName() + "'", UiTheme.STATUS_SUCCESS);
                        activateGroupConversation(updated);
                    } else {
                        setStatusBar(resp.getContent(), UiTheme.STATUS_ERROR);
                        JOptionPane.showMessageDialog(ChatFrame.this, resp.getContent(),
                                "Unable to Join Group", JOptionPane.ERROR_MESSAGE);
                    }
                } catch (Exception ex) {
                    setStatusBar("Failed to join group: " + ex.getMessage(), UiTheme.STATUS_ERROR);
                }
            }
        }.execute();
    }

    private void promptCreateGroup() {
        String name = JOptionPane.showInputDialog(
                this,
                "Enter new group name (2-40 characters):",
                "Create Group Chat",
                JOptionPane.PLAIN_MESSAGE);
        if (name == null || name.isBlank()) {
            return;
        }
        String cleanName = name.trim();
        setStatusBar("Creating group '" + cleanName + "'...", UiTheme.ACCENT_BLUE_HOVER);

        new SwingWorker<Message, Void>() {
            @Override
            protected Message doInBackground() throws Exception {
                return chatClient.createGroup(cleanName);
            }

            @Override
            protected void done() {
                try {
                    Message resp = get();
                    if (resp.getType() == MessageType.SUCCESS) {
                        if (resp.getGroups() != null) {
                            applyGroupList(resp.getGroups());
                        }
                        setStatusBar("Created group '" + cleanName + "'", UiTheme.STATUS_SUCCESS);
                        if (resp.getGroupId() != null) {
                            ChatGroup created = findGroupById(resp.getGroupId());
                            if (created != null) {
                                activateGroupConversation(created);
                            }
                        }
                    } else {
                        setStatusBar(resp.getContent(), UiTheme.STATUS_ERROR);
                        JOptionPane.showMessageDialog(ChatFrame.this, resp.getContent(),
                                "Create Group Error", JOptionPane.ERROR_MESSAGE);
                    }
                } catch (Exception ex) {
                    setStatusBar("Error creating group: " + ex.getMessage(), UiTheme.STATUS_ERROR);
                }
            }
        }.execute();
    }

    private void sendActiveMessage(String content) {
        if (activePeerUsername != null) {
            final String targetPeer = activePeerUsername;
            long tempId = tempIdCounter.getAndDecrement();
            ChatMessage optimistic = new ChatMessage(
                    tempId,
                    currentUser.getUserId(),
                    currentUser.getUsername(),
                    null,
                    targetPeer,
                    null,
                    null,
                    content,
                    System.currentTimeMillis(),
                    "SENDING");

            privateChats.computeIfAbsent(targetPeer.toLowerCase(Locale.ROOT), k -> new ArrayList<>())
                    .add(optimistic);
            messagePanel.appendMessage(optimistic, false);

            new SwingWorker<Message, Void>() {
                @Override
                protected Message doInBackground() throws Exception {
                    return chatClient.sendPrivateMessage(targetPeer, content);
                }

                @Override
                protected void done() {
                    try {
                        Message ack = get();
                        if (ack.getType() == MessageType.DELIVERY_STATUS) {
                            optimistic.setMessageId(ack.getMessageId());
                            optimistic.setDeliveryStatus(ack.getDeliveryStatus());
                            if (ack.getTimestamp() > 0) {
                                optimistic.setTimestamp(ack.getTimestamp());
                            }
                            if (targetPeer.equalsIgnoreCase(activePeerUsername)) {
                                messagePanel.updateDeliveryStatus(
                                        tempId, ack.getMessageId(), ack.getDeliveryStatus(), ack.getTimestamp());
                            }
                        } else {
                            optimistic.setDeliveryStatus("FAILED");
                            if (targetPeer.equalsIgnoreCase(activePeerUsername)) {
                                messagePanel.updateDeliveryStatus(tempId, tempId, "FAILED");
                            }
                            setStatusBar(ack.getContent(), UiTheme.STATUS_ERROR);
                        }
                    } catch (Exception ex) {
                        optimistic.setDeliveryStatus("FAILED");
                        if (targetPeer.equalsIgnoreCase(activePeerUsername)) {
                            messagePanel.updateDeliveryStatus(tempId, tempId, "FAILED");
                        }
                        setStatusBar("Send failed: " + ex.getMessage(), UiTheme.STATUS_ERROR);
                    }
                }
            }.execute();
        } else if (activeGroupId != null) {
            final int targetGroupId = activeGroupId;
            long tempId = tempIdCounter.getAndDecrement();
            ChatMessage optimistic = new ChatMessage(
                    tempId,
                    currentUser.getUserId(),
                    currentUser.getUsername(),
                    null,
                    null,
                    targetGroupId,
                    null,
                    content,
                    System.currentTimeMillis(),
                    "SENDING");

            groupChats.computeIfAbsent(targetGroupId, k -> new ArrayList<>()).add(optimistic);
            messagePanel.appendMessage(optimistic, true);

            new SwingWorker<Message, Void>() {
                @Override
                protected Message doInBackground() throws Exception {
                    return chatClient.sendGroupMessage(targetGroupId, content);
                }

                @Override
                protected void done() {
                    try {
                        Message ack = get();
                        if (ack.getType() == MessageType.DELIVERY_STATUS) {
                            optimistic.setMessageId(ack.getMessageId());
                            optimistic.setDeliveryStatus(ack.getDeliveryStatus());
                            if (ack.getTimestamp() > 0) {
                                optimistic.setTimestamp(ack.getTimestamp());
                            }
                            if (activeGroupId != null && activeGroupId == targetGroupId) {
                                messagePanel.updateDeliveryStatus(
                                        tempId, ack.getMessageId(), ack.getDeliveryStatus(), ack.getTimestamp());
                            }
                        } else {
                            optimistic.setDeliveryStatus("FAILED");
                            if (activeGroupId != null && activeGroupId == targetGroupId) {
                                messagePanel.updateDeliveryStatus(tempId, tempId, "FAILED");
                            }
                            setStatusBar(ack.getContent(), UiTheme.STATUS_ERROR);
                        }
                    } catch (Exception ex) {
                        optimistic.setDeliveryStatus("FAILED");
                        if (activeGroupId != null && activeGroupId == targetGroupId) {
                            messagePanel.updateDeliveryStatus(tempId, tempId, "FAILED");
                        }
                        setStatusBar("Group send failed: " + ex.getMessage(), UiTheme.STATUS_ERROR);
                    }
                }
            }.execute();
        }
    }

    private void refreshActiveHistory() {
        if (activePeerUsername != null) {
            loadPrivateHistoryAsync(activePeerUsername);
        } else if (activeGroupId != null) {
            loadGroupHistoryAsync(activeGroupId);
        }
    }

    private void loadPrivateHistoryAsync(String peerUsername) {
        new SwingWorker<Message, Void>() {
            @Override
            protected Message doInBackground() throws Exception {
                return chatClient.requestPrivateHistory(peerUsername);
            }

            @Override
            protected void done() {
                try {
                    Message resp = get();
                    if (resp.getType() == MessageType.CHAT_HISTORY && resp.getHistory() != null) {
                        String key = peerUsername.toLowerCase(Locale.ROOT);
                        List<ChatMessage> merged = mergeHistoryWithInFlight(
                                resp.getHistory(), privateChats.get(key));
                        privateChats.put(key, merged);
                        if (peerUsername.equalsIgnoreCase(activePeerUsername)) {
                            messagePanel.setMessages(merged, false);
                        }
                    }
                } catch (Exception ex) {
                    setStatusBar("Failed to load history: " + ex.getMessage(), UiTheme.STATUS_ERROR);
                }
            }
        }.execute();
    }

    private void loadGroupHistoryAsync(int groupId) {
        new SwingWorker<Message, Void>() {
            @Override
            protected Message doInBackground() throws Exception {
                return chatClient.requestGroupHistory(groupId);
            }

            @Override
            protected void done() {
                try {
                    Message resp = get();
                    if (resp.getType() == MessageType.CHAT_HISTORY && resp.getHistory() != null) {
                        List<ChatMessage> merged = mergeHistoryWithInFlight(
                                resp.getHistory(), groupChats.get(groupId));
                        groupChats.put(groupId, merged);
                        if (activeGroupId != null && activeGroupId == groupId) {
                            messagePanel.setMessages(merged, true);
                        }
                    }
                } catch (Exception ex) {
                    setStatusBar("Failed to load group history: " + ex.getMessage(), UiTheme.STATUS_ERROR);
                }
            }
        }.execute();
    }

    private void performLogout() {
        closingManually = true;
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() {
                try {
                    if (chatClient.isConnected()) {
                        chatClient.logout();
                    }
                } catch (Exception ignored) {
                } finally {
                    chatClient.close();
                }
                return null;
            }

            @Override
            protected void done() {
                LoginFrame login = new LoginFrame(currentUser.getUsername(), serverHost, serverPort);
                login.setVisible(true);
                dispose();
            }
        }.execute();
    }

    @Override
    public void onMessageReceived(Message message) {
        SwingUtilities.invokeLater(() -> handleIncomingOnEdt(message));
    }

    @Override
    public void onConnectionLost(String reason) {
        if (closingManually) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            messagePanel.setConnectionStatus(false, "Disconnected");
            setStatusBar("Connection lost: " + reason, UiTheme.STATUS_ERROR);
            int choice = JOptionPane.showConfirmDialog(
                    this,
                    "Lost connection to ChatSphere server:\n" + reason + "\n\nReturn to Login screen?",
                    "Connection Lost",
                    JOptionPane.YES_NO_OPTION,
                    JOptionPane.WARNING_MESSAGE);
            if (choice == JOptionPane.YES_OPTION) {
                chatClient.close();
                LoginFrame login = new LoginFrame(currentUser.getUsername(), serverHost, serverPort);
                login.setVisible(true);
                dispose();
            }
        });
    }

    private void handleIncomingOnEdt(Message msg) {
        if (msg == null || msg.getType() == null) {
            return;
        }
        switch (msg.getType()) {
            case USER_LIST -> {
                if (msg.getUsers() != null) {
                    applyUserList(msg.getUsers());
                }
            }
            case GROUP_LIST -> {
                if (msg.getGroups() != null) {
                    applyGroupList(msg.getGroups());
                }
            }
            case STATUS_UPDATE -> {
                if (msg.getContent() != null) {
                    boolean online = "ONLINE".equalsIgnoreCase(msg.getAction());
                    setStatusBar(msg.getContent(), online ? UiTheme.STATUS_ONLINE : UiTheme.TEXT_SECONDARY);
                }
            }
            case PRIVATE_MESSAGE -> handleIncomingPrivate(msg);
            case GROUP_MESSAGE -> handleIncomingGroup(msg);
            default -> {
            }
        }
    }

    private void handleIncomingPrivate(Message msg) {
        String sender = msg.getSender();
        if (sender == null) {
            return;
        }
        ChatMessage chatMsg = new ChatMessage(
                msg.getMessageId(),
                0,
                sender,
                null,
                msg.getReceiver(),
                null,
                null,
                msg.getContent(),
                msg.getTimestamp(),
                msg.getDeliveryStatus());

        String key = sender.toLowerCase(Locale.ROOT);
        privateChats.computeIfAbsent(key, k -> new ArrayList<>()).add(chatMsg);

        if (activePeerUsername != null && activePeerUsername.equalsIgnoreCase(sender)) {
            messagePanel.appendMessage(chatMsg, false);
        } else {
            contactPanel.incrementUserUnread(sender);
            setStatusBar("New private message from " + sender, UiTheme.ACCENT_BLUE_HOVER);
        }
    }

    private void handleIncomingGroup(Message msg) {
        if (msg.getGroupId() == null) {
            return;
        }
        int groupId = msg.getGroupId();
        ChatMessage chatMsg = new ChatMessage(
                msg.getMessageId(),
                0,
                msg.getSender(),
                null,
                null,
                groupId,
                msg.getGroupName(),
                msg.getContent(),
                msg.getTimestamp(),
                msg.getDeliveryStatus());

        groupChats.computeIfAbsent(groupId, k -> new ArrayList<>()).add(chatMsg);

        if (activeGroupId != null && activeGroupId == groupId) {
            messagePanel.appendMessage(chatMsg, true);
        } else {
            contactPanel.incrementGroupUnread(groupId);
            String label = msg.getGroupName() != null ? msg.getGroupName() : ("Group #" + groupId);
            setStatusBar("New message in #" + label + " from " + msg.getSender(), UiTheme.ACCENT_BLUE_HOVER);
        }
    }

    private void applyUserList(List<User> users) {
        latestUsers = new ArrayList<>(users);
        contactPanel.setUsers(latestUsers);
        if (activePeerUsername != null) {
            for (User u : latestUsers) {
                if (u.getUsername().equalsIgnoreCase(activePeerUsername)) {
                    String sub = u.isOnline() ? "Online" : UiTheme.formatLastSeen(u.getLastSeen());
                    messagePanel.updateConversationHeaderMeta(u.getUsername(), sub, false, u.isOnline(), true);
                    break;
                }
            }
        }
    }

    private void applyGroupList(List<ChatGroup> groups) {
        latestGroups = new ArrayList<>(groups);
        contactPanel.setGroups(latestGroups);
        if (activeGroupId != null) {
            ChatGroup active = findGroupById(activeGroupId);
            if (active != null) {
                String sub = "Group • " + active.getMemberCount()
                        + (active.getMemberCount() == 1 ? " member" : " members");
                messagePanel.updateConversationHeaderMeta(active.getGroupName(), sub, true, true, true);
            }
        }
    }

    private void showGroupMembersDialog() {
        if (activeGroupId == null) {
            return;
        }
        ChatGroup active = findGroupById(activeGroupId);
        if (active == null) {
            return;
        }
        List<String> members = active.getMemberUsernames();
        StringBuilder html = new StringBuilder("<html><body style='width:260px;color:#F1F5F9;'>");
        html.append("<b># ").append(escapeHtml(active.getGroupName())).append("</b>");
        if (active.getCreatedByUsername() != null && !active.getCreatedByUsername().isBlank()) {
            html.append("<br><span style='color:#94A3B8;font-size:11px;'>Created by ")
                    .append(escapeHtml(active.getCreatedByUsername())).append("</span>");
        }
        html.append("<br><br>");
        if (members.isEmpty()) {
            html.append("<span style='color:#94A3B8;'>").append(active.getMemberCount())
                    .append(" member(s)</span>");
        } else {
            for (String member : members) {
                boolean online = member.equalsIgnoreCase(currentUser.getUsername()) || isUserOnline(member);
                String dotColor = online ? "#22C55E" : "#64748B";
                String status = online ? "Online" : "Offline";
                String selfTag = member.equalsIgnoreCase(currentUser.getUsername()) ? " (you)" : "";
                html.append("<div style='margin:3px 0;'>")
                        .append("<span style='color:").append(dotColor).append(";'>&#9679;</span> ")
                        .append("<b>").append(escapeHtml(member)).append(selfTag).append("</b>")
                        .append(" <span style='color:#94A3B8;'>— ").append(status).append("</span>")
                        .append("</div>");
            }
        }
        html.append("</body></html>");

        JOptionPane.showMessageDialog(
                this,
                new JLabel(html.toString()),
                "Group Members (" + active.getMemberCount() + ")",
                JOptionPane.PLAIN_MESSAGE);
    }

    private boolean isUserOnline(String username) {
        for (User u : latestUsers) {
            if (u.getUsername().equalsIgnoreCase(username)) {
                return u.isOnline();
            }
        }
        return false;
    }

    private static String escapeHtml(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }

    private static List<ChatMessage> mergeHistoryWithInFlight(
            List<ChatMessage> serverHistory, List<ChatMessage> existingLocal) {
        List<ChatMessage> merged = new ArrayList<>(serverHistory);
        if (existingLocal == null || existingLocal.isEmpty()) {
            return merged;
        }
        long maxServerId = 0L;
        for (ChatMessage m : serverHistory) {
            if (m.getMessageId() > maxServerId) {
                maxServerId = m.getMessageId();
            }
        }
        for (ChatMessage local : existingLocal) {
            if ((local.getMessageId() > maxServerId)
                    || (local.getMessageId() < 0 && "SENDING".equalsIgnoreCase(local.getDeliveryStatus()))) {
                merged.add(local);
            }
        }
        return merged;
    }

    private ChatGroup findGroupById(int groupId) {
        for (ChatGroup g : latestGroups) {
            if (g.getGroupId() == groupId) {
                return g;
            }
        }
        return null;
    }

    private void setStatusBar(String text, Color color) {
        statusBarLabel.setText(text);
        statusBarLabel.setForeground(color);
    }
}
