package com.chatsphere.models;

/**
 * Represents a ChatSphere user visible across the server and desktop client.
 * Sensitive credentials (such as BCrypt password hashes) are never stored in this model.
 */
public class User {

    private int userId;
    private String username;
    private boolean online;
    private long lastSeen;
    private long createdAt;

    public User() {
    }

    public User(int userId, String username, boolean online, long lastSeen, long createdAt) {
        this.userId = userId;
        this.username = username;
        this.online = online;
        this.lastSeen = lastSeen;
        this.createdAt = createdAt;
    }

    public int getUserId() {
        return userId;
    }

    public void setUserId(int userId) {
        this.userId = userId;
    }

    public String getUsername() {
        return username;
    }

    public void setUsername(String username) {
        this.username = username;
    }

    public boolean isOnline() {
        return online;
    }

    public void setOnline(boolean online) {
        this.online = online;
    }

    public long getLastSeen() {
        return lastSeen;
    }

    public void setLastSeen(long lastSeen) {
        this.lastSeen = lastSeen;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    @Override
    public String toString() {
        return username != null ? username : "";
    }
}
