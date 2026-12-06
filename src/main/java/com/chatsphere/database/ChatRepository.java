package com.chatsphere.database;

import com.chatsphere.models.ChatGroup;
import com.chatsphere.models.ChatMessage;
import com.chatsphere.models.User;

import java.util.List;
import java.util.Optional;

/**
 * Persistence abstraction used exclusively by the central ChatSphere TCP server.
 */
public interface ChatRepository extends AutoCloseable {

    /**
     * Internal server-only record pairing a {@link User} with its BCrypt password hash.
     */
    record AccountRecord(User user, String passwordHash) {
    }

    User registerUser(String username, String passwordHash);

    Optional<AccountRecord> findAccountByUsername(String username);

    Optional<User> findUserByUsername(String username);

    List<User> listAllUsers();

    void updateLastSeen(int userId, long lastSeenMillis);

    ChatGroup createGroup(String groupName, int creatorUserId);

    boolean joinGroup(int groupId, int userId);

    Optional<ChatGroup> findGroupById(int groupId);

    boolean isGroupMember(int groupId, int userId);

    List<ChatGroup> listGroupsForUser(int userId);

    List<String> listGroupMemberUsernames(int groupId);

    ChatMessage savePrivateMessage(int senderId, int receiverId, String content, long timestamp);

    ChatMessage saveGroupMessage(int senderId, int groupId, String content, long timestamp);

    List<ChatMessage> getPrivateHistory(int userIdA, int userIdB, int limit);

    List<ChatMessage> getGroupHistory(int groupId, int limit);

    @Override
    default void close() {
    }
}
