package com.chatsphere.client;

import com.chatsphere.config.ConfigManager;
import com.chatsphere.models.User;
import com.chatsphere.protocol.Message;
import com.chatsphere.protocol.MessageType;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * High-level ChatSphere TCP client API supporting both correlated request-response calls
 * (login, registration, group creation, history requests) and real-time asynchronous push events.
 * Contains zero database credentials or direct JDBC dependencies.
 */
public class ChatClient implements AutoCloseable {

    private static final long REQUEST_TIMEOUT_SECONDS = 10L;

    private final NetworkManager networkManager;
    private final Map<String, CompletableFuture<Message>> pendingRequests = new ConcurrentHashMap<>();
    private final CopyOnWriteArrayList<MessageListener> appListeners = new CopyOnWriteArrayList<>();

    private volatile User currentUser;
    private volatile String activeLogoutRequestId;

    public ChatClient() {
        this.networkManager = new NetworkManager();
        this.networkManager.addListener(new InternalRouterListener());
    }

    public void connect(String host, int port) throws IOException {
        networkManager.connect(host, port);
    }

    public void connectDefault() throws IOException {
        ConfigManager config = new ConfigManager();
        connect(config.getServerHost(), config.getServerPort());
    }

    public boolean isConnected() {
        return networkManager.isConnected();
    }

    public User getCurrentUser() {
        return currentUser;
    }

    public void addMessageListener(MessageListener listener) {
        if (listener != null) {
            appListeners.addIfAbsent(listener);
        }
    }

    public void removeMessageListener(MessageListener listener) {
        appListeners.remove(listener);
    }

    public Message register(String username, String password) throws IOException {
        Message req = Message.withNewRequestId(MessageType.REGISTER);
        req.setSender(username);
        req.setPassword(password);
        return sendAndAwait(req);
    }

    public Message login(String username, String password) throws IOException {
        Message req = Message.withNewRequestId(MessageType.LOGIN);
        req.setSender(username);
        req.setPassword(password);
        return sendAndAwait(req);
    }

    public Message logout() throws IOException {
        Message req = Message.withNewRequestId(MessageType.LOGOUT);
        activeLogoutRequestId = req.getRequestId();
        return sendAndAwait(req);
    }

    public Message sendPrivateMessage(String receiverUsername, String content) throws IOException {
        Message req = Message.withNewRequestId(MessageType.PRIVATE_MESSAGE);
        if (currentUser != null) {
            req.setSender(currentUser.getUsername());
        }
        req.setReceiver(receiverUsername);
        req.setContent(content);
        return sendAndAwait(req);
    }

    public Message sendGroupMessage(int groupId, String content) throws IOException {
        Message req = Message.withNewRequestId(MessageType.GROUP_MESSAGE);
        if (currentUser != null) {
            req.setSender(currentUser.getUsername());
        }
        req.setGroupId(groupId);
        req.setContent(content);
        return sendAndAwait(req);
    }

    public Message createGroup(String groupName) throws IOException {
        Message req = Message.withNewRequestId(MessageType.CREATE_GROUP);
        req.setGroupName(groupName);
        return sendAndAwait(req);
    }

    public Message joinGroup(int groupId) throws IOException {
        Message req = Message.withNewRequestId(MessageType.JOIN_GROUP);
        req.setGroupId(groupId);
        return sendAndAwait(req);
    }

    public Message requestUserList() throws IOException {
        Message req = Message.withNewRequestId(MessageType.USER_LIST);
        return sendAndAwait(req);
    }

    public Message requestGroupList() throws IOException {
        Message req = Message.withNewRequestId(MessageType.GROUP_LIST);
        return sendAndAwait(req);
    }

    public Message requestPrivateHistory(String peerUsername) throws IOException {
        Message req = Message.withNewRequestId(MessageType.CHAT_HISTORY);
        req.setReceiver(peerUsername);
        return sendAndAwait(req);
    }

    public Message requestGroupHistory(int groupId) throws IOException {
        Message req = Message.withNewRequestId(MessageType.CHAT_HISTORY);
        req.setGroupId(groupId);
        return sendAndAwait(req);
    }

    /**
     * Sends a pre-constructed protocol request (preserving any caller-supplied {@code requestId})
     * and awaits the correlated server response.
     */
    public Message sendRequest(Message request) throws IOException {
        if (request == null || request.getType() == null) {
            throw new IllegalArgumentException("Request and MessageType must not be null");
        }
        if (request.getRequestId() == null || request.getRequestId().isBlank()) {
            request.setRequestId(UUID.randomUUID().toString());
        }
        if (request.getType() == MessageType.LOGOUT) {
            activeLogoutRequestId = request.getRequestId();
        }
        if ((request.getType() == MessageType.PRIVATE_MESSAGE || request.getType() == MessageType.GROUP_MESSAGE)
                && currentUser != null
                && (request.getSender() == null || request.getSender().isBlank())) {
            request.setSender(currentUser.getUsername());
        }
        return sendAndAwait(request);
    }

    private Message sendAndAwait(Message request) throws IOException {
        CompletableFuture<Message> future = new CompletableFuture<>();
        pendingRequests.put(request.getRequestId(), future);
        try {
            networkManager.sendMessage(request);
            return future.get(REQUEST_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted waiting for server response", ex);
        } catch (TimeoutException ex) {
            throw new IOException("Timed out waiting for server response (" + request.getType() + ")", ex);
        } catch (ExecutionException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof IOException ioEx) {
                throw ioEx;
            }
            throw new IOException("Request failed: " + (cause != null ? cause.getMessage() : ex.getMessage()), cause);
        } finally {
            pendingRequests.remove(request.getRequestId());
        }
    }

    @Override
    public void close() {
        currentUser = null;
        failPendingRequests("Client closed");
        networkManager.disconnect();
    }

    private void failPendingRequests(String reason) {
        IOException error = new IOException(reason);
        for (Map.Entry<String, CompletableFuture<Message>> entry : pendingRequests.entrySet()) {
            entry.getValue().completeExceptionally(error);
        }
        pendingRequests.clear();
    }

    private final class InternalRouterListener implements MessageListener {
        @Override
        public void onMessageReceived(Message message) {
            if (message.getType() == MessageType.SUCCESS && message.getCurrentUser() != null) {
                currentUser = message.getCurrentUser();
            } else if (message.getType() == MessageType.SUCCESS
                    && activeLogoutRequestId != null
                    && activeLogoutRequestId.equals(message.getRequestId())) {
                currentUser = null;
                activeLogoutRequestId = null;
            }

            String reqId = message.getRequestId();
            if (reqId != null) {
                CompletableFuture<Message> future = pendingRequests.remove(reqId);
                if (future != null) {
                    future.complete(message);
                }
            }

            for (MessageListener listener : appListeners) {
                listener.onMessageReceived(message);
            }
        }

        @Override
        public void onConnectionLost(String reason) {
            currentUser = null;
            failPendingRequests(reason);
            for (MessageListener listener : appListeners) {
                listener.onConnectionLost(reason);
            }
        }
    }
}
