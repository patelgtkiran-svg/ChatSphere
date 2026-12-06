# ChatSphere – Multi-Client Real-Time Chat Application

A complete desktop-based multi-client real-time messaging system built using **Java TCP Socket Programming**, **Multithreading**, **Java Swing**, **MySQL (JDBC)**, and **Apache Maven**.

---

## Development Stages (All Completed)

- [x] **Stage 1:** Maven project structure and dependencies
- [x] **Stage 2:** TCP server (`ServerSocket`) and basic client (`Socket`) connection
- [x] **Stage 3:** Multi-client communication and non-blocking message broadcasting
- [x] **Stage 4:** Private messaging, group creation/joining, delivery status, and presence
- [x] **Stage 5:** Java Swing login and registration screens (dark navy/blue theme)
- [x] **Stage 6:** Main Swing chat dashboard (`ContactPanel`, `MessagePanel`, custom bubbles)
- [x] **Stage 7:** MySQL integration (`chatsphere_db`, JDBC `PreparedStatement`, chat history)
- [x] **Stage 8:** Automated 5-client end-to-end & Swing UI verification (17/17 JUnit 5 tests passing)
- [x] **Stage 9:** Complete college project documentation, architecture diagrams, and viva Q&A

---

## Key Features

- **Real-Time TCP Networking:** Length-prefixed UTF-8 JSON framing (`ProtocolCodec`) handles partial TCP reads and coalesced frames cleanly.
- **Non-Blocking Multi-Client Server:** `ExecutorService` worker pool + per-client bounded outbound `BlockingQueue` prevents a slow client from stalling other users.
- **Secure Authentication:** Registration and login with BCrypt password hashing (`jbcrypt`) and unique username validation.
- **Private & Group Messaging:** Real-time 1-on-1 private chat (`SENT` / `DELIVERED` status) plus creating/joining group rooms, viewing group members with live status, and broadcasting to group members.
- **Live Presence & History:** Real-time online/offline indicators, `last_seen` timestamps, unread message badges, date dividers, and persistent MySQL chat history.
- **Modern Swing & Browser UIs:** Dark navy and blue Swing desktop interface (`LoginFrame`, `ChatFrame`, `MessagePanel`) plus a live HTML/CSS/JS browser frontend (`http://localhost:8080`) bridged via RFC 6455 WebSockets (`WebBridgeServer`) to real TCP sockets.

---

## Project Structure

```text
ChatSphere/
├── src/main/java/com/chatsphere/
│   ├── config/        # ConfigManager (properties & env overrides)
│   ├── server/        # ChatServer, ClientHandler, ServerManager, MessageRouter, SecurityUtils
│   ├── client/        # ChatClient, NetworkManager, MessageListener
│   ├── web/           # WebBridgeServer (HTTP static frontend + WebSocket-to-TCP bridge)
│   ├── gui/           # UiTheme, LoginFrame, RegisterFrame, ChatFrame, ContactPanel, MessagePanel
│   ├── database/      # ChatRepository, DatabaseConnection, MySqlChatRepository, InMemoryChatRepository
│   ├── models/        # User, ChatMessage, ChatGroup
│   └── protocol/      # Message, MessageType, ProtocolCodec
├── src/main/resources/
│   ├── config.properties
│   └── web/           # Browser UI (index.html, styles.css, app.js)
├── src/test/java/com/chatsphere/
│   ├── Stage1SetupTest.java
│   ├── NetworkingAndRoutingTest.java
│   ├── FiveClientEndToEndTest.java
│   ├── SwingUiIntegrationTest.java
│   └── WebBridgeTest.java
├── database/
│   └── chatsphere.sql
├── docs/
│   ├── PROJECT_REPORT.md
│   └── VIVA_QUESTIONS.md
├── scripts/
│   ├── run-server.bat
│   └── run-client.bat
├── pom.xml
└── README.md
```

---

## Build & Test Instructions

Ensure **JDK 17+** and **Apache Maven 3.9+** are installed.

```powershell
# Compile, run all 17 JUnit 5 tests, and build target/chatsphere-1.0.0.jar
mvn clean package
```

If Maven is not on your system `PATH` (e.g., located at `C:\tools\apache-maven-3.9.11`):

```powershell
C:\tools\apache-maven-3.9.11\bin\mvn.cmd clean package
```

---

## MySQL Database Setup (`chatsphere_db`)

1. Start **MySQL Server 8.0+**.
2. Initialize the database (optional—the server also creates missing tables automatically if credentials are valid):
   ```powershell
   mysql -u root -p < database\chatsphere.sql
   ```
3. Configure your MySQL credentials via environment variable (recommended) or `src\main\resources\config.properties`:
   ```powershell
   $env:CHATSPHERE_DB_USERNAME = "root"
   $env:CHATSPHERE_DB_PASSWORD = "your_mysql_password"
   ```

---

## Running the Complete Application

### 1. Start the Central TCP Server

- **Default Startup (uses MySQL if configured/running, otherwise automatically falls back to in-memory demo mode):**
  ```powershell
  scripts\run-server.bat
  ```
- **Force In-Memory Mode (no MySQL connection attempt):**
  ```powershell
  scripts\run-server.bat --in-memory
  ```
- **Strict MySQL Mode (exits with error if MySQL is unreachable):**
  ```powershell
  scripts\run-server.bat --require-mysql
  ```

### 2. Launch Clients (Desktop Swing & Browser Web UI)

- **Browser Web UI (auto-started with the server):** Open `http://localhost:8080` in multiple browser tabs to chat alongside desktop Swing clients (or run `scripts\run-web.bat` standalone).
- **Desktop Swing Clients (5+ Simultaneous Clients):** Run `scripts\run-client.bat` multiple times (or execute `javaw -cp target\chatsphere-1.0.0.jar com.chatsphere.gui.LoginFrame`) to open 5 separate desktop windows, register 5 users, sign in, and test private messaging, group creation/joining, offline delivery, and chat history.

---

## Documentation

- **Full College Project Report (20 Sections + Mermaid Diagrams):** [docs/PROJECT_REPORT.md](docs/PROJECT_REPORT.md)
- **Viva Questions & Answers:** [docs/VIVA_QUESTIONS.md](docs/VIVA_QUESTIONS.md)
- **MySQL Initialization Script:** [database/chatsphere.sql](database/chatsphere.sql)
