(() => {
    "use strict";

    const USERNAME_RE = /^[a-zA-Z0-9_]{3,20}$/;

    const state = {
        ws: null,
        wsReady: false,
        defaultTcpHost: "127.0.0.1",
        defaultTcpPort: 5000,
        activeTcpHost: "127.0.0.1",
        activeTcpPort: 5000,
        currentUser: null,
        users: [],
        groups: [],
        unreadByUser: new Map(),
        unreadByGroup: new Map(),
        privateChats: new Map(),
        groupChats: new Map(),
        activePeer: null,
        activeGroupId: null,
        pendingRequests: new Map(),
        tempIdCounter: -1,
        loggingOut: false
    };

    const el = {
        authScreen: document.getElementById("auth-screen"),
        chatScreen: document.getElementById("chat-screen"),
        bridgePill: document.getElementById("bridge-pill"),
        tabLogin: document.getElementById("tab-login"),
        tabRegister: document.getElementById("tab-register"),
        loginForm: document.getElementById("login-form"),
        registerForm: document.getElementById("register-form"),
        loginUsername: document.getElementById("login-username"),
        loginPassword: document.getElementById("login-password"),
        loginTogglePw: document.getElementById("login-toggle-pw"),
        loginHost: document.getElementById("login-host"),
        loginPort: document.getElementById("login-port"),
        loginStatus: document.getElementById("login-status"),
        loginSubmit: document.getElementById("login-submit"),
        regUsername: document.getElementById("reg-username"),
        regPassword: document.getElementById("reg-password"),
        regConfirm: document.getElementById("reg-confirm"),
        regTogglePw: document.getElementById("reg-toggle-pw"),
        regHost: document.getElementById("reg-host"),
        regPort: document.getElementById("reg-port"),
        registerStatus: document.getElementById("register-status"),
        registerSubmit: document.getElementById("register-submit"),
        sidebar: document.getElementById("sidebar"),
        mobileMenuBtn: document.getElementById("mobile-menu-btn"),
        selfAvatar: document.getElementById("self-avatar"),
        selfUsername: document.getElementById("self-username"),
        logoutBtn: document.getElementById("logout-btn"),
        searchInput: document.getElementById("search-input"),
        searchClear: document.getElementById("search-clear"),
        onlineCount: document.getElementById("online-count"),
        userList: document.getElementById("user-list"),
        newGroupBtn: document.getElementById("new-group-btn"),
        groupList: document.getElementById("group-list"),
        headerAvatar: document.getElementById("header-avatar"),
        headerStatusDot: document.getElementById("header-status-dot"),
        headerTitle: document.getElementById("header-title"),
        headerSubtitle: document.getElementById("header-subtitle"),
        connectionBadge: document.getElementById("connection-badge"),
        membersBtn: document.getElementById("members-btn"),
        refreshBtn: document.getElementById("refresh-btn"),
        messagesArea: document.getElementById("messages-area"),
        messageInput: document.getElementById("message-input"),
        sendBtn: document.getElementById("send-btn"),
        statusBarText: document.getElementById("status-bar-text"),
        endpointText: document.getElementById("endpoint-text"),
        modalBackdrop: document.getElementById("modal-backdrop"),
        modalTitle: document.getElementById("modal-title"),
        modalBody: document.getElementById("modal-body"),
        modalActions: document.getElementById("modal-actions"),
        modalClose: document.getElementById("modal-close")
    };

    function nextRequestId() {
        if (window.crypto && typeof window.crypto.randomUUID === "function") {
            return window.crypto.randomUUID();
        }
        return "req-" + Date.now() + "-" + Math.random().toString(16).slice(2);
    }

    function setAuthStatus(targetEl, text, kind = "") {
        targetEl.textContent = text;
        targetEl.className = "status-text" + (kind ? " " + kind : "");
    }

    function setFooterStatus(text, kind = "") {
        el.statusBarText.textContent = text;
        el.statusBarText.className = "status-bar-text" + (kind ? " " + kind : "");
    }

    function formatTime(epochMillis) {
        if (!epochMillis || epochMillis <= 0) {
            return "";
        }
        return new Date(epochMillis).toLocaleTimeString([], { hour: "2-digit", minute: "2-digit", hour12: false });
    }

    function formatFullDateTime(epochMillis) {
        if (!epochMillis || epochMillis <= 0) {
            return "";
        }
        return new Date(epochMillis).toLocaleString();
    }

    function formatLastSeen(epochMillis) {
        if (!epochMillis || epochMillis <= 0) {
            return "Offline";
        }
        const d = new Date(epochMillis);
        return "Last seen " + d.toLocaleDateString([], { month: "short", day: "2-digit" })
            + ", " + formatTime(epochMillis);
    }

    function formatDateHeader(epochMillis) {
        const d = new Date(epochMillis || Date.now());
        const today = new Date();
        const yesterday = new Date();
        yesterday.setDate(today.getDate() - 1);
        if (d.toDateString() === today.toDateString()) {
            return "Today";
        }
        if (d.toDateString() === yesterday.toDateString()) {
            return "Yesterday";
        }
        return d.toLocaleDateString([], { month: "long", day: "2-digit", year: "numeric" });
    }

    function connectWebSocket() {
        const protocol = window.location.protocol === "https:" ? "wss:" : "ws:";
        const ws = new WebSocket(`${protocol}//${window.location.host}/ws`);
        state.ws = ws;

        ws.addEventListener("open", () => {
            state.wsReady = true;
            el.bridgePill.textContent = "Bridge Ready (WebSocket → TCP)";
            el.bridgePill.className = "bridge-pill ready";
        });

        ws.addEventListener("message", (event) => {
            try {
                const msg = JSON.parse(event.data);
                handleServerMessage(msg);
            } catch (err) {
                console.error("Invalid WebSocket message", err);
            }
        });

        ws.addEventListener("close", () => {
            state.wsReady = false;
            rejectAllPending("WebSocket bridge disconnected");
            el.bridgePill.textContent = "Bridge Disconnected — Reconnecting...";
            el.bridgePill.className = "bridge-pill offline";

            if (state.currentUser && !state.loggingOut) {
                setConnectionDisconnected("Disconnected");
            }
            setTimeout(connectWebSocket, 2000);
        });
    }

    function rejectAllPending(reason) {
        for (const [, pending] of state.pendingRequests) {
            clearTimeout(pending.timer);
            pending.reject(new Error(reason));
        }
        state.pendingRequests.clear();
    }

    function sendCommand(payload) {
        return new Promise((resolve, reject) => {
            if (!state.ws || state.ws.readyState !== WebSocket.OPEN) {
                reject(new Error("WebSocket bridge is not connected yet."));
                return;
            }
            const requestId = nextRequestId();
            const timer = setTimeout(() => {
                state.pendingRequests.delete(requestId);
                reject(new Error("Timed out waiting for server response (" + payload.type + ")"));
            }, 10000);
            state.pendingRequests.set(requestId, { resolve, reject, timer });
            state.ws.send(JSON.stringify({ ...payload, requestId }));
        });
    }

    function handleServerMessage(msg) {
        if (!msg || !msg.type) {
            return;
        }
        if (msg.type === "BRIDGE_INFO") {
            state.defaultTcpHost = msg.tcpHost || "127.0.0.1";
            state.defaultTcpPort = msg.tcpPort || 5000;
            el.loginHost.value = state.defaultTcpHost;
            el.loginPort.value = String(state.defaultTcpPort);
            el.regHost.value = state.defaultTcpHost;
            el.regPort.value = String(state.defaultTcpPort);
            return;
        }
        if (msg.type === "CONNECTION_LOST") {
            if (!state.loggingOut) {
                setConnectionDisconnected("TCP Disconnected");
                setFooterStatus("Connection lost: " + (msg.content || "Server closed connection"), "error");
            }
            return;
        }

        if (msg.requestId && state.pendingRequests.has(msg.requestId)) {
            const pending = state.pendingRequests.get(msg.requestId);
            state.pendingRequests.delete(msg.requestId);
            clearTimeout(pending.timer);
            pending.resolve(msg);
        }

        if (!state.currentUser) {
            return;
        }

        switch (msg.type) {
            case "USER_LIST":
                if (Array.isArray(msg.users)) {
                    applyUserList(msg.users);
                }
                break;
            case "GROUP_LIST":
                if (Array.isArray(msg.groups)) {
                    applyGroupList(msg.groups);
                }
                break;
            case "STATUS_UPDATE":
                if (msg.content) {
                    const online = String(msg.action || "").toUpperCase() === "ONLINE";
                    setFooterStatus(msg.content, online ? "online" : "");
                }
                break;
            case "PRIVATE_MESSAGE":
                handleIncomingPrivate(msg);
                break;
            case "GROUP_MESSAGE":
                handleIncomingGroup(msg);
                break;
            default:
                break;
        }
    }

    function switchAuthTab(mode) {
        const isLogin = mode === "login";
        el.tabLogin.classList.toggle("active", isLogin);
        el.tabRegister.classList.toggle("active", !isLogin);
        el.tabLogin.setAttribute("aria-selected", String(isLogin));
        el.tabRegister.setAttribute("aria-selected", String(!isLogin));
        el.loginForm.classList.toggle("hidden", !isLogin);
        el.registerForm.classList.toggle("hidden", isLogin);
        setAuthStatus(el.loginStatus, "");
        setAuthStatus(el.registerStatus, "");
    }

    function parsePort(raw) {
        const p = Number.parseInt(String(raw).trim(), 10);
        if (!Number.isInteger(p) || p < 1 || p > 65535) {
            return null;
        }
        return p;
    }

    async function submitLogin(event) {
        event.preventDefault();
        const username = el.loginUsername.value.trim();
        const password = el.loginPassword.value;
        const tcpHost = el.loginHost.value.trim();
        const tcpPort = parsePort(el.loginPort.value);

        if (!username || !password) {
            setAuthStatus(el.loginStatus, "Please enter both username and password.", "error");
            return;
        }
        if (!tcpHost || !tcpPort) {
            setAuthStatus(el.loginStatus, "Enter a valid TCP server host and port (1–65535).", "error");
            return;
        }

        el.loginSubmit.disabled = true;
        setAuthStatus(el.loginStatus, `Connecting to ${tcpHost}:${tcpPort}...`, "info");
        try {
            const resp = await sendCommand({
                type: "LOGIN",
                sender: username,
                password,
                tcpHost,
                tcpPort
            });
            if (resp.type === "SUCCESS" && resp.currentUser) {
                enterDashboard(resp, tcpHost, tcpPort);
            } else {
                setAuthStatus(el.loginStatus, resp.content || "Login failed.", "error");
            }
        } catch (err) {
            setAuthStatus(el.loginStatus, err.message, "error");
        } finally {
            el.loginSubmit.disabled = false;
        }
    }

    async function submitRegister(event) {
        event.preventDefault();
        const username = el.regUsername.value.trim();
        const password = el.regPassword.value;
        const confirm = el.regConfirm.value;
        const tcpHost = el.regHost.value.trim();
        const tcpPort = parsePort(el.regPort.value);

        if (!USERNAME_RE.test(username)) {
            setAuthStatus(el.registerStatus, "Username must be 3–20 characters (letters, digits, underscore).", "error");
            return;
        }
        if (!password.trim() || password.length < 6 || password.length > 100) {
            setAuthStatus(el.registerStatus, "Password must be 6–100 non-blank characters.", "error");
            return;
        }
        if (password !== confirm) {
            setAuthStatus(el.registerStatus, "Passwords do not match.", "error");
            return;
        }
        if (!tcpHost || !tcpPort) {
            setAuthStatus(el.registerStatus, "Enter a valid TCP server host and port (1–65535).", "error");
            return;
        }

        el.registerSubmit.disabled = true;
        setAuthStatus(el.registerStatus, `Registering on ${tcpHost}:${tcpPort}...`, "info");
        try {
            const resp = await sendCommand({
                type: "REGISTER",
                sender: username,
                password,
                tcpHost,
                tcpPort
            });
            if (resp.type === "SUCCESS") {
                el.regPassword.value = "";
                el.regConfirm.value = "";
                switchAuthTab("login");
                el.loginUsername.value = username;
                el.loginHost.value = tcpHost;
                el.loginPort.value = String(tcpPort);
                setAuthStatus(el.loginStatus, `Account '${username}' created! You can now sign in.`, "success");
                el.loginPassword.focus();
            } else {
                setAuthStatus(el.registerStatus, resp.content || "Registration failed.", "error");
            }
        } catch (err) {
            setAuthStatus(el.registerStatus, err.message, "error");
        } finally {
            el.registerSubmit.disabled = false;
        }
    }

    function enterDashboard(loginResponse, tcpHost, tcpPort) {
        state.loggingOut = false;
        state.currentUser = loginResponse.currentUser;
        state.activeTcpHost = tcpHost;
        state.activeTcpPort = tcpPort;
        state.unreadByUser.clear();
        state.unreadByGroup.clear();
        state.privateChats.clear();
        state.groupChats.clear();
        state.activePeer = null;
        state.activeGroupId = null;

        el.selfUsername.textContent = state.currentUser.username;
        el.selfAvatar.textContent = state.currentUser.username.charAt(0).toUpperCase();
        el.endpointText.textContent = `TCP ${tcpHost}:${tcpPort}`;
        el.connectionBadge.textContent = "● TCP + WS Connected";
        el.connectionBadge.className = "connection-badge online";
        setFooterStatus(`Connected as ${state.currentUser.username}`, "online");

        el.authScreen.classList.add("hidden");
        el.chatScreen.classList.remove("hidden");
        document.title = `ChatSphere — ${state.currentUser.username}`;

        showEmptyConversation();
        applyUserList(loginResponse.users || []);
        applyGroupList(loginResponse.groups || []);
    }

    function setConnectionDisconnected(label) {
        el.connectionBadge.textContent = "● " + label;
        el.connectionBadge.className = "connection-badge offline";
        el.messageInput.disabled = true;
        el.sendBtn.disabled = true;
        el.refreshBtn.disabled = true;
    }

    function showEmptyConversation() {
        el.headerAvatar.textContent = "C";
        el.headerAvatar.className = "avatar";
        el.headerStatusDot.className = "status-dot hidden";
        el.headerTitle.textContent = "Welcome to ChatSphere";
        el.headerSubtitle.textContent = "Select a contact or join a group from the left sidebar";
        el.headerSubtitle.className = "";
        el.membersBtn.classList.add("hidden");
        el.refreshBtn.disabled = true;
        el.messageInput.disabled = true;
        el.sendBtn.disabled = true;

        el.messagesArea.replaceChildren();
        const empty = document.createElement("div");
        empty.className = "empty-chat";
        const h3 = document.createElement("h3");
        h3.textContent = "Start a Real-Time TCP Conversation";
        const p = document.createElement("p");
        p.textContent = "Pick a user under Direct Messages or create/join a Group Chat on the left.";
        empty.append(h3, p);
        el.messagesArea.appendChild(empty);
    }

    function applyUserList(users) {
        state.users = users.slice();
        renderLists();

        if (state.activePeer) {
            const peer = state.users.find((u) => u.username.toLowerCase() === state.activePeer.toLowerCase());
            if (peer) {
                updateConversationHeader(peer.username, peer.online ? "Online" : formatLastSeen(peer.lastSeen), false, peer.online, true, false);
            }
        }
    }

    function applyGroupList(groups) {
        state.groups = groups.slice();
        renderLists();

        if (state.activeGroupId !== null) {
            const group = state.groups.find((g) => g.groupId === state.activeGroupId);
            if (group) {
                const sub = `Group • ${group.memberCount} ${group.memberCount === 1 ? "member" : "members"}`;
                updateConversationHeader(group.groupName, sub, true, true, true, false);
            }
        }
    }

    function renderLists() {
        const filter = el.searchInput.value.trim().toLowerCase();
        el.searchClear.classList.toggle("hidden", filter.length === 0);

        const selfName = state.currentUser ? state.currentUser.username.toLowerCase() : "";
        let onlineTotal = 0;
        const peers = [];
        for (const u of state.users) {
            if (u.username.toLowerCase() === selfName) {
                continue;
            }
            if (u.online) {
                onlineTotal++;
            }
            if (!filter || u.username.toLowerCase().includes(filter)) {
                peers.push(u);
            }
        }
        peers.sort((a, b) => {
            if (Boolean(a.online) !== Boolean(b.online)) {
                return a.online ? -1 : 1;
            }
            return a.username.localeCompare(b.username, undefined, { sensitivity: "base" });
        });

        el.onlineCount.textContent = `${onlineTotal} online`;
        el.userList.replaceChildren();
        if (peers.length === 0) {
            const empty = document.createElement("li");
            empty.className = "list-empty";
            empty.textContent = filter ? "No matching contacts" : "No other registered users yet";
            el.userList.appendChild(empty);
        } else {
            for (const user of peers) {
                el.userList.appendChild(createUserListItem(user));
            }
        }

        const filteredGroups = state.groups.filter((g) => !filter || g.groupName.toLowerCase().includes(filter));
        el.groupList.replaceChildren();
        if (filteredGroups.length === 0) {
            const empty = document.createElement("li");
            empty.className = "list-empty";
            empty.textContent = filter ? "No matching groups" : "No groups yet — click + New Group";
            el.groupList.appendChild(empty);
        } else {
            for (const group of filteredGroups) {
                el.groupList.appendChild(createGroupListItem(group));
            }
        }
    }

    function createUserListItem(user) {
        const li = document.createElement("li");
        const isActive = state.activePeer && state.activePeer.toLowerCase() === user.username.toLowerCase();
        li.className = "contact-item" + (isActive ? " active" : "");

        const avatarWrap = document.createElement("div");
        avatarWrap.className = "avatar-wrap";
        const avatar = document.createElement("div");
        avatar.className = "avatar";
        avatar.textContent = user.username.charAt(0).toUpperCase();
        const dot = document.createElement("span");
        dot.className = "status-dot" + (user.online ? " online" : "");
        avatarWrap.append(avatar, dot);

        const info = document.createElement("div");
        info.className = "contact-info";
        const name = document.createElement("div");
        name.className = "contact-name";
        name.textContent = user.username;
        const sub = document.createElement("div");
        sub.className = "contact-sub" + (user.online ? " online" : "");
        sub.textContent = user.online ? "Online" : formatLastSeen(user.lastSeen);
        info.append(name, sub);

        li.append(avatarWrap, info);

        const unread = state.unreadByUser.get(user.username.toLowerCase()) || 0;
        if (unread > 0) {
            const pill = document.createElement("span");
            pill.className = "unread-pill";
            pill.textContent = String(unread);
            li.appendChild(pill);
        }

        li.addEventListener("click", () => {
            el.sidebar.classList.remove("open");
            openPrivateChat(user);
        });
        return li;
    }

    function createGroupListItem(group) {
        const li = document.createElement("li");
        const isActive = state.activeGroupId === group.groupId;
        li.className = "contact-item" + (isActive ? " active" : "");

        const avatarWrap = document.createElement("div");
        avatarWrap.className = "avatar-wrap";
        const avatar = document.createElement("div");
        avatar.className = "avatar group";
        avatar.textContent = "#";
        avatarWrap.appendChild(avatar);

        const info = document.createElement("div");
        info.className = "contact-info";
        const name = document.createElement("div");
        name.className = "contact-name";
        name.textContent = group.groupName;
        const sub = document.createElement("div");
        sub.className = "contact-sub " + (group.joined ? "joined" : "joinable");
        const memberWord = group.memberCount === 1 ? "member" : "members";
        sub.textContent = `${group.memberCount} ${memberWord} • ${group.joined ? "Joined" : "Click to join"}`;
        info.append(name, sub);

        li.append(avatarWrap, info);

        const unread = state.unreadByGroup.get(group.groupId) || 0;
        if (unread > 0) {
            const pill = document.createElement("span");
            pill.className = "unread-pill";
            pill.textContent = String(unread);
            li.appendChild(pill);
        }

        li.addEventListener("click", () => {
            el.sidebar.classList.remove("open");
            openOrJoinGroup(group);
        });
        return li;
    }

    function updateConversationHeader(title, subtitle, isGroup, online, hasTarget, focusComposer) {
        el.headerAvatar.textContent = isGroup ? "#" : title.charAt(0).toUpperCase();
        el.headerAvatar.className = "avatar" + (isGroup ? " group" : "");
        el.headerStatusDot.className = (hasTarget && !isGroup)
            ? ("status-dot" + (online ? " online" : ""))
            : "status-dot hidden";
        el.headerTitle.textContent = isGroup ? `# ${title}` : title;
        el.headerSubtitle.textContent = subtitle;
        el.headerSubtitle.className = online ? "online" : "";
        el.membersBtn.classList.toggle("hidden", !(isGroup && hasTarget));
        el.refreshBtn.disabled = !hasTarget;
        el.messageInput.disabled = !hasTarget;
        el.sendBtn.disabled = !hasTarget;
        if (hasTarget && focusComposer) {
            el.messageInput.focus();
        }
    }

    async function openPrivateChat(user) {
        const key = user.username.toLowerCase();
        state.activePeer = user.username;
        state.activeGroupId = null;
        state.unreadByUser.delete(key);
        renderLists();

        updateConversationHeader(
            user.username,
            user.online ? "Online" : formatLastSeen(user.lastSeen),
            false,
            user.online,
            true,
            true
        );
        renderMessages(state.privateChats.get(key) || [], false);
        await loadPrivateHistory(user.username);
    }

    function openOrJoinGroup(group) {
        if (group.joined) {
            activateGroupChat(group);
            return;
        }
        openModal({
            title: "Join Group",
            bodyText: `Join group '${group.groupName}' to read and send messages?`,
            confirmText: "Join Group",
            onConfirm: async () => {
                setFooterStatus(`Joining group '${group.groupName}'...`, "info");
                try {
                    const resp = await sendCommand({ type: "JOIN_GROUP", groupId: group.groupId });
                    if (resp.type === "SUCCESS") {
                        if (Array.isArray(resp.groups)) {
                            applyGroupList(resp.groups);
                        }
                        const updated = state.groups.find((g) => g.groupId === group.groupId) || { ...group, joined: true };
                        setFooterStatus(`Joined '${updated.groupName}'`, "online");
                        activateGroupChat(updated);
                    } else {
                        setFooterStatus(resp.content || "Unable to join group", "error");
                    }
                } catch (err) {
                    setFooterStatus(err.message, "error");
                }
            }
        });
    }

    async function activateGroupChat(group) {
        state.activePeer = null;
        state.activeGroupId = group.groupId;
        state.unreadByGroup.delete(group.groupId);
        renderLists();

        const sub = `Group • ${group.memberCount} ${group.memberCount === 1 ? "member" : "members"}`;
        updateConversationHeader(group.groupName, sub, true, true, true, true);
        renderMessages(state.groupChats.get(group.groupId) || [], true);
        await loadGroupHistory(group.groupId);
    }

    async function loadPrivateHistory(peerUsername) {
        try {
            const resp = await sendCommand({ type: "CHAT_HISTORY", receiver: peerUsername });
            if (resp.type === "CHAT_HISTORY" && Array.isArray(resp.history)) {
                const key = peerUsername.toLowerCase();
                const merged = mergeHistory(resp.history, state.privateChats.get(key));
                state.privateChats.set(key, merged);
                if (state.activePeer && state.activePeer.toLowerCase() === key) {
                    renderMessages(merged, false);
                }
            }
        } catch (err) {
            setFooterStatus("Failed to load history: " + err.message, "error");
        }
    }

    async function loadGroupHistory(groupId) {
        try {
            const resp = await sendCommand({ type: "CHAT_HISTORY", groupId });
            if (resp.type === "CHAT_HISTORY" && Array.isArray(resp.history)) {
                const merged = mergeHistory(resp.history, state.groupChats.get(groupId));
                state.groupChats.set(groupId, merged);
                if (state.activeGroupId === groupId) {
                    renderMessages(merged, true);
                }
            }
        } catch (err) {
            setFooterStatus("Failed to load group history: " + err.message, "error");
        }
    }

    function mergeHistory(serverHistory, existingLocal) {
        const merged = serverHistory.slice();
        if (!existingLocal || existingLocal.length === 0) {
            return merged;
        }
        let maxServerId = 0;
        for (const m of serverHistory) {
            if (m.messageId > maxServerId) {
                maxServerId = m.messageId;
            }
        }
        for (const local of existingLocal) {
            if (local.messageId > maxServerId || (local.messageId < 0 && local.deliveryStatus === "SENDING")) {
                merged.push(local);
            }
        }
        return merged;
    }

    function renderMessages(messages, showSenderOnIncoming) {
        el.messagesArea.replaceChildren();
        if (!messages || messages.length === 0) {
            const empty = document.createElement("div");
            empty.className = "empty-chat";
            const p = document.createElement("p");
            p.textContent = "No messages yet. Say hello!";
            empty.appendChild(p);
            el.messagesArea.appendChild(empty);
            return;
        }

        let lastDateKey = null;
        for (const msg of messages) {
            const ts = msg.timestamp || Date.now();
            const dateKey = new Date(ts).toDateString();
            if (dateKey !== lastDateKey) {
                lastDateKey = dateKey;
                const div = document.createElement("div");
                div.className = "date-divider";
                div.textContent = formatDateHeader(ts);
                el.messagesArea.appendChild(div);
            }
            el.messagesArea.appendChild(createBubbleRow(msg, showSenderOnIncoming));
        }
        el.messagesArea.scrollTop = el.messagesArea.scrollHeight;
    }

    function createBubbleRow(msg, showSenderOnIncoming) {
        const selfName = state.currentUser ? state.currentUser.username.toLowerCase() : "";
        const isOwn = msg.senderUsername && msg.senderUsername.toLowerCase() === selfName;

        const row = document.createElement("div");
        row.className = "bubble-row " + (isOwn ? "own" : "peer");
        row.dataset.msgId = String(msg.messageId);

        const bubble = document.createElement("div");
        bubble.className = "bubble";

        if (!isOwn && showSenderOnIncoming && msg.senderUsername) {
            const senderEl = document.createElement("div");
            senderEl.className = "bubble-sender";
            senderEl.textContent = msg.senderUsername;
            bubble.appendChild(senderEl);
        }

        const bodyEl = document.createElement("div");
        bodyEl.className = "bubble-body";
        bodyEl.textContent = msg.messageContent || "";
        bubble.appendChild(bodyEl);

        const metaEl = document.createElement("div");
        metaEl.className = "bubble-meta";
        metaEl.title = formatFullDateTime(msg.timestamp);
        metaEl.textContent = formatMetaText(msg, isOwn);
        bubble.appendChild(metaEl);

        row.appendChild(bubble);
        return row;
    }

    function formatMetaText(msg, isOwn) {
        const time = formatTime(msg.timestamp);
        if (!isOwn) {
            return time;
        }
        const st = String(msg.deliveryStatus || "").toUpperCase();
        let indicator = "Sending...";
        if (st === "DELIVERED") {
            indicator = "✓✓ Delivered";
        } else if (st === "SENT") {
            indicator = "✓ Sent";
        } else if (st === "FAILED") {
            indicator = "! Failed";
        }
        return `${time}  •  ${indicator}`;
    }

    function updateBubbleMetaInDom(tempId, serverId, status, timestamp) {
        const row = el.messagesArea.querySelector(`[data-msg-id="${tempId}"]`);
        if (!row) {
            return;
        }
        row.dataset.msgId = String(serverId);
        const metaEl = row.querySelector(".bubble-meta");
        if (metaEl) {
            metaEl.title = formatFullDateTime(timestamp);
            metaEl.textContent = formatMetaText({ timestamp, deliveryStatus: status }, true);
        }
    }

    async function sendActiveMessage() {
        const text = el.messageInput.value.trim();
        if (!text || el.sendBtn.disabled) {
            return;
        }
        el.messageInput.value = "";

        if (state.activePeer) {
            const targetPeer = state.activePeer;
            const key = targetPeer.toLowerCase();
            const tempId = state.tempIdCounter--;
            const optimistic = {
                messageId: tempId,
                senderUsername: state.currentUser.username,
                receiverUsername: targetPeer,
                messageContent: text,
                timestamp: Date.now(),
                deliveryStatus: "SENDING"
            };
            const list = state.privateChats.get(key) || [];
            list.push(optimistic);
            state.privateChats.set(key, list);
            renderMessages(list, false);

            try {
                const ack = await sendCommand({ type: "PRIVATE_MESSAGE", receiver: targetPeer, content: text });
                if (ack.type === "DELIVERY_STATUS") {
                    optimistic.messageId = ack.messageId;
                    optimistic.deliveryStatus = ack.deliveryStatus;
                    if (ack.timestamp > 0) {
                        optimistic.timestamp = ack.timestamp;
                    }
                    if (state.activePeer && state.activePeer.toLowerCase() === key) {
                        updateBubbleMetaInDom(tempId, ack.messageId, ack.deliveryStatus, optimistic.timestamp);
                    }
                } else {
                    optimistic.deliveryStatus = "FAILED";
                    if (state.activePeer && state.activePeer.toLowerCase() === key) {
                        updateBubbleMetaInDom(tempId, tempId, "FAILED", optimistic.timestamp);
                    }
                    setFooterStatus(ack.content || "Send failed", "error");
                }
            } catch (err) {
                optimistic.deliveryStatus = "FAILED";
                if (state.activePeer && state.activePeer.toLowerCase() === key) {
                    updateBubbleMetaInDom(tempId, tempId, "FAILED", optimistic.timestamp);
                }
                setFooterStatus("Send failed: " + err.message, "error");
            }
        } else if (state.activeGroupId !== null) {
            const groupId = state.activeGroupId;
            const tempId = state.tempIdCounter--;
            const optimistic = {
                messageId: tempId,
                senderUsername: state.currentUser.username,
                groupId,
                messageContent: text,
                timestamp: Date.now(),
                deliveryStatus: "SENDING"
            };
            const list = state.groupChats.get(groupId) || [];
            list.push(optimistic);
            state.groupChats.set(groupId, list);
            renderMessages(list, true);

            try {
                const ack = await sendCommand({ type: "GROUP_MESSAGE", groupId, content: text });
                if (ack.type === "DELIVERY_STATUS") {
                    optimistic.messageId = ack.messageId;
                    optimistic.deliveryStatus = ack.deliveryStatus;
                    if (ack.timestamp > 0) {
                        optimistic.timestamp = ack.timestamp;
                    }
                    if (state.activeGroupId === groupId) {
                        updateBubbleMetaInDom(tempId, ack.messageId, ack.deliveryStatus, optimistic.timestamp);
                    }
                } else {
                    optimistic.deliveryStatus = "FAILED";
                    if (state.activeGroupId === groupId) {
                        updateBubbleMetaInDom(tempId, tempId, "FAILED", optimistic.timestamp);
                    }
                    setFooterStatus(ack.content || "Group send failed", "error");
                }
            } catch (err) {
                optimistic.deliveryStatus = "FAILED";
                if (state.activeGroupId === groupId) {
                    updateBubbleMetaInDom(tempId, tempId, "FAILED", optimistic.timestamp);
                }
                setFooterStatus("Group send failed: " + err.message, "error");
            }
        }
    }

    function handleIncomingPrivate(msg) {
        if (!msg.sender) {
            return;
        }
        const key = msg.sender.toLowerCase();
        const item = {
            messageId: msg.messageId,
            senderUsername: msg.sender,
            receiverUsername: msg.receiver,
            messageContent: msg.content,
            timestamp: msg.timestamp,
            deliveryStatus: msg.deliveryStatus
        };
        const list = state.privateChats.get(key) || [];
        list.push(item);
        state.privateChats.set(key, list);

        if (state.activePeer && state.activePeer.toLowerCase() === key) {
            renderMessages(list, false);
        } else {
            state.unreadByUser.set(key, (state.unreadByUser.get(key) || 0) + 1);
            renderLists();
            setFooterStatus(`New private message from ${msg.sender}`, "info");
        }
    }

    function handleIncomingGroup(msg) {
        if (!msg.groupId) {
            return;
        }
        const groupId = msg.groupId;
        const item = {
            messageId: msg.messageId,
            senderUsername: msg.sender,
            groupId,
            groupName: msg.groupName,
            messageContent: msg.content,
            timestamp: msg.timestamp,
            deliveryStatus: msg.deliveryStatus
        };
        const list = state.groupChats.get(groupId) || [];
        list.push(item);
        state.groupChats.set(groupId, list);

        if (state.activeGroupId === groupId) {
            renderMessages(list, true);
        } else {
            state.unreadByGroup.set(groupId, (state.unreadByGroup.get(groupId) || 0) + 1);
            renderLists();
            const label = msg.groupName || `Group #${groupId}`;
            setFooterStatus(`New message in #${label} from ${msg.sender}`, "info");
        }
    }

    function promptCreateGroup() {
        const input = document.createElement("input");
        input.type = "text";
        input.placeholder = "Group name (2–40 chars)";
        input.maxLength = 40;

        openModal({
            title: "Create Group Chat",
            bodyElement: input,
            confirmText: "Create",
            onConfirm: async () => {
                const name = input.value.trim();
                if (!name) {
                    return;
                }
                setFooterStatus(`Creating group '${name}'...`, "info");
                try {
                    const resp = await sendCommand({ type: "CREATE_GROUP", groupName: name });
                    if (resp.type === "SUCCESS") {
                        if (Array.isArray(resp.groups)) {
                            applyGroupList(resp.groups);
                        }
                        setFooterStatus(`Created group '${name}'`, "online");
                        if (resp.groupId) {
                            const created = state.groups.find((g) => g.groupId === resp.groupId);
                            if (created) {
                                activateGroupChat(created);
                            }
                        }
                    } else {
                        setFooterStatus(resp.content || "Create group failed", "error");
                    }
                } catch (err) {
                    setFooterStatus(err.message, "error");
                }
            }
        });
        input.focus();
    }

    function showGroupMembers() {
        if (state.activeGroupId === null) {
            return;
        }
        const group = state.groups.find((g) => g.groupId === state.activeGroupId);
        if (!group) {
            return;
        }
        const container = document.createElement("div");
        container.style.display = "flex";
        container.style.flexDirection = "column";
        container.style.gap = "8px";

        const members = Array.isArray(group.memberUsernames) ? group.memberUsernames : [];
        const selfName = state.currentUser ? state.currentUser.username.toLowerCase() : "";

        for (const member of members) {
            const row = document.createElement("div");
            row.className = "member-row";

            const isSelf = member.toLowerCase() === selfName;
            const peer = state.users.find((u) => u.username.toLowerCase() === member.toLowerCase());
            const online = isSelf || Boolean(peer && peer.online);

            const nameSpan = document.createElement("span");
            nameSpan.className = "member-name";
            nameSpan.textContent = member + (isSelf ? " (you)" : "");

            const stateSpan = document.createElement("span");
            stateSpan.className = "member-state" + (online ? " online" : "");
            stateSpan.textContent = online ? "● Online" : "● Offline";

            row.append(nameSpan, stateSpan);
            container.appendChild(row);
        }

        const memberWord = group.memberCount === 1 ? "member" : "members";
        openModal({
            title: `# ${group.groupName} (${group.memberCount} ${memberWord})`,
            bodyElement: container,
            confirmText: "Close",
            hideCancel: true
        });
    }

    async function performLogout() {
        state.loggingOut = true;
        try {
            await sendCommand({ type: "LOGOUT" });
        } catch (ignored) {
        }
        const previousUser = state.currentUser ? state.currentUser.username : "";
        state.currentUser = null;
        state.activePeer = null;
        state.activeGroupId = null;

        el.chatScreen.classList.add("hidden");
        el.authScreen.classList.remove("hidden");
        document.title = "ChatSphere — Real-Time TCP Messenger";
        switchAuthTab("login");
        el.loginUsername.value = previousUser;
        el.loginPassword.value = "";
        setAuthStatus(el.loginStatus, "Logged out successfully.", "success");
    }

    function openModal({ title, bodyText, bodyElement, confirmText, hideCancel = false, onConfirm }) {
        el.modalTitle.textContent = title;
        el.modalBody.replaceChildren();
        if (bodyText) {
            const p = document.createElement("p");
            p.textContent = bodyText;
            el.modalBody.appendChild(p);
        }
        if (bodyElement) {
            el.modalBody.appendChild(bodyElement);
        }

        el.modalActions.replaceChildren();
        if (!hideCancel) {
            const cancelBtn = document.createElement("button");
            cancelBtn.type = "button";
            cancelBtn.className = "btn secondary small";
            cancelBtn.textContent = "Cancel";
            cancelBtn.addEventListener("click", closeModal);
            el.modalActions.appendChild(cancelBtn);
        }

        const okBtn = document.createElement("button");
        okBtn.type = "button";
        okBtn.className = "btn primary small";
        okBtn.textContent = confirmText || "OK";
        okBtn.addEventListener("click", () => {
            closeModal();
            if (onConfirm) {
                onConfirm();
            }
        });
        el.modalActions.appendChild(okBtn);

        if (bodyElement && bodyElement.tagName === "INPUT") {
            bodyElement.addEventListener("keydown", (event) => {
                if (event.key === "Enter") {
                    event.preventDefault();
                    okBtn.click();
                }
            });
        }

        el.modalBackdrop.classList.remove("hidden");
    }

    function closeModal() {
        el.modalBackdrop.classList.add("hidden");
    }

    function togglePasswordVisibility(inputEl, btnEl) {
        const showing = inputEl.type === "text";
        inputEl.type = showing ? "password" : "text";
        btnEl.textContent = showing ? "Show" : "Hide";
    }

    // Wire events
    el.tabLogin.addEventListener("click", () => switchAuthTab("login"));
    el.tabRegister.addEventListener("click", () => switchAuthTab("register"));
    el.loginForm.addEventListener("submit", submitLogin);
    el.registerForm.addEventListener("submit", submitRegister);
    el.loginTogglePw.addEventListener("click", () => togglePasswordVisibility(el.loginPassword, el.loginTogglePw));
    el.regTogglePw.addEventListener("click", () => {
        const show = el.regPassword.type === "password";
        el.regPassword.type = show ? "text" : "password";
        el.regConfirm.type = show ? "text" : "password";
        el.regTogglePw.textContent = show ? "Hide" : "Show";
    });

    el.searchInput.addEventListener("input", renderLists);
    el.searchClear.addEventListener("click", () => {
        el.searchInput.value = "";
        renderLists();
    });
    el.newGroupBtn.addEventListener("click", promptCreateGroup);
    el.membersBtn.addEventListener("click", showGroupMembers);
    el.refreshBtn.addEventListener("click", () => {
        if (state.activePeer) {
            loadPrivateHistory(state.activePeer);
        } else if (state.activeGroupId !== null) {
            loadGroupHistory(state.activeGroupId);
        }
    });
    el.sendBtn.addEventListener("click", sendActiveMessage);
    el.messageInput.addEventListener("keydown", (event) => {
        if (event.key === "Enter" && !event.shiftKey) {
            event.preventDefault();
            sendActiveMessage();
        }
    });
    el.logoutBtn.addEventListener("click", performLogout);
    el.mobileMenuBtn.addEventListener("click", () => el.sidebar.classList.toggle("open"));
    el.modalClose.addEventListener("click", closeModal);
    el.modalBackdrop.addEventListener("click", (event) => {
        if (event.target === el.modalBackdrop) {
            closeModal();
        }
    });
    document.addEventListener("keydown", (event) => {
        if (event.key === "Escape" && !el.modalBackdrop.classList.contains("hidden")) {
            closeModal();
        }
    });

    connectWebSocket();
})();
