package com.chatsphere.protocol;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Handles reliable TCP framing using a 4-byte big-endian length prefix followed by
 * UTF-8 JSON bytes. Ensures complete frames are reconstructed even when TCP splits
 * or coalesces bytes across reads.
 */
public final class ProtocolCodec {

    /**
     * Maximum allowed frame size (1 MiB) to guard against malformed streams or memory exhaustion.
     */
    public static final int MAX_FRAME_BYTES = 1024 * 1024;

    private static final Gson GSON = new GsonBuilder().create();

    private ProtocolCodec() {
    }

    /**
     * Serializes a protocol message to UTF-8 JSON.
     */
    public static String toJson(Message message) {
        if (message == null || message.getType() == null) {
            throw new IllegalArgumentException("Message and MessageType must not be null");
        }
        return GSON.toJson(message);
    }

    /**
     * Deserializes UTF-8 JSON into a validated {@link Message}.
     */
    public static Message fromJson(String json) throws IOException {
        if (json == null || json.isBlank()) {
            throw new IOException("Empty protocol payload");
        }
        try {
            Message msg = GSON.fromJson(json, Message.class);
            if (msg == null || msg.getType() == null) {
                throw new IOException("Invalid protocol message: missing type");
            }
            return msg;
        } catch (JsonParseException ex) {
            throw new IOException("Malformed JSON protocol message", ex);
        }
    }

    /**
     * Writes a length-prefixed UTF-8 JSON frame to the output stream and flushes immediately.
     */
    public static void writeFrame(DataOutputStream out, Message message) throws IOException {
        byte[] payload = toJson(message).getBytes(StandardCharsets.UTF_8);
        if (payload.length > MAX_FRAME_BYTES) {
            throw new IOException("Outgoing frame exceeds maximum size (" + payload.length + " bytes)");
        }
        out.writeInt(payload.length);
        out.write(payload);
        out.flush();
    }

    /**
     * Reads one complete length-prefixed UTF-8 JSON frame from the input stream.
     *
     * @throws EOFException if the remote peer closed the TCP connection cleanly at a frame boundary
     * @throws IOException  if the stream closes mid-frame, length is invalid, or JSON is malformed
     */
    public static Message readFrame(DataInputStream in) throws IOException {
        int length = in.readInt();
        if (length <= 0 || length > MAX_FRAME_BYTES) {
            throw new IOException("Invalid TCP frame length: " + length);
        }
        byte[] payload = new byte[length];
        in.readFully(payload);
        String json = new String(payload, StandardCharsets.UTF_8);
        return fromJson(json);
    }
}
