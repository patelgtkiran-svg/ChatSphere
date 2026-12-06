package com.chatsphere.gui;

import com.chatsphere.models.ChatMessage;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.Scrollable;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.event.ActionEvent;
import java.awt.geom.RoundRectangle2D;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Main right-side chat panel displaying the active conversation header,
 * scrollable custom-painted message bubbles, and message composer bar.
 */
public class MessagePanel extends JPanel {

    private final String currentUsername;
    private final Consumer<String> onSendMessage;
    private final Runnable onRefreshHistory;
    private final Runnable onViewMembers;

    private final JLabel headerTitleLabel = new JLabel("Welcome to ChatSphere");
    private final JLabel headerSubtitleLabel = new JLabel("Select a contact or group to begin chatting");
    private final JLabel connectionBadge = new JLabel("● TCP Connected");
    private final JButton membersButton = UiTheme.createSecondaryButton("Members");
    private final JButton refreshButton = UiTheme.createSecondaryButton("Refresh History");

    private final ScrollableMessagesPanel messagesContainer = new ScrollableMessagesPanel();
    private final JScrollPane messageScrollPane;

    private final JTextArea inputArea = new JTextArea(2, 30) {
        @Override
        protected void paintComponent(Graphics g) {
            super.paintComponent(g);
            if (isEnabled() && getText().isEmpty()) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setColor(UiTheme.TEXT_MUTED);
                g2.setFont(getFont());
                FontMetrics fm = g2.getFontMetrics();
                String hint = "Type a message... (Enter to send, Shift+Enter for new line)";
                g2.drawString(hint, getInsets().left, getInsets().top + fm.getAscent());
                g2.dispose();
            }
        }
    };
    private final JButton sendButton = UiTheme.createPrimaryButton("Send");

    private final List<BubbleCard> renderedBubbles = new ArrayList<>();
    private LocalDate lastRenderedDate;
    private String headerAvatarName = "C";
    private boolean headerIsGroup;
    private boolean headerOnline;
    private boolean headerHasTarget;
    private final JPanel headerAvatarPanel;

    public MessagePanel(
            String currentUsername,
            Consumer<String> onSendMessage,
            Runnable onRefreshHistory) {
        this(currentUsername, onSendMessage, onRefreshHistory, () -> {});
    }

    public MessagePanel(
            String currentUsername,
            Consumer<String> onSendMessage,
            Runnable onRefreshHistory,
            Runnable onViewMembers) {
        this.currentUsername = currentUsername;
        this.onSendMessage = onSendMessage;
        this.onRefreshHistory = onRefreshHistory;
        this.onViewMembers = onViewMembers != null ? onViewMembers : () -> {};

        setLayout(new BorderLayout());
        setBackground(UiTheme.BG_DARKEST);

        headerAvatarPanel = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                UiTheme.paintAvatar((Graphics2D) g, 2, 2, 38, headerAvatarName,
                        headerIsGroup, headerHasTarget && !headerIsGroup, headerOnline);
            }
        };
        headerAvatarPanel.setOpaque(false);
        headerAvatarPanel.setPreferredSize(new Dimension(42, 42));

        add(buildHeaderBar(), BorderLayout.NORTH);

        messagesContainer.setLayout(new BoxLayout(messagesContainer, BoxLayout.Y_AXIS));
        messagesContainer.setBackground(UiTheme.BG_DARKEST);
        messagesContainer.setBorder(BorderFactory.createEmptyBorder(14, 18, 14, 18));

        messageScrollPane = new JScrollPane(messagesContainer);
        UiTheme.styleScrollPane(messageScrollPane);
        add(messageScrollPane, BorderLayout.CENTER);

        add(buildComposerBar(), BorderLayout.SOUTH);

        showEmptyState();
    }

    private JPanel buildHeaderBar() {
        JPanel header = new JPanel(new BorderLayout(12, 0));
        header.setBackground(UiTheme.BG_SIDEBAR);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.BORDER_SUBTLE),
                BorderFactory.createEmptyBorder(12, 18, 12, 18)));

        JPanel left = new JPanel(new BorderLayout(12, 0));
        left.setOpaque(false);
        left.add(headerAvatarPanel, BorderLayout.WEST);

        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        headerTitleLabel.setFont(UiTheme.FONT_HEADING);
        headerTitleLabel.setForeground(UiTheme.TEXT_PRIMARY);
        headerSubtitleLabel.setFont(UiTheme.FONT_SMALL);
        headerSubtitleLabel.setForeground(UiTheme.TEXT_SECONDARY);
        titles.add(headerTitleLabel);
        titles.add(headerSubtitleLabel);
        left.add(titles, BorderLayout.CENTER);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        right.setOpaque(false);

        connectionBadge.setFont(UiTheme.FONT_BADGE);
        connectionBadge.setForeground(UiTheme.STATUS_ONLINE);

        membersButton.setFont(UiTheme.FONT_SMALL);
        membersButton.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        membersButton.setVisible(false);
        membersButton.addActionListener(e -> onViewMembers.run());

        refreshButton.setFont(UiTheme.FONT_SMALL);
        refreshButton.setBorder(BorderFactory.createEmptyBorder(6, 12, 6, 12));
        refreshButton.setEnabled(false);
        refreshButton.addActionListener(e -> onRefreshHistory.run());

        right.add(connectionBadge);
        right.add(membersButton);
        right.add(refreshButton);

        header.add(left, BorderLayout.CENTER);
        header.add(right, BorderLayout.EAST);
        return header;
    }

    private JPanel buildComposerBar() {
        JPanel composer = new JPanel(new BorderLayout(12, 0));
        composer.setBackground(UiTheme.BG_SIDEBAR);
        composer.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UiTheme.BORDER_SUBTLE),
                BorderFactory.createEmptyBorder(12, 18, 12, 18)));

        inputArea.setBackground(UiTheme.BG_INPUT);
        inputArea.setForeground(UiTheme.TEXT_PRIMARY);
        inputArea.setCaretColor(UiTheme.TEXT_PRIMARY);
        inputArea.setFont(UiTheme.FONT_BODY);
        inputArea.setLineWrap(true);
        inputArea.setWrapStyleWord(true);
        inputArea.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));

        // Enter sends message; Shift+Enter inserts a newline
        inputArea.getInputMap().put(KeyStroke.getKeyStroke("ENTER"), "send-message");
        inputArea.getActionMap().put("send-message", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                triggerSend();
            }
        });
        inputArea.getInputMap().put(KeyStroke.getKeyStroke("shift ENTER"), "insert-newline");
        inputArea.getActionMap().put("insert-newline", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                inputArea.replaceSelection("\n");
            }
        });

        JScrollPane inputScroll = new JScrollPane(inputArea);
        inputScroll.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER_SUBTLE, 1));
        inputScroll.setPreferredSize(new Dimension(0, 56));
        inputScroll.getVerticalScrollBar().setPreferredSize(new Dimension(6, 0));

        sendButton.setPreferredSize(new Dimension(105, 44));
        sendButton.addActionListener(e -> triggerSend());

        composer.add(inputScroll, BorderLayout.CENTER);
        composer.add(sendButton, BorderLayout.EAST);
        return composer;
    }

    private void triggerSend() {
        if (!sendButton.isEnabled()) {
            return;
        }
        String text = inputArea.getText();
        if (text == null || text.isBlank()) {
            return;
        }
        inputArea.setText("");
        onSendMessage.accept(text.trim());
    }

    public void setConversationHeader(
            String title, String subtitle, boolean isGroup, boolean online, boolean hasTarget) {
        setConversationHeader(title, subtitle, isGroup, online, hasTarget, true);
    }

    public void updateConversationHeaderMeta(
            String title, String subtitle, boolean isGroup, boolean online, boolean hasTarget) {
        setConversationHeader(title, subtitle, isGroup, online, hasTarget, false);
    }

    private void setConversationHeader(
            String title, String subtitle, boolean isGroup, boolean online, boolean hasTarget, boolean focusInput) {
        headerAvatarName = title;
        headerIsGroup = isGroup;
        headerOnline = online;
        headerHasTarget = hasTarget;
        headerTitleLabel.setText(isGroup ? "# " + title : title);
        headerSubtitleLabel.setText(subtitle);
        headerSubtitleLabel.setForeground(online ? UiTheme.STATUS_ONLINE : UiTheme.TEXT_SECONDARY);
        headerAvatarPanel.repaint();

        membersButton.setVisible(isGroup && hasTarget);
        inputArea.setEnabled(hasTarget);
        sendButton.setEnabled(hasTarget);
        refreshButton.setEnabled(hasTarget);
        if (hasTarget && focusInput) {
            inputArea.requestFocusInWindow();
        }
    }

    public void setConnectionStatus(boolean connected, String statusText) {
        connectionBadge.setText("● " + statusText);
        connectionBadge.setForeground(connected ? UiTheme.STATUS_ONLINE : UiTheme.STATUS_ERROR);
        if (!connected) {
            inputArea.setEnabled(false);
            sendButton.setEnabled(false);
            refreshButton.setEnabled(false);
        }
    }

    public void showEmptyState() {
        setConversationHeader("Welcome to ChatSphere",
                "Select a contact or join a group from the left sidebar",
                false, false, false, false);
        messagesContainer.removeAll();
        renderedBubbles.clear();
        lastRenderedDate = null;

        JLabel welcome = new JLabel(
                "<html><div style='text-align:center;'>"
                        + "<b style='font-size:14px;color:#F1F5F9;'>Start a Real-Time TCP Conversation</b><br><br>"
                        + "<span style='color:#94A3B8;'>Pick a user under <b>Direct Messages</b> or create/join a "
                        + "<b>Group Chat</b> on the left.</span></div></html>",
                SwingConstants.CENTER);
        welcome.setAlignmentX(Component.CENTER_ALIGNMENT);
        messagesContainer.add(Box.createVerticalGlue());
        messagesContainer.add(welcome);
        messagesContainer.add(Box.createVerticalGlue());
        messagesContainer.revalidate();
        messagesContainer.repaint();
    }

    public void setMessages(List<ChatMessage> messages, boolean showSenderOnIncoming) {
        messagesContainer.removeAll();
        renderedBubbles.clear();
        lastRenderedDate = null;

        if (messages == null || messages.isEmpty()) {
            JLabel empty = new JLabel("No messages yet. Say hello!", SwingConstants.CENTER);
            empty.setFont(UiTheme.FONT_BODY);
            empty.setForeground(UiTheme.TEXT_MUTED);
            empty.setAlignmentX(Component.CENTER_ALIGNMENT);
            messagesContainer.add(Box.createVerticalStrut(30));
            messagesContainer.add(empty);
        } else {
            for (ChatMessage m : messages) {
                addBubbleInternal(m, showSenderOnIncoming);
            }
        }
        messagesContainer.revalidate();
        messagesContainer.repaint();
        scrollToBottom();
    }

    public void appendMessage(ChatMessage msg, boolean showSenderOnIncoming) {
        if (renderedBubbles.isEmpty()) {
            messagesContainer.removeAll();
        }
        addBubbleInternal(msg, showSenderOnIncoming);
        messagesContainer.revalidate();
        messagesContainer.repaint();
        scrollToBottom();
    }

    public void updateDeliveryStatus(long tempOrRealMessageId, long serverMessageId, String status) {
        updateDeliveryStatus(tempOrRealMessageId, serverMessageId, status, 0L);
    }

    public void updateDeliveryStatus(
            long tempOrRealMessageId, long serverMessageId, String status, long serverTimestamp) {
        for (BubbleCard card : renderedBubbles) {
            if (card.message.getMessageId() == tempOrRealMessageId) {
                card.message.setMessageId(serverMessageId);
                card.message.setDeliveryStatus(status);
                if (serverTimestamp > 0) {
                    card.message.setTimestamp(serverTimestamp);
                }
                card.refreshMeta();
                break;
            }
        }
    }

    private void addBubbleInternal(ChatMessage msg, boolean showSenderOnIncoming) {
        long ts = msg.getTimestamp() > 0 ? msg.getTimestamp() : System.currentTimeMillis();
        LocalDate msgDate = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault()).toLocalDate();
        if (!msgDate.equals(lastRenderedDate)) {
            lastRenderedDate = msgDate;
            messagesContainer.add(new DateDivider(UiTheme.formatDateHeader(ts)));
            messagesContainer.add(Box.createVerticalStrut(6));
        }

        boolean isOwn = msg.getSenderUsername() != null
                && msg.getSenderUsername().equalsIgnoreCase(currentUsername);
        BubbleCard card = new BubbleCard(msg, isOwn, showSenderOnIncoming);
        renderedBubbles.add(card);
        messagesContainer.add(card);
        messagesContainer.add(Box.createVerticalStrut(8));
    }

    private void scrollToBottom() {
        SwingUtilities.invokeLater(() -> {
            JScrollBar vbar = messageScrollPane.getVerticalScrollBar();
            vbar.setValue(vbar.getMaximum());
        });
    }

    private static final class ScrollableMessagesPanel extends JPanel implements Scrollable {
        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle visibleRect, int orientation, int direction) {
            return 64;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    private static final class DateDivider extends JPanel {
        DateDivider(String text) {
            setOpaque(false);
            setLayout(new FlowLayout(FlowLayout.CENTER, 0, 4));
            setAlignmentX(Component.LEFT_ALIGNMENT);

            JLabel pill = new JLabel(text) {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g2.setColor(UiTheme.BG_CARD);
                    g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                    g2.dispose();
                    super.paintComponent(g);
                }
            };
            pill.setFont(UiTheme.FONT_SMALL);
            pill.setForeground(UiTheme.TEXT_SECONDARY);
            pill.setBorder(BorderFactory.createEmptyBorder(3, 12, 3, 12));
            pill.setOpaque(false);
            add(pill);
        }

        @Override
        public Dimension getMaximumSize() {
            Dimension pref = getPreferredSize();
            return new Dimension(Integer.MAX_VALUE, pref.height);
        }
    }

    /**
     * Custom-painted chat bubble row aligning outgoing messages right and incoming messages left.
     */
    private static final class BubbleCard extends JPanel {
        private final ChatMessage message;
        private final boolean own;
        private final JLabel metaLabel = new JLabel();

        BubbleCard(ChatMessage message, boolean own, boolean showSenderOnIncoming) {
            this.message = message;
            this.own = own;

            setOpaque(false);
            setLayout(new FlowLayout(own ? FlowLayout.RIGHT : FlowLayout.LEFT, 0, 2));
            setAlignmentX(Component.LEFT_ALIGNMENT);

            JPanel bubble = new JPanel() {
                @Override
                protected void paintComponent(Graphics g) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    RoundRectangle2D shape = new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 16, 16);
                    if (own) {
                        g2.setPaint(new GradientPaint(
                                0, 0, UiTheme.ACCENT_BLUE_DARK,
                                getWidth(), getHeight(), UiTheme.ACCENT_BLUE));
                        g2.fill(shape);
                    } else {
                        g2.setColor(UiTheme.BUBBLE_INCOMING);
                        g2.fill(shape);
                        g2.setColor(UiTheme.BUBBLE_INCOMING_BORDER);
                        g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 16, 16));
                    }
                    g2.dispose();
                }
            };
            bubble.setOpaque(false);
            bubble.setLayout(new BoxLayout(bubble, BoxLayout.Y_AXIS));
            bubble.setBorder(BorderFactory.createEmptyBorder(9, 13, 8, 13));

            if (!own && showSenderOnIncoming && message.getSenderUsername() != null) {
                JLabel senderLabel = new JLabel(message.getSenderUsername());
                senderLabel.setFont(UiTheme.FONT_BADGE);
                senderLabel.setForeground(new Color(56, 189, 248));
                senderLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
                bubble.add(senderLabel);
                bubble.add(Box.createVerticalStrut(3));
            }

            JTextArea bodyArea = new JTextArea(message.getMessageContent());
            bodyArea.setEditable(false);
            bodyArea.setOpaque(false);
            bodyArea.setLineWrap(true);
            bodyArea.setWrapStyleWord(true);
            bodyArea.setFont(UiTheme.FONT_BODY);
            bodyArea.setForeground(UiTheme.TEXT_PRIMARY);
            bodyArea.setBorder(null);
            bodyArea.setAlignmentX(Component.LEFT_ALIGNMENT);

            // Constrain bubble width cleanly while preserving natural short-line sizing
            int maxWidth = 420;
            FontMetrics fm = bodyArea.getFontMetrics(UiTheme.FONT_BODY);
            int maxLineWidth = 0;
            String contentText = message.getMessageContent() != null ? message.getMessageContent() : "";
            for (String line : contentText.split("\n", -1)) {
                maxLineWidth = Math.max(maxLineWidth, fm.stringWidth(line));
            }
            int naturalWidth = maxLineWidth + 8;
            int targetWidth = Math.max(85, Math.min(maxWidth, naturalWidth));
            bodyArea.setSize(new Dimension(targetWidth, Short.MAX_VALUE));
            Dimension pref = bodyArea.getPreferredSize();
            bodyArea.setPreferredSize(new Dimension(targetWidth, pref.height));

            bubble.add(bodyArea);
            bubble.add(Box.createVerticalStrut(4));

            metaLabel.setFont(UiTheme.FONT_SMALL);
            metaLabel.setForeground(own ? new Color(219, 234, 254) : UiTheme.TEXT_MUTED);
            metaLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            refreshMeta();
            bubble.add(metaLabel);

            add(bubble);
        }

        @Override
        public Dimension getMaximumSize() {
            Dimension pref = getPreferredSize();
            return new Dimension(Integer.MAX_VALUE, pref.height);
        }

        void refreshMeta() {
            String time = UiTheme.formatTime(message.getTimestamp());
            String fullDateTime = UiTheme.formatFullDateTime(message.getTimestamp());
            metaLabel.setToolTipText(fullDateTime.isEmpty() ? null : fullDateTime);
            if (own) {
                String status = message.getDeliveryStatus();
                String indicator;
                if ("DELIVERED".equalsIgnoreCase(status)) {
                    indicator = "✓✓ Delivered";
                } else if ("SENT".equalsIgnoreCase(status)) {
                    indicator = "✓ Sent";
                } else if ("FAILED".equalsIgnoreCase(status)) {
                    indicator = "! Failed";
                } else {
                    indicator = "Sending...";
                }
                metaLabel.setText(time + "  •  " + indicator);
            } else {
                metaLabel.setText(time);
            }
        }
    }
}
