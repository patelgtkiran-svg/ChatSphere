package com.chatsphere.gui;

import com.chatsphere.models.ChatGroup;
import com.chatsphere.models.User;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.ListCellRenderer;
import javax.swing.ListModel;
import javax.swing.ListSelectionModel;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Left navigation sidebar showing the logged-in user profile, logout button,
 * search filter, online/offline direct-message contacts, and group conversations.
 */
public class ContactPanel extends JPanel {

    private final String currentUsername;
    private final Consumer<User> onUserSelected;
    private final Consumer<ChatGroup> onGroupSelected;
    private final Runnable onCreateGroupClicked;
    private final Runnable onLogoutClicked;

    private final JTextField searchField = UiTheme.createPlaceholderTextField("Search users or groups...");
    private final JLabel onlineCountLabel = new JLabel("0 online");
    private final DefaultListModel<User> userListModel = new DefaultListModel<>();
    private final JList<User> userList;

    private final DefaultListModel<ChatGroup> groupListModel = new DefaultListModel<>();
    private final JList<ChatGroup> groupList;

    private List<User> allUsers = new ArrayList<>();
    private List<ChatGroup> allGroups = new ArrayList<>();
    private final Map<String, Integer> unreadByUser = new HashMap<>();
    private final Map<Integer, Integer> unreadByGroup = new HashMap<>();

    private String selectedUsername;
    private Integer selectedGroupId;
    private boolean suppressSelectionEvents;

    public ContactPanel(
            String currentUsername,
            Consumer<User> onUserSelected,
            Consumer<ChatGroup> onGroupSelected,
            Runnable onCreateGroupClicked,
            Runnable onLogoutClicked) {
        this.currentUsername = currentUsername;
        this.onUserSelected = onUserSelected;
        this.onGroupSelected = onGroupSelected;
        this.onCreateGroupClicked = onCreateGroupClicked;
        this.onLogoutClicked = onLogoutClicked;

        this.userList = createHintList(userListModel, () ->
                searchField.getText().isBlank() ? "No other registered users yet" : "No matching contacts");
        this.groupList = createHintList(groupListModel, () ->
                searchField.getText().isBlank() ? "No groups yet — click + New Group" : "No matching groups");

        setLayout(new BorderLayout());
        setBackground(UiTheme.BG_SIDEBAR);
        setPreferredSize(new Dimension(305, 0));
        setMinimumSize(new Dimension(265, 0));
        setBorder(BorderFactory.createMatteBorder(0, 0, 0, 1, UiTheme.BORDER_SUBTLE));

        add(buildProfileAndSearchHeader(), BorderLayout.NORTH);
        add(buildListsSplitPane(), BorderLayout.CENTER);
    }

    private JPanel buildProfileAndSearchHeader() {
        JPanel top = new JPanel();
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        top.setBackground(UiTheme.BG_SIDEBAR);
        top.setBorder(BorderFactory.createEmptyBorder(14, 14, 10, 14));

        // User Profile Card
        JPanel profileRow = new JPanel(new BorderLayout(10, 0));
        profileRow.setOpaque(false);
        profileRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 48));

        JPanel avatar = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                UiTheme.paintAvatar((Graphics2D) g, 2, 2, 38, currentUsername, false, true, true);
            }
        };
        avatar.setOpaque(false);
        avatar.setPreferredSize(new Dimension(42, 42));

        JPanel userMeta = new JPanel();
        userMeta.setOpaque(false);
        userMeta.setLayout(new BoxLayout(userMeta, BoxLayout.Y_AXIS));
        JLabel nameLabel = new JLabel(currentUsername);
        nameLabel.setFont(UiTheme.FONT_HEADING);
        nameLabel.setForeground(UiTheme.TEXT_PRIMARY);
        JLabel statusLabel = new JLabel("Online • Active");
        statusLabel.setFont(UiTheme.FONT_SMALL);
        statusLabel.setForeground(UiTheme.STATUS_ONLINE);
        userMeta.add(nameLabel);
        userMeta.add(statusLabel);

        JButton logoutBtn = UiTheme.createDangerButton("Logout");
        logoutBtn.setFont(UiTheme.FONT_SMALL);
        logoutBtn.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        logoutBtn.addActionListener(e -> onLogoutClicked.run());

        profileRow.add(avatar, BorderLayout.WEST);
        profileRow.add(userMeta, BorderLayout.CENTER);
        profileRow.add(logoutBtn, BorderLayout.EAST);

        top.add(profileRow);
        top.add(Box.createVerticalStrut(12));

        // Search input
        searchField.setToolTipText("Filter contacts or groups");
        searchField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                refreshFilteredModels();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                refreshFilteredModels();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
                refreshFilteredModels();
            }
        });

        JLabel searchCaption = new JLabel("Search Contacts & Groups");
        searchCaption.setFont(UiTheme.FONT_SMALL);
        searchCaption.setForeground(UiTheme.TEXT_MUTED);
        searchCaption.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(searchCaption);
        top.add(Box.createVerticalStrut(4));
        searchField.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(searchField);

        return top;
    }

    private Component buildListsSplitPane() {
        // Contacts panel
        JPanel usersSection = new JPanel(new BorderLayout());
        usersSection.setBackground(UiTheme.BG_SIDEBAR);

        JPanel usersHeader = new JPanel(new BorderLayout());
        usersHeader.setBackground(UiTheme.BG_SIDEBAR);
        usersHeader.setBorder(BorderFactory.createEmptyBorder(8, 14, 6, 14));
        JLabel usersTitle = new JLabel("DIRECT MESSAGES");
        usersTitle.setFont(UiTheme.FONT_BADGE);
        usersTitle.setForeground(UiTheme.TEXT_MUTED);
        onlineCountLabel.setFont(UiTheme.FONT_BADGE);
        onlineCountLabel.setForeground(UiTheme.STATUS_ONLINE);
        usersHeader.add(usersTitle, BorderLayout.WEST);
        usersHeader.add(onlineCountLabel, BorderLayout.EAST);

        userList.setBackground(UiTheme.BG_SIDEBAR);
        userList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        userList.setCellRenderer(new UserCellRenderer());
        userList.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting() || suppressSelectionEvents) {
                return;
            }
            User chosen = userList.getSelectedValue();
            if (chosen != null) {
                selectedUsername = chosen.getUsername();
                selectedGroupId = null;
                clearGroupSelectionQuietly();
                unreadByUser.remove(chosen.getUsername().toLowerCase(Locale.ROOT));
                userList.repaint();
                onUserSelected.accept(chosen);
            }
        });

        JScrollPane userScroll = new JScrollPane(userList);
        UiTheme.styleScrollPane(userScroll);
        userScroll.getViewport().setBackground(UiTheme.BG_SIDEBAR);

        usersSection.add(usersHeader, BorderLayout.NORTH);
        usersSection.add(userScroll, BorderLayout.CENTER);

        // Groups panel
        JPanel groupsSection = new JPanel(new BorderLayout());
        groupsSection.setBackground(UiTheme.BG_SIDEBAR);
        groupsSection.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, UiTheme.BORDER_SUBTLE));

        JPanel groupsHeader = new JPanel(new BorderLayout());
        groupsHeader.setBackground(UiTheme.BG_SIDEBAR);
        groupsHeader.setBorder(BorderFactory.createEmptyBorder(8, 14, 6, 12));
        JLabel groupsTitle = new JLabel("GROUP CHATS");
        groupsTitle.setFont(UiTheme.FONT_BADGE);
        groupsTitle.setForeground(UiTheme.TEXT_MUTED);

        JButton newGroupBtn = UiTheme.createPrimaryButton("+ New Group");
        newGroupBtn.setFont(UiTheme.FONT_SMALL);
        newGroupBtn.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));
        newGroupBtn.addActionListener(e -> onCreateGroupClicked.run());

        groupsHeader.add(groupsTitle, BorderLayout.WEST);
        groupsHeader.add(newGroupBtn, BorderLayout.EAST);

        groupList.setBackground(UiTheme.BG_SIDEBAR);
        groupList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        groupList.setCellRenderer(new GroupCellRenderer());
        groupList.addListSelectionListener(e -> {
            if (e.getValueIsAdjusting() || suppressSelectionEvents) {
                return;
            }
            ChatGroup chosen = groupList.getSelectedValue();
            if (chosen != null) {
                selectedGroupId = chosen.getGroupId();
                selectedUsername = null;
                clearUserSelectionQuietly();
                unreadByGroup.remove(chosen.getGroupId());
                groupList.repaint();
                onGroupSelected.accept(chosen);
            }
        });

        JScrollPane groupScroll = new JScrollPane(groupList);
        UiTheme.styleScrollPane(groupScroll);
        groupScroll.getViewport().setBackground(UiTheme.BG_SIDEBAR);

        groupsSection.add(groupsHeader, BorderLayout.NORTH);
        groupsSection.add(groupScroll, BorderLayout.CENTER);

        JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, usersSection, groupsSection);
        split.setResizeWeight(0.55);
        split.setDividerSize(4);
        split.setBorder(null);
        split.setBackground(UiTheme.BORDER_SUBTLE);
        SwingUtilities.invokeLater(() -> split.setDividerLocation(0.55));
        return split;
    }

    private static <T> JList<T> createHintList(ListModel<T> model, Supplier<String> emptyHintSupplier) {
        return new JList<>(model) {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (getModel().getSize() == 0) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    g2.setColor(UiTheme.TEXT_MUTED);
                    g2.setFont(UiTheme.FONT_SMALL);
                    String hint = emptyHintSupplier.get();
                    FontMetrics fm = g2.getFontMetrics();
                    int x = Math.max(12, (getWidth() - fm.stringWidth(hint)) / 2);
                    int y = Math.max(28, getHeight() / 2);
                    g2.drawString(hint, x, y);
                    g2.dispose();
                }
            }
        };
    }

    public void setUsers(List<User> users) {
        this.allUsers = users != null ? new ArrayList<>(users) : new ArrayList<>();
        refreshFilteredModels();
    }

    public void setGroups(List<ChatGroup> groups) {
        this.allGroups = groups != null ? new ArrayList<>(groups) : new ArrayList<>();
        refreshFilteredModels();
    }

    public void incrementUserUnread(String username) {
        if (username == null) {
            return;
        }
        String key = username.toLowerCase(Locale.ROOT);
        unreadByUser.merge(key, 1, Integer::sum);
        userList.repaint();
    }

    public void incrementGroupUnread(int groupId) {
        unreadByGroup.merge(groupId, 1, Integer::sum);
        groupList.repaint();
    }

    public void clearSelectionState() {
        selectedUsername = null;
        selectedGroupId = null;
        clearUserSelectionQuietly();
        clearGroupSelectionQuietly();
    }

    public void restoreSelection(String username, Integer groupId) {
        selectedUsername = username;
        selectedGroupId = groupId;
        refreshFilteredModels();
        if (username == null) {
            clearUserSelectionQuietly();
        }
        if (groupId == null) {
            clearGroupSelectionQuietly();
        }
    }

    private void clearUserSelectionQuietly() {
        suppressSelectionEvents = true;
        try {
            userList.clearSelection();
        } finally {
            suppressSelectionEvents = false;
        }
    }

    private void clearGroupSelectionQuietly() {
        suppressSelectionEvents = true;
        try {
            groupList.clearSelection();
        } finally {
            suppressSelectionEvents = false;
        }
    }

    private void refreshFilteredModels() {
        String filter = searchField.getText().trim().toLowerCase(Locale.ROOT);
        suppressSelectionEvents = true;
        try {
            userListModel.clear();
            long onlineCount = 0;
            List<User> sortedUsers = new ArrayList<>();
            for (User u : allUsers) {
                if (u.getUsername().equalsIgnoreCase(currentUsername)) {
                    continue;
                }
                if (u.isOnline()) {
                    onlineCount++;
                }
                if (filter.isEmpty() || u.getUsername().toLowerCase(Locale.ROOT).contains(filter)) {
                    sortedUsers.add(u);
                }
            }
            sortedUsers.sort(Comparator
                    .comparing(User::isOnline).reversed()
                    .thenComparing(User::getUsername, String.CASE_INSENSITIVE_ORDER));

            int selectedUserIndex = -1;
            for (int i = 0; i < sortedUsers.size(); i++) {
                User u = sortedUsers.get(i);
                userListModel.addElement(u);
                if (selectedUsername != null && u.getUsername().equalsIgnoreCase(selectedUsername)) {
                    selectedUserIndex = i;
                }
            }
            if (selectedUserIndex >= 0) {
                userList.setSelectedIndex(selectedUserIndex);
            }
            onlineCountLabel.setText(onlineCount + " online");

            groupListModel.clear();
            int selectedGroupIndex = -1;
            int idx = 0;
            for (ChatGroup g : allGroups) {
                if (filter.isEmpty() || g.getGroupName().toLowerCase(Locale.ROOT).contains(filter)) {
                    groupListModel.addElement(g);
                    if (selectedGroupId != null && selectedGroupId == g.getGroupId()) {
                        selectedGroupIndex = idx;
                    }
                    idx++;
                }
            }
            if (selectedGroupIndex >= 0) {
                groupList.setSelectedIndex(selectedGroupIndex);
            }
        } finally {
            suppressSelectionEvents = false;
        }
    }

    private final class UserCellRenderer implements ListCellRenderer<User> {
        @Override
        public Component getListCellRendererComponent(
                JList<? extends User> list, User user, int index, boolean isSelected, boolean cellHasFocus) {
            JPanel row = new JPanel(new BorderLayout(10, 0));
            row.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
            row.setBackground(isSelected ? UiTheme.BG_SELECTED : UiTheme.BG_SIDEBAR);

            JPanel avatar = new JPanel() {
                @Override
                protected void paintComponent(Graphics g) {
                    super.paintComponent(g);
                    UiTheme.paintAvatar((Graphics2D) g, 1, 1, 34, user.getUsername(), false, true, user.isOnline());
                }
            };
            avatar.setOpaque(false);
            avatar.setPreferredSize(new Dimension(38, 38));

            JPanel textCol = new JPanel();
            textCol.setOpaque(false);
            textCol.setLayout(new BoxLayout(textCol, BoxLayout.Y_AXIS));

            JLabel name = new JLabel(user.getUsername());
            name.setFont(UiTheme.FONT_SUBHEADING);
            name.setForeground(UiTheme.TEXT_PRIMARY);

            JLabel sub = new JLabel(user.isOnline() ? "Online" : UiTheme.formatLastSeen(user.getLastSeen()));
            sub.setFont(UiTheme.FONT_SMALL);
            sub.setForeground(user.isOnline() ? UiTheme.STATUS_ONLINE : UiTheme.TEXT_MUTED);

            textCol.add(name);
            textCol.add(sub);

            row.add(avatar, BorderLayout.WEST);
            row.add(textCol, BorderLayout.CENTER);

            int unread = unreadByUser.getOrDefault(user.getUsername().toLowerCase(Locale.ROOT), 0);
            if (unread > 0) {
                row.add(createUnreadPill(unread), BorderLayout.EAST);
            }
            return row;
        }
    }

    private final class GroupCellRenderer implements ListCellRenderer<ChatGroup> {
        @Override
        public Component getListCellRendererComponent(
                JList<? extends ChatGroup> list, ChatGroup group, int index, boolean isSelected, boolean cellHasFocus) {
            JPanel row = new JPanel(new BorderLayout(10, 0));
            row.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
            row.setBackground(isSelected ? UiTheme.BG_SELECTED : UiTheme.BG_SIDEBAR);

            JPanel avatar = new JPanel() {
                @Override
                protected void paintComponent(Graphics g) {
                    super.paintComponent(g);
                    UiTheme.paintAvatar((Graphics2D) g, 1, 1, 34, group.getGroupName(), true, false, false);
                }
            };
            avatar.setOpaque(false);
            avatar.setPreferredSize(new Dimension(38, 38));

            JPanel textCol = new JPanel();
            textCol.setOpaque(false);
            textCol.setLayout(new BoxLayout(textCol, BoxLayout.Y_AXIS));

            JLabel name = new JLabel(group.getGroupName());
            name.setFont(UiTheme.FONT_SUBHEADING);
            name.setForeground(UiTheme.TEXT_PRIMARY);

            String memberStr = group.getMemberCount() + (group.getMemberCount() == 1 ? " member" : " members");
            String stateStr = group.isJoined() ? "Joined" : "Click to join";
            JLabel sub = new JLabel(memberStr + " • " + stateStr);
            sub.setFont(UiTheme.FONT_SMALL);
            sub.setForeground(group.isJoined() ? UiTheme.STATUS_SUCCESS : UiTheme.ACCENT_BLUE_HOVER);

            textCol.add(name);
            textCol.add(sub);

            row.add(avatar, BorderLayout.WEST);
            row.add(textCol, BorderLayout.CENTER);

            int unread = unreadByGroup.getOrDefault(group.getGroupId(), 0);
            if (unread > 0) {
                row.add(createUnreadPill(unread), BorderLayout.EAST);
            }
            return row;
        }
    }

    private static JLabel createUnreadPill(int count) {
        JLabel badge = new JLabel(String.valueOf(count)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(UiTheme.ACCENT_BLUE);
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                g2.dispose();
                super.paintComponent(g);
            }
        };
        badge.setForeground(Color.WHITE);
        badge.setFont(new Font("Segoe UI", Font.BOLD, 11));
        badge.setBorder(BorderFactory.createEmptyBorder(2, 7, 2, 7));
        badge.setOpaque(false);
        return badge;
    }
}
