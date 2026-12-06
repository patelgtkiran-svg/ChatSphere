package com.chatsphere.models;

/**
 * Represents a persisted or real-time private or group chat message.
 */
public class ChatMessage {

    private long messageId;
    private int senderId;
    private String senderUsername;
    private Integer receiverId;
    private String receiverUsername;
    private Integer groupId;
    private String groupName;
    private String messageContent;
    private long timestamp;
    private String deliveryStatus;

    public ChatMessage() {
    }

    public ChatMessage(
            long messageId,
            int senderId,
            String senderUsername,
            Integer receiverId,
            String receiverUsername,
            Integer groupId,
            String groupName,
            String messageContent,
            long timestamp,
            String deliveryStatus) {
        this.messageId = messageId;
        this.senderId = senderId;
        this.senderUsername = senderUsername;
        this.receiverId = receiverId;
        this.receiverUsername = receiverUsername;
        this.groupId = groupId;
        this.groupName = groupName;
        this.messageContent = messageContent;
        this.timestamp = timestamp;
        this.deliveryStatus = deliveryStatus;
    }

    public long getMessageId() {
        return messageId;
    }

    public void setMessageId(long messageId) {
        this.messageId = messageId;
    }

    public int getSenderId() {
        return senderId;
    }

    public void setSenderId(int senderId) {
        this.senderId = senderId;
    }

    public String getSenderUsername() {
        return senderUsername;
    }

    public void setSenderUsername(String senderUsername) {
        this.senderUsername = senderUsername;
    }

    public Integer getReceiverId() {
        return receiverId;
    }

    public void setReceiverId(Integer receiverId) {
        this.receiverId = receiverId;
    }

    public String getReceiverUsername() {
        return receiverUsername;
    }

    public void setReceiverUsername(String receiverUsername) {
        this.receiverUsername = receiverUsername;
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

    public String getMessageContent() {
        return messageContent;
    }

    public void setMessageContent(String messageContent) {
        this.messageContent = messageContent;
    }

    public long getTimestamp() {
        return timestamp;
    }

    public void setTimestamp(long timestamp) {
        this.timestamp = timestamp;
    }

    public String getDeliveryStatus() {
        return deliveryStatus;
    }

    public void setDeliveryStatus(String deliveryStatus) {
        this.deliveryStatus = deliveryStatus;
    }
}
