package com.chatsphere.protocol;

import com.chatsphere.models.ChatGroup;
import com.chatsphere.models.ChatMessage;
import com.chatsphere.models.User;

import java.util.List;
import java.util.UUID;

/**
 * Structured TCP protocol packet serialized as UTF-8 JSON inside a length-prefixed frame.
 */
public class Message {

    private MessageType type;
    private String requestId;
    private String action;
    private String sender;
    private String receiver;
    private Integer groupId;
    private String groupName;
    private String content;
    private String password;
    private long timestamp;
    private long messageId;
    private String deliveryStatus;
    private User currentUser;
    private List<User> users;
    private List<ChatGroup> groups;
    private List<ChatMessage> history;

    public Message() {
        this.timestamp = System.currentTimeMillis();
    }

    public Message(MessageType type) {
        this();
        this.type = type;
    }

    public static Message withNewRequestId(MessageType type) {
        Message msg = new Message(type);
        msg.setRequestId(UUID.randomUUID().toString());
        return msg;
    }

    public static Message success(String requestId, String content) {
        Message msg = new Message(MessageType.SUCCESS);
        msg.setRequestId(requestId);
        msg.setContent(content);
        return msg;
    }

    public static Message error(String requestId, String errorMessage) {
        Message msg = new Message(MessageType.ERROR);
        msg.setRequestId(requestId);
        msg.setContent(errorMessage);
        return msg;
    }

    public MessageType getType() {
        return type;
    }

    public void setType(MessageType type) {
        this.type = type;
    }

    public String getRequestId() {
        return requestId;
    }

    public void setRequestId(String requestId) {
        this.requestId = requestId;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public String getSender() {
        return sender;
    }

    public void setSender(String sender) {
        this.sender = sender;
    }

    public String getReceiver() {
        return receiver;
    }

    public void setReceiver(String receiver) {
        this.receiver = receiver;
    }

    public Integer getGroupId() {
        return groupId;
    }

    public void setGroupId(Integer groupId) {
        this.groupId = groupId;
    }

    public String getGroupName() {
        return groupName;
    }

    public void setGroupName(String groupName) {
        this.groupName = groupName;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getPassword() {
        return password;
    }

    public void setPassword(String password) {
        this.password = password;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public long getMessageId() {
        return messageId;
    }

    public void setMessageId(long messageId) {
        this.messageId = messageId;
    }

    public String getDeliveryStatus() {
        return deliveryStatus;
    }

    public void setDeliveryStatus(String deliveryStatus) {
        this.deliveryStatus = deliveryStatus;
    }

    public User getCurrentUser() {
        return currentUser;
    }

    public void setCurrentUser(User currentUser) {
        this.currentUser = currentUser;
    }

    public List<User> getUsers() {
        return users;
    }

    public void setUsers(List<User> users) {
        this.users = users;
    }

    public List<ChatGroup> getGroups() {
        return groups;
    }

    public void setGroups(List<ChatGroup> groups) {
        this.groups = groups;
    }

    public List<ChatMessage> getHistory() {
        return history;
    }

    public void setHistory(List<ChatMessage> history) {
        this.history = history;
    }

    /**
     * Never exposes password credentials in string representations or logs.
     */
    @Override
    public String toString() {
        return "Message{"
                + "type=" + type
                + ", requestId='" + requestId + '\''
                + ", action='" + action + '\''
                + ", sender='" + sender + '\''
                + ", receiver='" + receiver + '\''
                + ", groupId=" + groupId
                + ", groupName='" + groupName + '\''
                + ", deliveryStatus='" + deliveryStatus + '\''
                + ", timestamp=" + timestamp
                + ", password=" + (password != null ? "[REDACTED]" : "null")
                + '}';
    }
}
