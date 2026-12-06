# ChatSphere — Viva Questions & Answers

### 1. Why did ChatSphere choose TCP (`Socket` / `ServerSocket`) instead of UDP (`DatagramSocket`)?
**Answer:** Chat applications require reliable, in-order, lossless delivery of messages and authentication commands. TCP provides guaranteed delivery, automatic retransmission, congestion/flow control, and ordered byte streams. UDP is connectionless and unreliable without building custom acknowledgment and ordering layers.

### 2. What is the "TCP stream boundary problem" and how does ChatSphere solve it?
**Answer:** TCP treats data as a continuous stream of bytes rather than discrete packets. A single `read()` may receive half a message (fragmentation) or two messages stuck together (coalescing). ChatSphere solves this in `ProtocolCodec` using **4-byte big-endian length-prefixed framing**: every JSON payload is preceded by its exact UTF-8 byte length `N`, and `DataInputStream.readFully(new byte[N])` reconstructs the exact message boundary regardless of how TCP chunks the bytes.

### 3. Why is multithreading necessary on the central server?
**Answer:** `ServerSocket.accept()` and `InputStream.read()` are blocking calls. Without multithreading, handling Client 1's socket reads would prevent the server from accepting Client 2 or delivering messages to Clients 3, 4, and 5. ChatSphere uses an `ExecutorService` thread pool to run each `ClientHandler` concurrently.

### 4. How does ChatSphere prevent one slow client from blocking all other clients during a group broadcast?
**Answer:** Each `ClientHandler` has a bounded `LinkedBlockingQueue<Message>` (capacity 512) and a dedicated daemon writer thread (`chatsphere-writer-*`). When `MessageRouter` broadcasts a group message, it calls `outboundQueue.offer(message)` in $O(1)$ time without waiting on socket writes. If a slow consumer's queue fills up, that specific slow connection is closed rather than stalling other clients.

### 5. Why should Java Swing clients never perform TCP socket calls directly on the Event Dispatch Thread (EDT)?
**Answer:** Swing is single-threaded for UI painting and event handling on the EDT. Performing blocking socket connections or `CompletableFuture.get()` on the EDT freezes the entire window. ChatSphere runs network requests in `SwingWorker` background threads and marshals all incoming listener UI updates onto the EDT using `SwingUtilities.invokeLater(...)`.

### 6. How does ChatSphere ensure user passwords are stored securely?
**Answer:** Passwords are never stored or logged in plaintext. Before saving to MySQL, `SecurityUtils.hashPassword` computes a salted BCrypt hash (`BCrypt.hashpw` with cost factor 10). During login, `SecurityUtils.verifyPassword` verifies the candidate password against the stored hash using `BCrypt.checkpw`. Furthermore, `Message.toString()` redacts password fields.

### 7. Why should desktop clients never connect directly to the MySQL database?
**Answer:** Embedding MySQL credentials in client applications allows anyone to extract the credentials and bypass authorization rules (e.g., reading other users' private messages). In ChatSphere, only the central server communicates with MySQL via `DatabaseConnection` and `MySqlChatRepository`. Clients communicate exclusively with the server over TCP.

### 8. How does ChatSphere prevent SQL Injection and unauthorized message access?
**Answer:** Every JDBC query in `MySqlChatRepository` uses `PreparedStatement` with `?` parameter placeholders. For authorization, `MessageRouter` binds the authenticated `User` to the server-side `ClientHandler` session at login and always derives the sender identity from that authenticated session—preventing sender spoofing and restricting `CHAT_HISTORY` queries strictly to the logged-in user's own conversations and joined groups.

### 9. Explain the difference between `SENT` and `DELIVERED` statuses in ChatSphere.
**Answer:** When User A sends a `PRIVATE_MESSAGE` to User B, the server first persists it in MySQL. If User B currently has an active online `ClientHandler` in `ServerManager`, the server pushes the frame immediately over TCP and returns `DELIVERY_STATUS = "DELIVERED"` to User A. If User B is offline, the message remains safely stored in `messages` for when User B logs in and loads history, and User A receives `DELIVERY_STATUS = "SENT"`.

### 10. What happens if a client crashes or loses network connectivity abruptly without clicking Logout?
**Answer:** When the remote TCP socket closes unexpectedly, `ProtocolCodec.readFrame` throws `EOFException` or `SocketException`. The `finally` block in `ClientHandler.run()` closes the socket resources and invokes `MessageRouter.handleDisconnect(this)`, which removes the user from `ServerManager`, records `last_seen` in MySQL, and broadcasts `STATUS_UPDATE (OFFLINE)` and an updated `USER_LIST` to all remaining online clients.

### 11. What is the role of `setTcpNoDelay(true)` in `ClientHandler` and `NetworkManager`?
**Answer:** `setTcpNoDelay(true)` disables Nagle's algorithm on the TCP socket so small real-time chat frames are transmitted immediately without waiting for small-packet buffering delays.

### 12. Describe the 4 database tables in `chatsphere_db`.
**Answer:**
1. `users`: Stores `user_id` (PK), unique `username`, `password_hash`, `last_seen`, and `created_at`.
2. `chat_groups`: Stores `group_id` (PK), unique `group_name`, `created_by` (FK to `users`), and `created_at`.
3. `group_members`: Composite PK `(group_id, user_id)` mapping users to joined groups with `joined_at`.
4. `messages`: Stores `message_id` (PK), `sender_id` (FK), nullable `receiver_id` (FK for private messages), nullable `group_id` (FK for group messages), `message_content`, and `timestamp`, indexed for fast conversation retrieval.
