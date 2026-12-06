package com.chatsphere.server;

import com.chatsphere.database.ChatRepository;
import com.chatsphere.database.ChatRepository.AccountRecord;
import com.chatsphere.models.ChatGroup;
import com.chatsphere.models.ChatMessage;
import com.chatsphere.models.User;
import com.chatsphere.protocol.Message;
import com.chatsphere.protocol.MessageType;

import java.util.List;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Validates and routes incoming TCP protocol messages across authentication,
 * private messaging, group messaging, presence updates, and chat history retrieval.
 */
public class MessageRouter {

    private static final Logger LOGGER = Logger.getLogger(MessageRouter.class.getName());
    private static final int DEFAULT_HISTORY_LIMIT = 200;

    private final ServerManager serverManager;
    private final ChatRepository repository;

    public MessageRouter(ServerManager serverManager, ChatRepository repository) {
        this.serverManager = serverManager;
        this.repository = repository;
    }

    /**
     * Routes one decoded protocol message from a client handler.
     */
    public void route(ClientHandler handler, Message msg) {
        if (msg == null || msg.getType() == null) {
            handler.send(Message.error(null, "Invalid or empty protocol message."));
            return;
        }

        String reqId = msg.getRequestId();
        try {
            switch (msg.getType()) {
                case REGISTER -> handleRegister(handler, msg);
                case LOGIN -> handleLogin(handler, msg);
                case LOGOUT -> handleLogout(handler, msg);
                case PRIVATE_MESSAGE -> handlePrivateMessage(handler, msg);
                case GROUP_MESSAGE -> handleGroupMessage(handler, msg);
                case CREATE_GROUP -> handleCreateGroup(handler, msg);
                case JOIN_GROUP -> handleJoinGroup(handler, msg);
                case USER_LIST -> handleUserList(handler, msg);
                case GROUP_LIST -> handleGroupList(handler, msg);
                case CHAT_HISTORY -> handleChatHistory(handler, msg);
                default -> handler.send(Message.error(reqId, "Unsupported message type: " + msg.getType()));
            }
        } catch (Exception ex) {
            LOGGER.log(Level.WARNING, "Error routing message type " + msg.getType()
                    + " from " + handler.getRemoteAddress(), ex);
            handler.send(Message.error(reqId, "Server error processing request: " + ex.getMessage()));
        }
    }

    /**
     * Cleans up session state and notifies connected clients when a socket drops.
     */
    public void handleDisconnect(ClientHandler handler) {
        Optional<User> offlineUser = serverManager.removeConnection(handler);
        offlineUser.ifPresent(user -> {
            long now = System.currentTimeMillis();
            repository.updateLastSeen(user.getUserId(), now);
            LOGGER.info("User went offline: " + user.getUsername());
            broadcastStatusUpdate(user.getUsername(), "OFFLINE", user.getUsername() + " went offline", now);
            broadcastUserList();
        });
    }

    private void handleRegister(ClientHandler handler, Message msg) {
        String reqId = msg.getRequestId();
        String rawUsername = msg.getSender();
        String password = msg.getPassword();

        if (!SecurityUtils.isValidUsername(rawUsername)) {
            handler.send(Message.error(reqId,
                    "Username must be 3-20 characters (letters, digits, or underscore only)."));
            return;
        }
        if (!SecurityUtils.isValidPassword(password)) {
            handler.send(Message.error(reqId, "Password must be 6-100 non-blank characters."));
            return;
        }

        String cleanUsername = rawUsername.trim();
        String hash = SecurityUtils.hashPassword(password);
        try {
            User created = repository.registerUser(cleanUsername, hash);
            LOGGER.info("Registered new user: " + created.getUsername());

            Message response = Message.success(reqId, "Registration successful. You may now log in.");
            response.setCurrentUser(created);
            handler.send(response);
            broadcastUserList();
        } catch (IllegalArgumentException ex) {
            handler.send(Message.error(reqId, ex.getMessage()));
        }
    }

    private void handleLogin(ClientHandler handler, Message msg) {
        String reqId = msg.getRequestId();
        String rawUsername = msg.getSender();
        String password = msg.getPassword();

        if (rawUsername == null || rawUsername.isBlank() || password == null || password.isEmpty()) {
            handler.send(Message.error(reqId, "Username and password are required."));
            return;
        }

        if (handler.getAuthenticatedUser() != null) {
            handler.send(Message.error(reqId, "Already logged in on this connection."));
            return;
        }

        Optional<AccountRecord> accountOpt = repository.findAccountByUsername(rawUsername.trim());
        if (accountOpt.isEmpty()) {
            handler.send(Message.error(reqId, "Invalid username or password."));
            return;
        }

        AccountRecord account = accountOpt.get();
        if (!SecurityUtils.verifyPassword(password, account.passwordHash())) {
            handler.send(Message.error(reqId, "Invalid username or password."));
            return;
        }

        User user = account.user();
        if (!serverManager.registerOnlineUser(user, handler)) {
            handler.send(Message.error(reqId, "User '" + user.getUsername() + "' is already logged in."));
            return;
        }

        LOGGER.info("User logged in: " + user.getUsername() + " from " + handler.getRemoteAddress());

        Message response = Message.success(reqId, "Welcome to ChatSphere, " + user.getUsername() + "!");
        response.setCurrentUser(user);
        response.setUsers(buildAllUserStatuses());
        response.setGroups(repository.listGroupsForUser(user.getUserId()));
        handler.send(response);

        // Push fresh presence & group metadata to the client and notify other online peers
        broadcastStatusUpdateExcluding(user.getUsername(), "ONLINE",
                user.getUsername() + " is now online", System.currentTimeMillis(), handler);
        broadcastUserList();
    }

    private void handleLogout(ClientHandler handler, Message msg) {
        String reqId = msg.getRequestId();
        Optional<User> loggedOut = serverManager.unregisterOnlineUser(handler);
        if (loggedOut.isEmpty()) {
            handler.send(Message.error(reqId, "You are not currently logged in."));
            return;
        }
        User user = loggedOut.get();
        long now = System.currentTimeMillis();
        repository.updateLastSeen(user.getUserId(), now);
        LOGGER.info("User logged out: " + user.getUsername());

        handler.send(Message.success(reqId, "Logged out successfully."));
        broadcastStatusUpdate(user.getUsername(), "OFFLINE", user.getUsername() + " logged out", now);
        broadcastUserList();
    }

    private void handlePrivateMessage(ClientHandler handler, Message msg) {
        String reqId = msg.getRequestId();
        User sender = requireAuthenticated(handler, reqId);
        if (sender == null) {
            return;
        }

        String targetUsername = msg.getReceiver();
        String content = msg.getContent();
        if (targetUsername == null || targetUsername.isBlank()) {
            handler.send(Message.error(reqId, "Recipient username is required."));
            return;
        }
        if (content == null || content.isBlank()) {
            handler.send(Message.error(reqId, "Message content cannot be empty."));
            return;
        }
        if (sender.getUsername().equalsIgnoreCase(targetUsername.trim())) {
            handler.send(Message.error(reqId, "Cannot send a private message to yourself."));
            return;
        }

        Optional<User> receiverOpt = repository.findUserByUsername(targetUsername.trim());
        if (receiverOpt.isEmpty()) {
            handler.send(Message.error(reqId, "Recipient user not found: " + targetUsername.trim()));
            return;
        }

        User receiver = receiverOpt.get();
        long now = System.currentTimeMillis();
        ChatMessage saved = repository.savePrivateMessage(sender.getUserId(), receiver.getUserId(), content, now);

        Optional<ClientHandler> receiverHandler = serverManager.getOnlineHandler(receiver.getUsername());
        boolean delivered = false;
        if (receiverHandler.isPresent()) {
            Message incomingForReceiver = new Message(MessageType.PRIVATE_MESSAGE);
            incomingForReceiver.setMessageId(saved.getMessageId());
            incomingForReceiver.setSender(sender.getUsername());
            incomingForReceiver.setReceiver(receiver.getUsername());
            incomingForReceiver.setContent(content);
            incomingForReceiver.setTimestamp(saved.getTimestamp());
            incomingForReceiver.setDeliveryStatus("DELIVERED");
            delivered = receiverHandler.get().send(incomingForReceiver);
        }

        String status = delivered ? "DELIVERED" : "SENT";
        Message ack = new Message(MessageType.DELIVERY_STATUS);
        ack.setRequestId(reqId);
        ack.setMessageId(saved.getMessageId());
        ack.setSender(sender.getUsername());
        ack.setReceiver(receiver.getUsername());
        ack.setContent(content);
        ack.setTimestamp(saved.getTimestamp());
        ack.setDeliveryStatus(status);
        handler.send(ack);
    }

    private void handleCreateGroup(ClientHandler handler, Message msg) {
        String reqId = msg.getRequestId();
        User creator = requireAuthenticated(handler, reqId);
        if (creator == null) {
            return;
        }

        String groupName = msg.getGroupName();
        if (!SecurityUtils.isValidGroupName(groupName)) {
            handler.send(Message.error(reqId,
                    "Group name must be 2-40 characters (letters, digits, spaces, '-' or '_')."));
            return;
        }

        try {
            ChatGroup created = repository.createGroup(groupName.trim(), creator.getUserId());
            LOGGER.info("Group created: '" + created.getGroupName() + "' by " + creator.getUsername());

            Message response = Message.success(reqId, "Group '" + created.getGroupName() + "' created.");
            response.setGroupId(created.getGroupId());
            response.setGroupName(created.getGroupName());
            response.setGroups(repository.listGroupsForUser(creator.getUserId()));
            handler.send(response);

            broadcastGroupLists();
        } catch (IllegalArgumentException ex) {
            handler.send(Message.error(reqId, ex.getMessage()));
        }
    }

    private void handleJoinGroup(ClientHandler handler, Message msg) {
        String reqId = msg.getRequestId();
        User user = requireAuthenticated(handler, reqId);
        if (user == null) {
            return;
        }

        Integer groupId = msg.getGroupId();
        if (groupId == null || groupId <= 0) {
            handler.send(Message.error(reqId, "Valid groupId is required to join a group."));
            return;
        }

        Optional<ChatGroup> groupOpt = repository.findGroupById(groupId);
        if (groupOpt.isEmpty()) {
            handler.send(Message.error(reqId, "Group not found."));
            return;
        }

        repository.joinGroup(groupId, user.getUserId());
        ChatGroup group = groupOpt.get();
        LOGGER.info("User " + user.getUsername() + " joined group '" + group.getGroupName() + "'");

        Message response = Message.success(reqId, "Joined group '" + group.getGroupName() + "'.");
        response.setGroupId(group.getGroupId());
        response.setGroupName(group.getGroupName());
        response.setGroups(repository.listGroupsForUser(user.getUserId()));
        handler.send(response);

        broadcastGroupLists();
    }

    private void handleGroupMessage(ClientHandler handler, Message msg) {
        String reqId = msg.getRequestId();
        User sender = requireAuthenticated(handler, reqId);
        if (sender == null) {
            return;
        }

        Integer groupId = msg.getGroupId();
        String content = msg.getContent();
        if (groupId == null || groupId <= 0) {
            handler.send(Message.error(reqId, "Valid groupId is required."));
            return;
        }
        if (content == null || content.isBlank()) {
            handler.send(Message.error(reqId, "Group message content cannot be empty."));
            return;
        }

        Optional<ChatGroup> groupOpt = repository.findGroupById(groupId);
        if (groupOpt.isEmpty()) {
            handler.send(Message.error(reqId, "Group not found."));
            return;
        }
        if (!repository.isGroupMember(groupId, sender.getUserId())) {
            handler.send(Message.error(reqId, "You must join '" + groupOpt.get().getGroupName()
                    + "' before sending messages."));
            return;
        }

        long now = System.currentTimeMillis();
        ChatMessage saved = repository.saveGroupMessage(sender.getUserId(), groupId, content, now);
        List<String> memberUsernames = repository.listGroupMemberUsernames(groupId);

        Message broadcast = new Message(MessageType.GROUP_MESSAGE);
        broadcast.setMessageId(saved.getMessageId());
        broadcast.setSender(sender.getUsername());
        broadcast.setGroupId(groupId);
        broadcast.setGroupName(saved.getGroupName());
        broadcast.setContent(content);
        broadcast.setTimestamp(saved.getTimestamp());
        broadcast.setDeliveryStatus("DELIVERED");

        for (String memberName : memberUsernames) {
            if (!memberName.equalsIgnoreCase(sender.getUsername())) {
                serverManager.getOnlineHandler(memberName).ifPresent(memberHandler -> memberHandler.send(broadcast));
            }
        }

        Message ack = new Message(MessageType.DELIVERY_STATUS);
        ack.setRequestId(reqId);
        ack.setMessageId(saved.getMessageId());
        ack.setSender(sender.getUsername());
        ack.setGroupId(groupId);
        ack.setGroupName(saved.getGroupName());
        ack.setContent(content);
        ack.setTimestamp(saved.getTimestamp());
        ack.setDeliveryStatus("DELIVERED");
        handler.send(ack);
    }

    private void handleUserList(ClientHandler handler, Message msg) {
        String reqId = msg.getRequestId();
        if (requireAuthenticated(handler, reqId) == null) {
            return;
        }
        Message response = new Message(MessageType.USER_LIST);
        response.setRequestId(reqId);
        response.setUsers(buildAllUserStatuses());
        handler.send(response);
    }

    private void handleGroupList(ClientHandler handler, Message msg) {
        String reqId = msg.getRequestId();
        User user = requireAuthenticated(handler, reqId);
        if (user == null) {
            return;
        }
        Message response = new Message(MessageType.GROUP_LIST);
        response.setRequestId(reqId);
        response.setGroups(repository.listGroupsForUser(user.getUserId()));
        handler.send(response);
    }

    private void handleChatHistory(ClientHandler handler, Message msg) {
        String reqId = msg.getRequestId();
        User requester = requireAuthenticated(handler, reqId);
        if (requester == null) {
            return;
        }

        if (msg.getGroupId() != null && msg.getGroupId() > 0) {
            int groupId = msg.getGroupId();
            Optional<ChatGroup> groupOpt = repository.findGroupById(groupId);
            if (groupOpt.isEmpty()) {
                handler.send(Message.error(reqId, "Group not found."));
                return;
            }
            if (!repository.isGroupMember(groupId, requester.getUserId())) {
                handler.send(Message.error(reqId, "Unauthorized: join this group to view its history."));
                return;
            }
            Message response = new Message(MessageType.CHAT_HISTORY);
            response.setRequestId(reqId);
            response.setGroupId(groupId);
            response.setGroupName(groupOpt.get().getGroupName());
            response.setHistory(repository.getGroupHistory(groupId, DEFAULT_HISTORY_LIMIT));
            handler.send(response);
            return;
        }

        String peerUsername = msg.getReceiver();
        if (peerUsername == null || peerUsername.isBlank()) {
            handler.send(Message.error(reqId, "Specify either a peer username or groupId for chat history."));
            return;
        }

        Optional<User> peerOpt = repository.findUserByUsername(peerUsername.trim());
        if (peerOpt.isEmpty()) {
            handler.send(Message.error(reqId, "User not found: " + peerUsername.trim()));
            return;
        }

        User peer = peerOpt.get();
        Message response = new Message(MessageType.CHAT_HISTORY);
        response.setRequestId(reqId);
        response.setReceiver(peer.getUsername());
        response.setHistory(repository.getPrivateHistory(
                requester.getUserId(), peer.getUserId(), DEFAULT_HISTORY_LIMIT));
        handler.send(response);
    }

    private User requireAuthenticated(ClientHandler handler, String reqId) {
        User user = handler.getAuthenticatedUser();
        if (user == null) {
            handler.send(Message.error(reqId, "Authentication required. Please log in first."));
        }
        return user;
    }

    private List<User> buildAllUserStatuses() {
        return serverManager.buildUserStatusList(repository.listAllUsers());
    }

    private void broadcastUserList() {
        List<User> users = buildAllUserStatuses();
        for (ClientHandler client : serverManager.getAllOnlineHandlers()) {
            Message listMsg = new Message(MessageType.USER_LIST);
            listMsg.setUsers(users);
            client.send(listMsg);
        }
    }

    private void broadcastGroupLists() {
        for (ClientHandler client : serverManager.getAllOnlineHandlers()) {
            User user = client.getAuthenticatedUser();
            if (user != null) {
                Message listMsg = new Message(MessageType.GROUP_LIST);
                listMsg.setGroups(repository.listGroupsForUser(user.getUserId()));
                client.send(listMsg);
            }
        }
    }

    private void broadcastStatusUpdate(String username, String action, String text, long timestamp) {
        broadcastStatusUpdateExcluding(username, action, text, timestamp, null);
    }

    private void broadcastStatusUpdateExcluding(
            String username, String action, String text, long timestamp, ClientHandler excluded) {
        for (ClientHandler client : serverManager.getAllOnlineHandlers()) {
            if (client != excluded) {
                Message update = new Message(MessageType.STATUS_UPDATE);
                update.setSender(username);
                update.setAction(action);
                update.setContent(text);
                update.setTimestamp(timestamp);
                client.send(update);
            }
        }
    }
}
