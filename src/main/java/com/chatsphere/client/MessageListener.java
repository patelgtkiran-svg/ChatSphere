package com.chatsphere.client;

import com.chatsphere.protocol.Message;

/**
 * Callback interface for asynchronous protocol messages and connection state events
 * received by the ChatSphere client.
 */
public interface MessageListener {

    /**
     * Invoked on the client reader thread whenever a complete framed message arrives from the server.
     */
    void onMessageReceived(Message message);

    /**
     * Invoked if the underlying TCP connection closes unexpectedly or is terminated.
     */
    default void onConnectionLost(String reason) {
    }
}
