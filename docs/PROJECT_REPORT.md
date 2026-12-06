# ChatSphere – Multi-Client Real-Time Chat Application Using Java TCP Socket Programming

**College Mini Project Report — Computer Networks & Java Desktop Engineering**

---

## 1. Abstract

ChatSphere is a desktop-based, multi-client real-time messaging application engineered using **Java TCP Socket Programming**, **Multithreading**, **Java Swing**, and **MySQL (JDBC)**. Designed around a centralized client-server architecture, the system enables five or more simultaneous desktop users to register, authenticate securely via BCrypt password hashing, exchange real-time private and group messages, monitor live online/offline presence with last-seen timestamps, and retrieve persisted chat histories. Every message travels across TCP sockets using a custom 4-byte length-prefixed UTF-8 JSON framing protocol that guarantees deterministic message boundary reconstruction even under TCP stream fragmentation or packet coalescing. All database persistence is isolated strictly on the central server using `PreparedStatement` queries against MySQL (`chatsphere_db`), ensuring zero client-side database exposure.

---

## 2. Introduction

Real-time communication forms the backbone of modern collaborative software, distributed teams, and campus networks. From a Computer Networks perspective, building a reliable chat application demonstrates foundational transport-layer concepts: reliable byte-stream delivery over **TCP (`ServerSocket` / `Socket`)**, application-layer **message framing**, **concurrent I/O handling** using multithreading (`ExecutorService` and dedicated non-blocking outbound writer threads), state management across concurrent clients, and persistent storage via relational databases.

ChatSphere implements an end-to-end desktop messaging ecosystem without relying on web browsers or third-party messaging brokers. Each desktop client runs a dark-themed Java Swing interface connected directly to a central multithreaded Java TCP server on configurable port `5000`.

---

## 3. Problem Statement

Traditional introductory socket exercises often rely on single-threaded blocking console loops or unframed `BufferedReader.readLine()` streams that break when messages contain newlines, suffer from head-of-line blocking when one client stalls, lack persistent authentication and chat history, or improperly expose database credentials inside client code.

The objective of this project is to solve these limitations by designing a production-structured, multi-client TCP chat architecture that supports:
- Concurrent multi-user connectivity (5+ simultaneous clients without blocking)
- Clean length-prefixed UTF-8 framing over TCP byte streams
- Private one-to-one messaging with delivery status indicators and group chat rooms
- Secure BCrypt authentication and server-only MySQL persistence
- Responsive Java Swing desktop GUI with Event Dispatch Thread (EDT) safety

---

## 4. Objectives

1. Develop a real-time multi-client desktop chat application using Java TCP sockets (`ServerSocket` and `Socket`).
2. Support concurrent connections from at least five simultaneous client windows using multithreading (`ExecutorService`).
3. Implement a structured, length-prefixed UTF-8 JSON protocol supporting `LOGIN`, `REGISTER`, `PRIVATE_MESSAGE`, `GROUP_MESSAGE`, `USER_LIST`, `STATUS_UPDATE`, `CHAT_HISTORY`, `CREATE_GROUP`, `JOIN_GROUP`, `LOGOUT`, `ERROR`, `SUCCESS`, `GROUP_LIST`, and `DELIVERY_STATUS`.
4. Provide secure user registration and login using BCrypt password hashing (`jbcrypt`).
5. Implement private messaging with live delivery indicators (`SENT` / `DELIVERED`) and group chat creation/joining/broadcasting.
6. Display live online/offline user lists and offline `last_seen` timestamps.
7. Persist users, groups, group memberships, and chat history in MySQL (`chatsphere_db`) strictly from the central server using JDBC `PreparedStatement`.

---

## 5. Existing System

Conventional basic classroom chat demos suffer from several architectural shortcomings:
- **No Framing Strategy:** Plain newline-delimited strings fail on multi-line messages or partial TCP reads.
- **Blocking I/O:** A slow or unresponsive client socket stalls the central broadcast loop for every other user.
- **No Persistence:** Messages vanish once the server restarts, and user accounts are hardcoded or unhashed.
- **Tight Coupling:** Clients connect directly to databases or mix network I/O onto the Swing UI thread, causing GUI freezes.

---

## 6. Proposed System

ChatSphere introduces a layered, decoupled client-server design:
- **Central Multithreaded Server (`ChatServer`, `ServerManager`, `ClientHandler`, `MessageRouter`):** Accepts TCP connections on port `5000`, executes each client session inside a thread pool, isolates slow consumers using bounded `BlockingQueue<Message>` outbound queues with per-client writer threads, and routes validated messages strictly between authenticated sessions.
- **Length-Prefixed UTF-8 Protocol (`ProtocolCodec`, `Message`, `MessageType`):** Prefixes every JSON payload with a 4-byte big-endian integer length header and validates frame bounds (`<= 1 MiB`), preventing partial-read corruption.
- **Server-Only MySQL Persistence (`DatabaseConnection`, `MySqlChatRepository`):** Stores hashed passwords, group memberships, and chat messages using parameterized SQL queries.
- **Modern Swing Desktop Client (`LoginFrame`, `RegisterFrame`, `ChatFrame`, `ContactPanel`, `MessagePanel`):** Executes socket operations via `SwingWorker` and background daemon reader threads while updating UI components safely via `SwingUtilities.invokeLater`.

---

## 7. System Requirements

### Hardware Requirements
- **Processor:** Dual-core CPU (Intel i3 / AMD Ryzen 3 or higher)
- **RAM:** Minimum 4 GB (8 GB recommended for running server + 5 client JVMs + MySQL)
- **Network:** Loopback (`127.0.0.1`) for single-machine demo or LAN/Wi-Fi for multi-host demo
- **Storage:** 200 MB free disk space

### Software Requirements
- **Operating System:** Windows 10/11, Linux, or macOS
- **Java Development Kit:** JDK 17, JDK 21, or newer (project targets Java 17 bytecode)
- **Build Tool:** Apache Maven 3.9+
- **Database:** MySQL Server 8.0+
- **Libraries (managed via `pom.xml`):** `mysql-connector-j` 9.1.0, `gson` 2.11.0, `jbcrypt` 0.4, `junit-jupiter` 5.10.3

---

## 8. System Architecture

ChatSphere separates responsibilities into five clean packages:
1. **`com.chatsphere.protocol` & `com.chatsphere.models`:** Shared wire schema, `MessageType` enum, `ProtocolCodec`, and immutable/POJO domain objects (`User`, `ChatMessage`, `ChatGroup`).
2. **`com.chatsphere.server`:** `ChatServer` (`ServerSocket` accept loop + graceful shutdown), `ClientHandler` (framed reader + non-blocking outbound queue writer), `ServerManager` (concurrent online session registry), `MessageRouter` (authorization, validation, routing), and `SecurityUtils` (BCrypt + regex validation).
3. **`com.chatsphere.database`:** `ChatRepository` interface, `DatabaseConnection` (JDBC + schema bootstrap), `MySqlChatRepository` (`PreparedStatement` DAOs), and `InMemoryChatRepository` (for unit/offline tests).
4. **`com.chatsphere.client`:** `NetworkManager` (TCP socket + daemon reader thread), `ChatClient` (correlated `CompletableFuture` requests + async `MessageListener` events), and `MessageListener`.
5. **`com.chatsphere.gui`:** Dark navy/blue Swing interface (`UiTheme`, `LoginFrame`, `RegisterFrame`, `ChatFrame`, `ContactPanel`, `MessagePanel`).

---

## 9. TCP Communication Workflow

Every packet sent across TCP follows a strict 4-byte length-prefixed UTF-8 JSON frame format:

`[ 4-byte Big-Endian Length N ] [ N bytes of UTF-8 JSON payload ]`

```mermaid
sequenceDiagram
    participant C1 as "Client 1 (Alice)"
    participant S as "ChatServer / MessageRouter"
    participant DB as "MySQL (chatsphere_db)"
    participant C2 as "Client 2 (Bob)"

    C1->>S: TCP Connect (Socket 5000)
    C1->>S: Frame[LOGIN alice + password]
    S->>DB: SELECT user + password_hash
    DB-->>S: AccountRecord (BCrypt checkpw)
    S-->>C1: Frame[SUCCESS + USER_LIST + GROUP_LIST]
    S-->>C2: Frame[STATUS_UPDATE ONLINE + USER_LIST]

    C1->>S: Frame[PRIVATE_MESSAGE to bob]
    S->>DB: INSERT INTO messages (sender, receiver)
    DB-->>S: message_id
    S-->>C2: Frame[PRIVATE_MESSAGE from alice]
    S-->>C1: Frame[DELIVERY_STATUS DELIVERED]

    C2->>S: TCP Close / LOGOUT
    S->>DB: UPDATE users SET last_seen
    S-->>C1: Frame[STATUS_UPDATE OFFLINE + USER_LIST]
```

---

## 10. Client-Server Architecture Diagram

```mermaid
flowchart LR
    subgraph Clients["Desktop Swing Clients (No DB Access)"]
        C1["Client 1: Alice (ChatClient + Swing UI)"]
        C2["Client 2: Bob (ChatClient + Swing UI)"]
        C3["Client 3: Charlie (ChatClient + Swing UI)"]
        C4["Client 4: Diana (ChatClient + Swing UI)"]
        C5["Client 5: Ethan (ChatClient + Swing UI)"]
    end

    subgraph Server["Central ChatSphere TCP Server (Port 5000)"]
        SS["ChatServer (ServerSocket + ExecutorService)"]
        CH["ClientHandler Pool (Reader + Bounded Queue Writer)"]
        SM["ServerManager (ConcurrentHashMap Online Sessions)"]
        MR["MessageRouter (Auth, Private, Group, History)"]
    end

    DB[("MySQL 8.0 Server: chatsphere_db")]

    C1 <-->|"Length-Prefixed UTF-8 TCP"| SS
    C2 <-->|"Length-Prefixed UTF-8 TCP"| SS
    C3 <-->|"Length-Prefixed UTF-8 TCP"| SS
    C4 <-->|"Length-Prefixed UTF-8 TCP"| SS
    C5 <-->|"Length-Prefixed UTF-8 TCP"| SS

    SS --> CH
    CH <--> MR
    MR <--> SM
    MR <-->|"JDBC PreparedStatement"| DB
```

---

## 11. UML Use Case Diagram

```mermaid
flowchart LR
    User(["ChatSphere User"])
    ServerAdmin(["Server Operator"])

    UC1["Register Account"]
    UC2["Login & Authenticate"]
    UC3["View Online/Offline Contacts & Last Seen"]
    UC4["Send & Receive Private Messages"]
    UC5["Create Chat Group"]
    UC6["Join Available Group"]
    UC7["Send & Receive Group Messages"]
    UC8["Browse & Refresh Chat History"]
    UC9["Logout Safely"]
    UC10["Start / Monitor / Shutdown TCP Server"]

    User --> UC1
    User --> UC2
    User --> UC3
    User --> UC4
    User --> UC5
    User --> UC6
    User --> UC7
    User --> UC8
    User --> UC9
    ServerAdmin --> UC10
```

---

## 12. Data Flow Diagram

### Level 0 Context Diagram

```mermaid
flowchart LR
    Client["Desktop User (Swing Client)"] -->|"Credentials, Messages, Group Actions (TCP)"| System["ChatSphere Central Server"]
    System -->|"Live Messages, Presence, History (TCP)"| Client
    System <-->|"SQL Queries & Results (JDBC)"| MySQL[("MySQL chatsphere_db")]
```

### Level 1 DFD

```mermaid
flowchart TD
    U["User Input (Login / Chat / Group)"] -->|"1. Frame Request"| P1["1.0 Protocol Codec & Validation"]
    P1 -->|"2. Auth Request"| P2["2.0 Authentication & Session Manager"]
    P2 <-->|"BCrypt Check & User CRUD"| D1[("users table")]
    P2 -->|"Presence Broadcast"| P5["5.0 Online Presence & Status Broadcaster"]
    P1 -->|"3. Chat Packet"| P3["3.0 Private & Group Message Router"]
    P3 <-->|"Membership Verification"| D2[("chat_groups & group_members")]
    P3 -->|"Persist Message"| D3[("messages table")]
    P1 -->|"4. History Request"| P4["4.0 Authorized History Loader"]
    D3 -->|"Filtered Chronological Rows"| P4
    P3 -->|"Push Frame"| Out["Connected Client Sockets"]
    P4 -->|"CHAT_HISTORY Frame"| Out
    P5 -->|"USER_LIST / STATUS_UPDATE"| Out
```

---

## 13. Database ER Diagram

```mermaid
erDiagram
    USERS {
        int user_id PK
        varchar username UK
        varchar password_hash
        bigint last_seen
        timestamp created_at
    }

    CHAT_GROUPS {
        int group_id PK
        varchar group_name UK
        int created_by FK
        timestamp created_at
    }

    GROUP_MEMBERS {
        int group_id PK,FK
        int user_id PK,FK
        timestamp joined_at
    }

    MESSAGES {
        bigint message_id PK
        int sender_id FK
        int receiver_id FK
        int group_id FK
        text message_content
        timestamp timestamp
    }

    USERS ||--o{ CHAT_GROUPS : "creates"
    USERS ||--o{ GROUP_MEMBERS : "joins"
    CHAT_GROUPS ||--o{ GROUP_MEMBERS : "contains"
    USERS ||--o{ MESSAGES : "sends"
    USERS ||--o{ MESSAGES : "receives_private"
    CHAT_GROUPS ||--o{ MESSAGES : "receives_group"
```

---

## 14. Module Descriptions

- **`config.ConfigManager`:** Loads `config.properties` from classpath and external override paths with environment variable support (`CHATSPHERE_DB_PASSWORD`, etc.).
- **`protocol` (`MessageType`, `Message`, `ProtocolCodec`):** Defines the 14 protocol message types and handles length-prefixed UTF-8 JSON framing with a 1 MiB safety limit.
- **`models` (`User`, `ChatMessage`, `ChatGroup`):** Lightweight domain POJOs shared across server, client, and Swing UI.
- **`server` (`ChatServer`, `ServerManager`, `ClientHandler`, `MessageRouter`, `SecurityUtils`):** Multithreaded TCP server, active session tracking, per-client non-blocking outbound queue, BCrypt verification, and strict authorization rules.
- **`database` (`ChatRepository`, `DatabaseConnection`, `MySqlChatRepository`, `InMemoryChatRepository`):** JDBC driver connection management, automatic idempotent DDL schema creation, and parameterized SQL DAOs.
- **`client` (`NetworkManager`, `ChatClient`, `MessageListener`):** Client socket lifecycle, synchronized frame writing, daemon reader loop, and `CompletableFuture` request correlation.
- **`gui` (`UiTheme`, `LoginFrame`, `RegisterFrame`, `ChatFrame`, `ContactPanel`, `MessagePanel`):** Dark navy/blue desktop GUI with custom-painted rounded message bubbles, avatar status dots, unread badges, and `SwingWorker` background execution.

---

## 15. Implementation Details

- **Preventing Partial-Read & Coalescing Bugs:** `ProtocolCodec.writeFrame` writes `DataOutputStream.writeInt(payload.length)` followed by the UTF-8 payload. `ProtocolCodec.readFrame` reads the 4-byte integer length and uses `DataInputStream.readFully(byte[])` to block until the exact frame length arrives.
- **Preventing Slow-Client Blocking:** Each `ClientHandler` maintains a `LinkedBlockingQueue<Message>` (capacity 512) drained by a dedicated daemon writer thread. `MessageRouter` never performs blocking socket I/O during broadcasts.
- **Security Controls:** Passwords use `BCrypt.hashpw` (cost 10) and are redacted (`[REDACTED]`) in `Message.toString()`. Private history queries filter strictly on `(sender_id = requester AND receiver_id = peer) OR (sender_id = peer AND receiver_id = requester)` using the server-authenticated session ID, never trusting client-supplied sender strings.

---

## 16. Testing and Results

Automated verification via JUnit 5 (`mvn clean test`) covers **17 test cases** across 4 suites:

| Test Suite | Tests | Scope Verified | Status |
| :--- | :---: | :--- | :---: |
| `Stage1SetupTest` | 5 | Config loading, Gson UTF-8, BCrypt, MySQL driver, Swing/Socket APIs | Passed (5/5) |
| `NetworkingAndRoutingTest` | 6 | Chunked/coalesced framing, invalid frame rejection, registration/login/logout, private PM + offline history + isolation, group membership authorization, disconnect `last_seen` | Passed (6/6) |
| `FiveClientEndToEndTest` | 3 | Full 12-step 5-client scenario (`alice`, `bob`, `charlie`, `diana`, `ethan`), Swing components, DB error handling | Passed (3/3) |
| `SwingUiIntegrationTest` | 3 | Login/Register button geometry & toggles, compact message bubbles, live `ChatFrame` TCP contacts/groups/messaging | Passed (3/3) |
| **Total** | **17** | **All unit, integration, Swing UI, and 5-client TCP scenarios** | **17/17 Passed (0 Skipped)** |

---

## 17. Advantages and Limitations

### Advantages
- Genuine TCP socket implementation with resilient length-prefixed framing.
- Non-blocking per-client outbound queues prevent one lagging client from freezing broadcasts.
- Clean separation between network layer, persistence layer, and Swing UI.
- Secure BCrypt password storage and SQL-injection-proof `PreparedStatement` queries.

### Limitations
- Currently communicates over plaintext TCP sockets (no TLS/SSL socket wrapping yet).
- Supports text messaging without binary file/image attachments.
- Designed around a single central server instance (no horizontal multi-server clustering).

---

## 18. Conclusion

ChatSphere successfully fulfills all academic and technical objectives for a Computer Networks desktop chat system. It demonstrates multi-client TCP server concurrency, reliable UTF-8 stream framing, real-time private and group routing, live presence synchronization, BCrypt security, MySQL chat history persistence, and an intuitive Java Swing desktop user interface verified across five simultaneous connected clients.

---

## 19. Future Enhancements

1. **TLS/SSL Encryption (`SSLSocket` / `SSLServerSocket`):** Encrypt client-server TCP traffic in transit.
2. **Typing Indicators & Read Receipts:** Live typing status notifications and read timestamps.
3. **File & Media Sharing:** Chunked file transfer over TCP sockets.
4. **End-to-End Encryption:** Client-side asymmetric/symmetric key exchange for private chats.
5. **HikariCP Connection Pooling:** Production-grade JDBC connection pooling for high concurrency.

---

## 20. References

1. Kurose, J. F., & Ross, K. W. *Computer Networking: A Top-Down Approach*. Pearson.
2. Oracle Java SE Documentation — *Custom Networking & `java.net.ServerSocket` / `Socket`*.
3. Oracle Java Swing Documentation — *Concurrency in Swing (`SwingUtilities`, `SwingWorker`)*.
4. MySQL 8.0 Reference Manual & Connector/J Developer Guide.
5. Mindrot `jBCrypt` Documentation — Blowfish Password Hashing.
