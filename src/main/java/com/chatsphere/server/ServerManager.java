package com.chatsphere.server;

import com.chatsphere.models.User;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry of active TCP connections and authenticated online users.
 */
public class ServerManager {

    private final Set<ClientHandler> activeConnections = ConcurrentHashMap.newKeySet();
    private final Map<String, ClientHandler> onlineClientsByKey = new ConcurrentHashMap<>();

    private static String normalizeKey(String username) {
        return username.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * Tracks a newly accepted TCP client socket connection.
     */
    public void addConnection(ClientHandler handler) {
        if (handler != null) {
            activeConnections.add(handler);
        }
    }

    /**
     * Removes a disconnected TCP client connection and unregisters any authenticated user session.
     *
     * @return the user that went offline, if the connection was authenticated
     */
    public Optional<User> removeConnection(ClientHandler handler) {
        if (handler == null) {
            return Optional.empty();
        }
        activeConnections.remove(handler);
        return unregisterOnlineUser(handler);
    }

    /**
     * Registers a logged-in user session if they are not already online elsewhere.
     *
     * @return true if registration succeeded; false if the user already has an active session
     */
    public boolean registerOnlineUser(User user, ClientHandler handler) {
        if (user == null || handler == null || user.getUsername() == null) {
            return false;
        }
        String key = normalizeKey(user.getUsername());
        ClientHandler existing = onlineClientsByKey.putIfAbsent(key, handler);
        if (existing != null && existing != handler) {
            return false;
        }
        user.setOnline(true);
        handler.setAuthenticatedUser(user);
        return true;
    }

    /**
     * Unregisters an authenticated user session for the given handler (e.g. on logout or disconnect).
     */
    public Optional<User> unregisterOnlineUser(ClientHandler handler) {
        if (handler == null) {
            return Optional.empty();
        }
        User user = handler.getAuthenticatedUser();
        if (user == null) {
            return Optional.empty();
        }
        String key = normalizeKey(user.getUsername());
        onlineClientsByKey.remove(key, handler);
        handler.setAuthenticatedUser(null);
        user.setOnline(false);
        return Optional.of(user);
    }

    /**
     * Looks up the active handler for an online username (case-insensitive).
     */
    public Optional<ClientHandler> getOnlineHandler(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(onlineClientsByKey.get(normalizeKey(username)));
    }

    public boolean isOnline(String username) {
        return getOnlineHandler(username).isPresent();
    }

    public int getConnectedClientCount() {
        return activeConnections.size();
    }

    public int getOnlineUserCount() {
        return onlineClientsByKey.size();
    }

    /**
     * Returns a snapshot of all currently online client handlers.
     */
    public List<ClientHandler> getAllOnlineHandlers() {
        return new ArrayList<>(onlineClientsByKey.values());
    }

    /**
     * Annotates all registered users with their live online/offline state.
     */
    public List<User> buildUserStatusList(List<User> allUsers) {
        List<User> result = new ArrayList<>(allUsers.size());
        for (User u : allUsers) {
            boolean online = isOnline(u.getUsername());
            result.add(new User(
                    u.getUserId(),
                    u.getUsername(),
                    online,
                    online ? 0L : u.getLastSeen(),
                    u.getCreatedAt()));
        }
        return result;
    }

    /**
     * Closes every active client socket gracefully during server shutdown.
     */
    public void closeAllConnections() {
        List<ClientHandler> snapshot = new ArrayList<>(activeConnections);
        for (ClientHandler handler : snapshot) {
            handler.close();
        }
        activeConnections.clear();
        onlineClientsByKey.clear();
    }
}
