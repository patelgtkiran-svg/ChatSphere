package com.chatsphere.database;

import com.chatsphere.models.ChatGroup;
import com.chatsphere.models.ChatMessage;
import com.chatsphere.models.User;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe in-memory implementation of {@link ChatRepository} used in Stages 2–6
 * and unit/integration tests before MySQL integration in Stage 7.
 */
public class InMemoryChatRepository implements ChatRepository {

    private final AtomicInteger userIdSeq = new AtomicInteger(1);
    private final AtomicInteger groupIdSeq = new AtomicInteger(1);
    private final AtomicLong messageIdSeq = new AtomicLong(1);

    private final Map<String, StoredUser> usersByKey = new ConcurrentHashMap<>();
    private final Map<Integer, StoredUser> usersById = new ConcurrentHashMap<>();
    private final Map<Integer, StoredGroup> groupsById = new ConcurrentHashMap<>();
    private final Map<String, Integer> groupIdsByKey = new ConcurrentHashMap<>();
    private final List<ChatMessage> messages = new CopyOnWriteArrayList<>();

    private static final class StoredUser {
        final int userId;
        final String username;
        final String passwordHash;
        final long createdAt;
        volatile long lastSeen;

        StoredUser(int userId, String username, String passwordHash, long createdAt) {
            this.userId = userId;
            this.username = username;
            this.passwordHash = passwordHash;
            this.createdAt = createdAt;
            this.lastSeen = 0L;
        }

        User toPublicUser() {
            return new User(userId, username, false, lastSeen, createdAt);
        }
    }

    private static final class StoredGroup {
        final int groupId;
        final String groupName;
        final int createdBy;
        final String createdByUsername;
        final long createdAt;
        final Set<Integer> memberIds = Collections.synchronizedSet(new LinkedHashSet<>());

        StoredGroup(int groupId, String groupName, int createdBy, String createdByUsername, long createdAt) {
            this.groupId = groupId;
            this.groupName = groupName;
            this.createdBy = createdBy;
            this.createdByUsername = createdByUsername;
            this.createdAt = createdAt;
        }
    }

    private static String normalizeKey(String value) {
        return value.trim().toLowerCase(Locale.ROOT);
    }

    @Override
    public synchronized User registerUser(String username, String passwordHash) {
        String cleanName = username.trim();
        String key = normalizeKey(cleanName);
        if (usersByKey.containsKey(key)) {
            throw new IllegalArgumentException("Username '" + cleanName + "' is already taken.");
        }
        int id = userIdSeq.getAndIncrement();
        long now = System.currentTimeMillis();
        StoredUser stored = new StoredUser(id, cleanName, passwordHash, now);
        usersByKey.put(key, stored);
        usersById.put(id, stored);
        return stored.toPublicUser();
    }

    @Override
    public Optional<AccountRecord> findAccountByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        StoredUser stored = usersByKey.get(normalizeKey(username));
        if (stored == null) {
            return Optional.empty();
        }
        return Optional.of(new AccountRecord(stored.toPublicUser(), stored.passwordHash));
    }

    @Override
    public Optional<User> findUserByUsername(String username) {
        if (username == null || username.isBlank()) {
            return Optional.empty();
        }
        StoredUser stored = usersByKey.get(normalizeKey(username));
        return stored == null ? Optional.empty() : Optional.of(stored.toPublicUser());
    }

    @Override
    public List<User> listAllUsers() {
        List<User> list = new ArrayList<>();
        for (StoredUser stored : usersById.values()) {
            list.add(stored.toPublicUser());
        }
        list.sort(Comparator.comparing(User::getUsername, String.CASE_INSENSITIVE_ORDER));
        return list;
    }

    @Override
    public void updateLastSeen(int userId, long lastSeenMillis) {
        StoredUser stored = usersById.get(userId);
        if (stored != null) {
            stored.lastSeen = lastSeenMillis;
        }
    }

    @Override
    public synchronized ChatGroup createGroup(String groupName, int creatorUserId) {
        String cleanName = groupName.trim();
        String key = normalizeKey(cleanName);
        if (groupIdsByKey.containsKey(key)) {
            throw new IllegalArgumentException("Group '" + cleanName + "' already exists.");
        }
        StoredUser creator = usersById.get(creatorUserId);
        if (creator == null) {
            throw new IllegalArgumentException("Creator user does not exist.");
        }
        int id = groupIdSeq.getAndIncrement();
        long now = System.currentTimeMillis();
        StoredGroup group = new StoredGroup(id, cleanName, creatorUserId, creator.username, now);
        group.memberIds.add(creatorUserId);
        groupsById.put(id, group);
        groupIdsByKey.put(key, id);
        return new ChatGroup(id, cleanName, creatorUserId, creator.username, now, true, 1,
                List.of(creator.username));
    }

    @Override
    public boolean joinGroup(int groupId, int userId) {
        StoredGroup group = groupsById.get(groupId);
        if (group == null) {
            throw new IllegalArgumentException("Group not found: " + groupId);
        }
        if (!usersById.containsKey(userId)) {
            throw new IllegalArgumentException("User not found: " + userId);
        }
        group.memberIds.add(userId);
        return true;
    }

    @Override
    public Optional<ChatGroup> findGroupById(int groupId) {
        StoredGroup group = groupsById.get(groupId);
        if (group == null) {
            return Optional.empty();
        }
        List<String> memberNames = listGroupMemberUsernames(groupId);
        return Optional.of(new ChatGroup(
                group.groupId,
                group.groupName,
                group.createdBy,
                group.createdByUsername,
                group.createdAt,
                false,
                memberNames.size(),
                memberNames));
    }

    @Override
    public boolean isGroupMember(int groupId, int userId) {
        StoredGroup group = groupsById.get(groupId);
        if (group == null) {
            return false;
        }
        synchronized (group.memberIds) {
            return group.memberIds.contains(userId);
        }
    }

    @Override
    public List<ChatGroup> listGroupsForUser(int userId) {
        List<ChatGroup> result = new ArrayList<>();
        for (StoredGroup group : groupsById.values()) {
            boolean member;
            synchronized (group.memberIds) {
                member = group.memberIds.contains(userId);
            }
            List<String> memberNames = listGroupMemberUsernames(group.groupId);
            result.add(new ChatGroup(
                    group.groupId,
                    group.groupName,
                    group.createdBy,
                    group.createdByUsername,
                    group.createdAt,
                    member,
                    memberNames.size(),
                    memberNames));
        }
        result.sort(Comparator.comparing(ChatGroup::getGroupName, String.CASE_INSENSITIVE_ORDER));
        return result;
    }

    @Override
    public List<String> listGroupMemberUsernames(int groupId) {
        StoredGroup group = groupsById.get(groupId);
        if (group == null) {
            return List.of();
        }
        List<Integer> memberIds;
        synchronized (group.memberIds) {
            memberIds = new ArrayList<>(group.memberIds);
        }
        List<String> usernames = new ArrayList<>(memberIds.size());
        for (int uid : memberIds) {
            StoredUser user = usersById.get(uid);
            if (user != null) {
                usernames.add(user.username);
            }
        }
        usernames.sort(String.CASE_INSENSITIVE_ORDER);
        return usernames;
    }

    @Override
    public ChatMessage savePrivateMessage(int senderId, int receiverId, String content, long timestamp) {
        StoredUser sender = usersById.get(senderId);
        StoredUser receiver = usersById.get(receiverId);
        if (sender == null || receiver == null) {
            throw new IllegalArgumentException("Sender or receiver does not exist.");
        }
        long id = messageIdSeq.getAndIncrement();
        ChatMessage msg = new ChatMessage(
                id,
                senderId,
                sender.username,
                receiverId,
                receiver.username,
                null,
                null,
                content,
                timestamp,
                "SENT");
        messages.add(msg);
        return msg;
    }

    @Override
    public ChatMessage saveGroupMessage(int senderId, int groupId, String content, long timestamp) {
        StoredUser sender = usersById.get(senderId);
        StoredGroup group = groupsById.get(groupId);
        if (sender == null || group == null) {
            throw new IllegalArgumentException("Sender or group does not exist.");
        }
        long id = messageIdSeq.getAndIncrement();
        ChatMessage msg = new ChatMessage(
                id,
                senderId,
                sender.username,
                null,
                null,
                groupId,
                group.groupName,
                content,
                timestamp,
                "DELIVERED");
        messages.add(msg);
        return msg;
    }

    @Override
    public List<ChatMessage> getPrivateHistory(int userIdA, int userIdB, int limit) {
        List<ChatMessage> filtered = new ArrayList<>();
        for (ChatMessage m : messages) {
            if (m.getGroupId() == null && m.getReceiverId() != null) {
                boolean ab = m.getSenderId() == userIdA && m.getReceiverId() == userIdB;
                boolean ba = m.getSenderId() == userIdB && m.getReceiverId() == userIdA;
                if (ab || ba) {
                    filtered.add(m);
                }
            }
        }
        if (limit > 0 && filtered.size() > limit) {
            return new ArrayList<>(filtered.subList(filtered.size() - limit, filtered.size()));
        }
        return filtered;
    }

    @Override
    public List<ChatMessage> getGroupHistory(int groupId, int limit) {
        List<ChatMessage> filtered = new ArrayList<>();
        for (ChatMessage m : messages) {
            if (m.getGroupId() != null && m.getGroupId() == groupId) {
                filtered.add(m);
            }
        }
        if (limit > 0 && filtered.size() > limit) {
            return new ArrayList<>(filtered.subList(filtered.size() - limit, filtered.size()));
        }
        return filtered;
    }
}
