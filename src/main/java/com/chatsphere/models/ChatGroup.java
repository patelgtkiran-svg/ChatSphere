package com.chatsphere.models;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Represents a group conversation room in ChatSphere.
 */
public class ChatGroup {

    private int groupId;
    private String groupName;
    private int createdBy;
    private String createdByUsername;
    private long createdAt;
    private boolean joined;
    private int memberCount;
    private List<String> memberUsernames;

    public ChatGroup() {
    }

    public ChatGroup(
            int groupId,
            String groupName,
            int createdBy,
            String createdByUsername,
            long createdAt,
            boolean joined,
            int memberCount) {
        this(groupId, groupName, createdBy, createdByUsername, createdAt, joined, memberCount, List.of());
    }

    public ChatGroup(
            int groupId,
            String groupName,
            int createdBy,
            String createdByUsername,
            long createdAt,
            boolean joined,
            int memberCount,
            List<String> memberUsernames) {
        this.groupId = groupId;
        this.groupName = groupName;
        this.createdBy = createdBy;
        this.createdByUsername = createdByUsername;
        this.createdAt = createdAt;
        this.joined = joined;
        this.memberCount = memberCount;
        this.memberUsernames = memberUsernames != null ? new ArrayList<>(memberUsernames) : new ArrayList<>();
    }

    public int getGroupId() {
        return groupId;
    }

    public void setGroupId(int groupId) {
        this.groupId = groupId;
    }

    public String getGroupName() {
        return groupName;
    }

    public void setGroupName(String groupName) {
        this.groupName = groupName;
    }

    public int getCreatedBy() {
        return createdBy;
    }

    public void setCreatedBy(int createdBy) {
        this.createdBy = createdBy;
    }

    public String getCreatedByUsername() {
        return createdByUsername;
    }

    public void setCreatedByUsername(String createdByUsername) {
        this.createdByUsername = createdByUsername;
    }

    public long getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(long createdAt) {
        this.createdAt = createdAt;
    }

    public boolean isJoined() {
        return joined;
    }

    public void setJoined(boolean joined) {
        this.joined = joined;
    }

    public int getMemberCount() {
        return memberCount;
    }

    public void setMemberCount(int memberCount) {
        this.memberCount = memberCount;
    }

    public List<String> getMemberUsernames() {
        return memberUsernames == null ? List.of() : Collections.unmodifiableList(memberUsernames);
    }

    public void setMemberUsernames(List<String> memberUsernames) {
        this.memberUsernames = memberUsernames != null ? new ArrayList<>(memberUsernames) : new ArrayList<>();
    }

    @Override
    public String toString() {
        return groupName != null ? groupName : "";
    }
}
