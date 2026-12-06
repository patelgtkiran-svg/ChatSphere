package com.chatsphere.protocol;

/**
 * Supported message types in the ChatSphere TCP application protocol.
 */
public enum MessageType {
    LOGIN,
    REGISTER,
    PRIVATE_MESSAGE,
    GROUP_MESSAGE,
    USER_LIST,
    GROUP_LIST,
    STATUS_UPDATE,
    CHAT_HISTORY,
    CREATE_GROUP,
    JOIN_GROUP,
    DELIVERY_STATUS,
    LOGOUT,
    ERROR,
    SUCCESS
}
