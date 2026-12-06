package com.chatsphere.client;

import com.chatsphere.protocol.Message;
import com.chatsphere.protocol.ProtocolCodec;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketException;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Low-level TCP socket manager for the ChatSphere desktop client.
 * Handles socket connection, thread-safe framed message sending, and background listening.
 */
public class NetworkManager {

    private static final int CONNECT_TIMEOUT_MS = 5000;

    private final CopyOnWriteArrayList<MessageListener> listeners = new CopyOnWriteArrayList<>();
    private final Object writeLock = new Object();
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private final AtomicBoolean manualClose = new AtomicBoolean(false);

    private Socket socket;
    private DataInputStream input;
    private DataOutputStream output;
    private Thread readerThread;

    /**
     * Opens a TCP connection to the ChatSphere server and starts the background reader thread.
     */
    public synchronized void connect(String host, int port) throws IOException {
        if (connected.get()) {
            return;
        }
        manualClose.set(false);

        Socket newSocket = new Socket();
        newSocket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
        newSocket.setTcpNoDelay(true);

        this.socket = newSocket;
        this.input = new DataInputStream(new BufferedInputStream(newSocket.getInputStream()));
        this.output = new DataOutputStream(new BufferedOutputStream(newSocket.getOutputStream()));
        this.connected.set(true);

        this.readerThread = new Thread(this::readLoop, "chatsphere-client-reader-" + newSocket.getLocalPort());
        this.readerThread.setDaemon(true);
        this.readerThread.start();
    }

    public boolean isConnected() {
        return connected.get() && socket != null && !socket.isClosed();
    }

    public void addListener(MessageListener listener) {
        if (listener != null) {
            listeners.addIfAbsent(listener);
        }
    }

    public void removeListener(MessageListener listener) {
        listeners.remove(listener);
    }

    /**
     * Sends a framed UTF-8 JSON message synchronously over the TCP socket.
     */
    public void sendMessage(Message message) throws IOException {
        if (!isConnected()) {
            throw new IOException("Not connected to ChatSphere server.");
        }
        synchronized (writeLock) {
            ProtocolCodec.writeFrame(output, message);
        }
    }

    private void readLoop() {
        String disconnectReason = "Connection closed by server";
        try {
            while (connected.get() && !Thread.currentThread().isInterrupted()) {
                Message message = ProtocolCodec.readFrame(input);
                for (MessageListener listener : listeners) {
                    listener.onMessageReceived(message);
                }
            }
        } catch (EOFException ex) {
            disconnectReason = "Server closed the connection";
        } catch (SocketException ex) {
            disconnectReason = manualClose.get() ? "Disconnected" : ("Socket error: " + ex.getMessage());
        } catch (IOException ex) {
            disconnectReason = "Network error: " + ex.getMessage();
        } finally {
            boolean wasManual = manualClose.get();
            closeSocketQuietly();
            if (!wasManual) {
                for (MessageListener listener : listeners) {
                    listener.onConnectionLost(disconnectReason);
                }
            }
        }
    }

    /**
     * Gracefully closes the client TCP socket and stops the reader thread.
     */
    public synchronized void disconnect() {
        manualClose.set(true);
        closeSocketQuietly();
    }

    private void closeSocketQuietly() {
        connected.set(false);
        if (socket != null && !socket.isClosed()) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }
}
