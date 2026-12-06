package com.chatsphere.server;

import com.chatsphere.models.User;
import com.chatsphere.protocol.Message;
import com.chatsphere.protocol.ProtocolCodec;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.net.Socket;
import java.net.SocketException;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Handles one client TCP connection on the server.
 * Uses a dedicated bounded outbound queue and writer thread so a slow or stalled
 * client never blocks broadcasts to other connected clients.
 */
public class ClientHandler implements Runnable {

    private static final Logger LOGGER = Logger.getLogger(ClientHandler.class.getName());
    private static final int OUTBOUND_QUEUE_CAPACITY = 512;
    private static final Message POISON_PILL = new Message();

    private final Socket socket;
    private final MessageRouter messageRouter;
    private final DataInputStream input;
    private final DataOutputStream output;
    private final BlockingQueue<Message> outboundQueue = new LinkedBlockingQueue<>(OUTBOUND_QUEUE_CAPACITY);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final Thread writerThread;

    private volatile User authenticatedUser;

    public ClientHandler(Socket socket, MessageRouter messageRouter) throws IOException {
        this.socket = socket;
        this.messageRouter = messageRouter;
        this.socket.setTcpNoDelay(true);
        this.input = new DataInputStream(new BufferedInputStream(socket.getInputStream()));
        this.output = new DataOutputStream(new BufferedOutputStream(socket.getOutputStream()));
        this.writerThread = new Thread(this::runWriterLoop, "chatsphere-writer-" + socket.getPort());
        this.writerThread.setDaemon(true);
        this.writerThread.start();
    }

    public User getAuthenticatedUser() {
        return authenticatedUser;
    }

    public void setAuthenticatedUser(User authenticatedUser) {
        this.authenticatedUser = authenticatedUser;
    }

    public String getRemoteAddress() {
        return socket.getRemoteSocketAddress() != null
                ? socket.getRemoteSocketAddress().toString()
                : "unknown";
    }

    public boolean isClosed() {
        return closed.get();
    }

    /**
     * Enqueues a framed protocol message for non-blocking asynchronous TCP delivery.
     * Drops and disconnects unresponsive slow consumers rather than blocking other clients.
     */
    public boolean send(Message message) {
        if (closed.get() || message == null || message.getType() == null) {
            return false;
        }
        boolean accepted = outboundQueue.offer(message);
        if (!accepted) {
            LOGGER.warning("Outbound queue full for client " + getRemoteAddress()
                    + " (" + (authenticatedUser != null ? authenticatedUser.getUsername() : "unauthenticated")
                    + "); closing slow connection.");
            close();
        }
        return accepted;
    }

    @Override
    public void run() {
        LOGGER.info("Client connected from " + getRemoteAddress());
        try {
            while (!closed.get() && !Thread.currentThread().isInterrupted()) {
                Message incoming = ProtocolCodec.readFrame(input);
                messageRouter.route(this, incoming);
            }
        } catch (EOFException | SocketException ex) {
            if (!closed.get()) {
                String detail = ex.getMessage() != null ? ex.getMessage() : "clean TCP EOF";
                LOGGER.info("Client disconnected (" + getRemoteAddress() + "): " + detail);
            }
        } catch (IOException ex) {
            if (!closed.get()) {
                LOGGER.log(Level.WARNING, "Protocol/network error for client " + getRemoteAddress()
                        + ": " + ex.getMessage());
            }
        } finally {
            close();
            messageRouter.handleDisconnect(this);
        }
    }

    private void runWriterLoop() {
        try {
            while (!closed.get()) {
                Message next = outboundQueue.take();
                if (next == POISON_PILL) {
                    break;
                }
                ProtocolCodec.writeFrame(output, next);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        } catch (IOException ex) {
            if (!closed.get()) {
                LOGGER.fine("Write failed for client " + getRemoteAddress() + ": " + ex.getMessage());
                close();
            }
        }
    }

    /**
     * Closes the client TCP socket and stops the writer thread cleanly.
     */
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        outboundQueue.clear();
        outboundQueue.offer(POISON_PILL);
        try {
            socket.close();
        } catch (IOException ignored) {
        }
        writerThread.interrupt();
    }
}
