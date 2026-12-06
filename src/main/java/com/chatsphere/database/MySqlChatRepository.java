package com.chatsphere.database;

import com.chatsphere.models.ChatGroup;
import com.chatsphere.models.ChatMessage;
import com.chatsphere.models.User;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * JDBC {@link PreparedStatement}-based MySQL repository for users, groups,
 * group memberships, and persistent chat history.
 */
public class MySqlChatRepository implements ChatRepository {

    private final DatabaseConnection dbConnection;

    public MySqlChatRepository(DatabaseConnection dbConnection) {
        this.dbConnection = dbConnection;
    }

    @Override
    public User registerUser(String username, String passwordHash) {
        String cleanUsername = username.trim();
        String sql = "INSERT INTO users (username, password_hash) VALUES (?, ?)";
        try (Connection conn = dbConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, cleanUsername);
            ps.setString(2, passwordHash);
            ps.executeUpdate();

            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    int userId = keys.getInt(1);
                    return findUserById(conn, userId)
                            .orElse(new User(userId, cleanUsername, false, 0L, System.currentTimeMillis()));
                }
                throw new IllegalStateException("Failed to retrieve generated user_id");
            }
        } catch (SQLIntegrityConstraintViolationException ex) {
            throw new IllegalArgumentException("Username '" + cleanUsername + "' is already taken.");
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error registering user: " + ex.getMessage(), ex);
        }
    }

    @Override
    public Optional<AccountRecord> findAccountByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        String sql = "SELECT user_id, username, password_hash, last_seen, created_at FROM users WHERE username = ?";
        try (Connection conn = dbConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username.trim());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    User user = mapUser(rs);
                    String hash = rs.getString("password_hash");
                    return Optional.of(new AccountRecord(user, hash));
                }
                return Optional.empty();
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error querying user account: " + ex.getMessage(), ex);
        }
    }

    @Override
    public Optional<User> findUserByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        String sql = "SELECT user_id, username, last_seen, created_at FROM users WHERE username = ?";
        try (Connection conn = dbConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, username.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapUser(rs)) : Optional.empty();
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error querying user: " + ex.getMessage(), ex);
        }
    }

    @Override
    public List<User> listAllUsers() {
        String sql = "SELECT user_id, username, last_seen, created_at FROM users ORDER BY LOWER(username) ASC";
        List<User> users = new ArrayList<>();
        try (Connection conn = dbConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                users.add(mapUser(rs));
            }
            return users;
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error listing users: " + ex.getMessage(), ex);
        }
    }

    @Override
    public void updateLastSeen(int userId, long lastSeenMillis) {
        String sql = "UPDATE users SET last_seen = ? WHERE user_id = ?";
        try (Connection conn = dbConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, lastSeenMillis);
            ps.setInt(2, userId);
            ps.executeUpdate();
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error updating last_seen: " + ex.getMessage(), ex);
        }
    }

    @Override
    public ChatGroup createGroup(String groupName, int creatorUserId) {
        String cleanName = groupName.trim();
        String insertGroup = "INSERT INTO chat_groups (group_name, created_by) VALUES (?, ?)";
        String insertMember = "INSERT INTO group_members (group_id, user_id) VALUES (?, ?)";

        try (Connection conn = dbConnection.getConnection()) {
            conn.setAutoCommit(false);
            try {
                int groupId;
                try (PreparedStatement ps = conn.prepareStatement(insertGroup, Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, cleanName);
                    ps.setInt(2, creatorUserId);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        if (!keys.next()) {
                            throw new IllegalStateException("Failed to retrieve generated group_id");
                        }
                        groupId = keys.getInt(1);
                    }
                }
                try (PreparedStatement psMember = conn.prepareStatement(insertMember)) {
                    psMember.setInt(1, groupId);
                    psMember.setInt(2, creatorUserId);
                    psMember.executeUpdate();
                }
                conn.commit();
                return findGroupById(groupId)
                        .map(g -> {
                            g.setJoined(true);
                            return g;
                        })
                        .orElse(new ChatGroup(groupId, cleanName, creatorUserId, "",
                                System.currentTimeMillis(), true, 1));
            } catch (SQLIntegrityConstraintViolationException ex) {
                conn.rollback();
                throw new IllegalArgumentException("Group '" + cleanName + "' already exists.");
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error creating group: " + ex.getMessage(), ex);
        }
    }

    @Override
    public boolean joinGroup(int groupId, int userId) {
        String sql = "INSERT IGNORE INTO group_members (group_id, user_id) VALUES (?, ?)";
        try (Connection conn = dbConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, groupId);
            ps.setInt(2, userId);
            ps.executeUpdate();
            return true;
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error joining group: " + ex.getMessage(), ex);
        }
    }

    @Override
    public Optional<ChatGroup> findGroupById(int groupId) {
        String sql = """
                SELECT g.group_id, g.group_name, g.created_by, u.username AS creator_name,
                       g.created_at, COUNT(gm.user_id) AS member_count
                FROM chat_groups g
                JOIN users u ON u.user_id = g.created_by
                LEFT JOIN group_members gm ON gm.group_id = g.group_id
                WHERE g.group_id = ?
                GROUP BY g.group_id, g.group_name, g.created_by, u.username, g.created_at
                """;
        try (Connection conn = dbConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Timestamp ts = rs.getTimestamp("created_at");
                    List<String> members = listGroupMemberUsernames(conn, groupId);
                    return Optional.of(new ChatGroup(
                            rs.getInt("group_id"),
                            rs.getString("group_name"),
                            rs.getInt("created_by"),
                            rs.getString("creator_name"),
                            ts != null ? ts.getTime() : System.currentTimeMillis(),
                            false,
                            rs.getInt("member_count"),
                            members));
                }
                return Optional.empty();
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error querying group: " + ex.getMessage(), ex);
        }
    }

    @Override
    public boolean isGroupMember(int groupId, int userId) {
        String sql = "SELECT 1 FROM group_members WHERE group_id = ? AND user_id = ?";
        try (Connection conn = dbConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, groupId);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error checking group membership: " + ex.getMessage(), ex);
        }
    }

    @Override
    public List<ChatGroup> listGroupsForUser(int userId) {
        String sql = """
                SELECT g.group_id, g.group_name, g.created_by, u.username AS creator_name,
                       g.created_at,
                       COUNT(gm.user_id) AS member_count,
                       MAX(CASE WHEN gm_self.user_id IS NOT NULL THEN 1 ELSE 0 END) AS is_member
                FROM chat_groups g
                JOIN users u ON u.user_id = g.created_by
                LEFT JOIN group_members gm ON gm.group_id = g.group_id
                LEFT JOIN group_members gm_self ON gm_self.group_id = g.group_id AND gm_self.user_id = ?
                GROUP BY g.group_id, g.group_name, g.created_by, u.username, g.created_at
                ORDER BY LOWER(g.group_name) ASC
                """;
        List<ChatGroup> groups = new ArrayList<>();
        try (Connection conn = dbConnection.getConnection()) {
            Map<Integer, List<String>> membersByGroup = loadAllGroupMemberUsernames(conn);
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        int gId = rs.getInt("group_id");
                        Timestamp ts = rs.getTimestamp("created_at");
                        List<String> members = membersByGroup.getOrDefault(gId, List.of());
                        groups.add(new ChatGroup(
                                gId,
                                rs.getString("group_name"),
                                rs.getInt("created_by"),
                                rs.getString("creator_name"),
                                ts != null ? ts.getTime() : System.currentTimeMillis(),
                                rs.getInt("is_member") == 1,
                                rs.getInt("member_count"),
                                members));
                    }
                }
            }
            return groups;
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error listing groups: " + ex.getMessage(), ex);
        }
    }

    @Override
    public List<String> listGroupMemberUsernames(int groupId) {
        try (Connection conn = dbConnection.getConnection()) {
            return listGroupMemberUsernames(conn, groupId);
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error listing group members: " + ex.getMessage(), ex);
        }
    }

    private List<String> listGroupMemberUsernames(Connection conn, int groupId) throws SQLException {
        String sql = """
                SELECT u.username
                FROM group_members gm
                JOIN users u ON u.user_id = gm.user_id
                WHERE gm.group_id = ?
                ORDER BY LOWER(u.username) ASC
                """;
        List<String> usernames = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, groupId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    usernames.add(rs.getString("username"));
                }
            }
        }
        return usernames;
    }

    private Map<Integer, List<String>> loadAllGroupMemberUsernames(Connection conn) throws SQLException {
        String sql = """
                SELECT gm.group_id, u.username
                FROM group_members gm
                JOIN users u ON u.user_id = gm.user_id
                ORDER BY gm.group_id ASC, LOWER(u.username) ASC
                """;
        Map<Integer, List<String>> result = new HashMap<>();
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                result.computeIfAbsent(rs.getInt("group_id"), k -> new ArrayList<>())
                        .add(rs.getString("username"));
            }
        }
        return result;
    }

    @Override
    public ChatMessage savePrivateMessage(int senderId, int receiverId, String content, long timestamp) {
        String sql = "INSERT INTO messages (sender_id, receiver_id, group_id, message_content, timestamp) "
                + "VALUES (?, ?, NULL, ?, ?)";
        try (Connection conn = dbConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, senderId);
            ps.setInt(2, receiverId);
            ps.setString(3, content);
            ps.setTimestamp(4, new Timestamp(timestamp));
            ps.executeUpdate();

            long msgId = 0L;
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    msgId = keys.getLong(1);
                }
            }
            String senderName = findUserById(conn, senderId).map(User::getUsername).orElse("");
            String receiverName = findUserById(conn, receiverId).map(User::getUsername).orElse("");
            return new ChatMessage(msgId, senderId, senderName, receiverId, receiverName,
                    null, null, content, timestamp, "SENT");
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error saving private message: " + ex.getMessage(), ex);
        }
    }

    @Override
    public ChatMessage saveGroupMessage(int senderId, int groupId, String content, long timestamp) {
        String sql = "INSERT INTO messages (sender_id, receiver_id, group_id, message_content, timestamp) "
                + "VALUES (?, NULL, ?, ?, ?)";
        try (Connection conn = dbConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, senderId);
            ps.setInt(2, groupId);
            ps.setString(3, content);
            ps.setTimestamp(4, new Timestamp(timestamp));
            ps.executeUpdate();

            long msgId = 0L;
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    msgId = keys.getLong(1);
                }
            }
            String senderName = findUserById(conn, senderId).map(User::getUsername).orElse("");
            String groupName = findGroupById(groupId).map(ChatGroup::getGroupName).orElse("");
            return new ChatMessage(msgId, senderId, senderName, null, null,
                    groupId, groupName, content, timestamp, "DELIVERED");
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error saving group message: " + ex.getMessage(), ex);
        }
    }

    @Override
    public List<ChatMessage> getPrivateHistory(int userIdA, int userIdB, int limit) {
        int effectiveLimit = limit > 0 ? limit : 200;
        String sql = """
                SELECT m.message_id, m.sender_id, su.username AS sender_name,
                       m.receiver_id, ru.username AS receiver_name,
                       m.message_content, m.timestamp
                FROM messages m
                JOIN users su ON su.user_id = m.sender_id
                JOIN users ru ON ru.user_id = m.receiver_id
                WHERE m.group_id IS NULL
                  AND ((m.sender_id = ? AND m.receiver_id = ?)
                    OR (m.sender_id = ? AND m.receiver_id = ?))
                ORDER BY m.message_id DESC
                LIMIT ?
                """;
        List<ChatMessage> result = new ArrayList<>();
        try (Connection conn = dbConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userIdA);
            ps.setInt(2, userIdB);
            ps.setInt(3, userIdB);
            ps.setInt(4, userIdA);
            ps.setInt(5, effectiveLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp ts = rs.getTimestamp("timestamp");
                    result.add(new ChatMessage(
                            rs.getLong("message_id"),
                            rs.getInt("sender_id"),
                            rs.getString("sender_name"),
                            rs.getInt("receiver_id"),
                            rs.getString("receiver_name"),
                            null,
                            null,
                            rs.getString("message_content"),
                            ts != null ? ts.getTime() : 0L,
                            "DELIVERED"));
                }
            }
            Collections.reverse(result);
            return result;
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error loading private history: " + ex.getMessage(), ex);
        }
    }

    @Override
    public List<ChatMessage> getGroupHistory(int groupId, int limit) {
        int effectiveLimit = limit > 0 ? limit : 200;
        String sql = """
                SELECT m.message_id, m.sender_id, su.username AS sender_name,
                       m.group_id, g.group_name,
                       m.message_content, m.timestamp
                FROM messages m
                JOIN users su ON su.user_id = m.sender_id
                JOIN chat_groups g ON g.group_id = m.group_id
                WHERE m.group_id = ?
                ORDER BY m.message_id DESC
                LIMIT ?
                """;
        List<ChatMessage> result = new ArrayList<>();
        try (Connection conn = dbConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, groupId);
            ps.setInt(2, effectiveLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp ts = rs.getTimestamp("timestamp");
                    result.add(new ChatMessage(
                            rs.getLong("message_id"),
                            rs.getInt("sender_id"),
                            rs.getString("sender_name"),
                            null,
                            null,
                            rs.getInt("group_id"),
                            rs.getString("group_name"),
                            rs.getString("message_content"),
                            ts != null ? ts.getTime() : 0L,
                            "DELIVERED"));
                }
            }
            Collections.reverse(result);
            return result;
        } catch (SQLException ex) {
            throw new IllegalStateException("Database error loading group history: " + ex.getMessage(), ex);
        }
    }

    private Optional<User> findUserById(Connection conn, int userId) throws SQLException {
        String sql = "SELECT user_id, username, last_seen, created_at FROM users WHERE user_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapUser(rs)) : Optional.empty();
            }
        }
    }

    private static User mapUser(ResultSet rs) throws SQLException {
        long lastSeen = rs.getLong("last_seen");
        if (rs.wasNull()) {
            lastSeen = 0L;
        }
        Timestamp created = rs.getTimestamp("created_at");
        return new User(
                rs.getInt("user_id"),
                rs.getString("username"),
                false,
                lastSeen,
                created != null ? created.getTime() : System.currentTimeMillis());
    }
}
