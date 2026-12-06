package com.chatsphere.gui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPasswordField;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.UIManager;
import javax.swing.border.Border;
import javax.swing.plaf.basic.BasicScrollBarUI;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import javax.swing.BoxLayout;
import javax.swing.JLabel;
import javax.swing.JPanel;

/**
 * Shared dark navy and blue visual design system and custom-painted Swing components.
 */
public final class UiTheme {

    public static final Color BG_DARKEST = new Color(10, 17, 32);
    public static final Color BG_SIDEBAR = new Color(15, 26, 46);
    public static final Color BG_CARD = new Color(22, 35, 61);
    public static final Color BG_SELECTED = new Color(30, 50, 90);
    public static final Color BG_INPUT = new Color(19, 32, 56);
    public static final Color BORDER_SUBTLE = new Color(35, 54, 89);

    public static final Color ACCENT_BLUE = new Color(47, 128, 237);
    public static final Color ACCENT_BLUE_HOVER = new Color(59, 141, 255);
    public static final Color ACCENT_BLUE_DARK = new Color(30, 86, 160);

    public static final Color BUBBLE_INCOMING = new Color(24, 39, 66);
    public static final Color BUBBLE_INCOMING_BORDER = new Color(38, 59, 99);

    public static final Color TEXT_PRIMARY = new Color(241, 245, 249);
    public static final Color TEXT_SECONDARY = new Color(148, 163, 184);
    public static final Color TEXT_MUTED = new Color(100, 116, 139);

    public static final Color STATUS_ONLINE = new Color(34, 197, 94);
    public static final Color STATUS_OFFLINE = new Color(100, 116, 139);
    public static final Color STATUS_ERROR = new Color(239, 68, 68);
    public static final Color STATUS_SUCCESS = new Color(16, 185, 129);

    public static final Font FONT_TITLE = new Font("Segoe UI", Font.BOLD, 24);
    public static final Font FONT_HEADING = new Font("Segoe UI", Font.BOLD, 16);
    public static final Font FONT_SUBHEADING = new Font("Segoe UI", Font.BOLD, 13);
    public static final Font FONT_BODY = new Font("Segoe UI", Font.PLAIN, 13);
    public static final Font FONT_SMALL = new Font("Segoe UI", Font.PLAIN, 11);
    public static final Font FONT_BADGE = new Font("Segoe UI", Font.BOLD, 11);

    private static final DateTimeFormatter TIME_FMT =
            DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DATE_TIME_FMT =
            DateTimeFormatter.ofPattern("MMM dd, HH:mm").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter FULL_DATE_TIME_FMT =
            DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter DATE_HEADER_FMT =
            DateTimeFormatter.ofPattern("MMMM dd, yyyy").withZone(ZoneId.systemDefault());

    private UiTheme() {
    }

    public static void applyLookAndFeelDefaults() {
        try {
            UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
        } catch (Exception ignored) {
        }
        UIManager.put("OptionPane.background", BG_CARD);
        UIManager.put("Panel.background", BG_CARD);
        UIManager.put("OptionPane.messageForeground", TEXT_PRIMARY);
        UIManager.put("Button.background", ACCENT_BLUE);
        UIManager.put("Button.foreground", TEXT_PRIMARY);
        UIManager.put("TextField.caretForeground", TEXT_PRIMARY);
        UIManager.put("PasswordField.caretForeground", TEXT_PRIMARY);
        UIManager.put("TextArea.caretForeground", TEXT_PRIMARY);
    }

    public static String formatTime(long epochMillis) {
        if (epochMillis <= 0) {
            return "";
        }
        return TIME_FMT.format(Instant.ofEpochMilli(epochMillis));
    }

    public static String formatLastSeen(long epochMillis) {
        if (epochMillis <= 0) {
            return "Offline";
        }
        return "Last seen " + DATE_TIME_FMT.format(Instant.ofEpochMilli(epochMillis));
    }

    public static String formatFullDateTime(long epochMillis) {
        if (epochMillis <= 0) {
            return "";
        }
        return FULL_DATE_TIME_FMT.format(Instant.ofEpochMilli(epochMillis));
    }

    public static String formatDateHeader(long epochMillis) {
        if (epochMillis <= 0) {
            return "";
        }
        LocalDate msgDate = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate();
        LocalDate today = LocalDate.now(ZoneId.systemDefault());
        if (msgDate.equals(today)) {
            return "Today";
        }
        if (msgDate.equals(today.minusDays(1))) {
            return "Yesterday";
        }
        return DATE_HEADER_FMT.format(Instant.ofEpochMilli(epochMillis));
    }

    public static Border paddedLineBorder(Color color, int top, int left, int bottom, int right) {
        return BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(color, 1),
                BorderFactory.createEmptyBorder(top, left, bottom, right));
    }

    public static void styleTextField(JTextField field) {
        field.setBackground(BG_INPUT);
        field.setForeground(TEXT_PRIMARY);
        field.setCaretColor(TEXT_PRIMARY);
        field.setFont(FONT_BODY);
        field.setBorder(paddedLineBorder(BORDER_SUBTLE, 9, 12, 9, 12));
    }

    public static void stylePasswordField(JPasswordField field) {
        field.setBackground(BG_INPUT);
        field.setForeground(TEXT_PRIMARY);
        field.setCaretColor(TEXT_PRIMARY);
        field.setFont(FONT_BODY);
        field.setBorder(paddedLineBorder(BORDER_SUBTLE, 9, 12, 9, 12));
    }

    public static JTextField createPlaceholderTextField(String placeholder) {
        JTextField field = new JTextField() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                if (getText().isEmpty() && !isFocusOwner() && placeholder != null && !placeholder.isEmpty()) {
                    Graphics2D g2 = (Graphics2D) g.create();
                    g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    g2.setColor(TEXT_MUTED);
                    g2.setFont(getFont());
                    FontMetrics fm = g2.getFontMetrics();
                    int x = getInsets().left;
                    int y = (getHeight() - fm.getHeight()) / 2 + fm.getAscent();
                    g2.drawString(placeholder, x, y);
                    g2.dispose();
                }
            }
        };
        styleTextField(field);
        return field;
    }

    public static JPanel createAuthCardPanel() {
        JPanel card = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(BG_CARD);
                g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 20, 20));
                g2.setColor(BORDER_SUBTLE);
                g2.draw(new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1f, getHeight() - 1f, 20, 20));
                g2.dispose();
            }
        };
        card.setOpaque(false);
        card.setLayout(new BoxLayout(card, BoxLayout.Y_AXIS));
        card.setBorder(BorderFactory.createEmptyBorder(26, 32, 26, 32));
        return card;
    }

    public static JLabel createFieldLabel(String text) {
        JLabel label = new JLabel(text);
        label.setFont(FONT_SUBHEADING);
        label.setForeground(TEXT_SECONDARY);
        label.setAlignmentX(java.awt.Component.LEFT_ALIGNMENT);
        return label;
    }

    public static void styleScrollPane(JScrollPane scrollPane) {
        scrollPane.setBorder(null);
        scrollPane.getViewport().setBackground(BG_DARKEST);
        scrollPane.setBackground(BG_DARKEST);
        scrollPane.getVerticalScrollBar().setUnitIncrement(16);
        scrollPane.getVerticalScrollBar().setUI(new DarkScrollBarUI());
        scrollPane.getVerticalScrollBar().setPreferredSize(new Dimension(8, 0));
        scrollPane.getHorizontalScrollBar().setUI(new DarkScrollBarUI());
    }

    public static JButton createPrimaryButton(String text) {
        return new RoundedButton(text, ACCENT_BLUE, ACCENT_BLUE_HOVER, Color.WHITE);
    }

    public static JButton createSecondaryButton(String text) {
        return new RoundedButton(text, BG_INPUT, BG_SELECTED, TEXT_PRIMARY);
    }

    public static JButton createDangerButton(String text) {
        return new RoundedButton(text, new Color(153, 27, 27), new Color(185, 28, 28), Color.WHITE);
    }

    /**
     * Paints a circular avatar badge with the user's or group's initial and optional status dot.
     */
    public static void paintAvatar(
            Graphics2D g2, int x, int y, int size, String name, boolean isGroup, boolean showStatus, boolean online) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

        Color start = isGroup ? new Color(37, 99, 235) : new Color(29, 78, 216);
        Color end = isGroup ? new Color(14, 165, 233) : new Color(56, 189, 248);
        g2.setPaint(new GradientPaint(x, y, start, x + size, y + size, end));
        g2.fillOval(x, y, size, size);

        String letter = (name != null && !name.isBlank())
                ? (isGroup ? "#" : name.trim().substring(0, 1).toUpperCase())
                : "?";
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("Segoe UI", Font.BOLD, Math.max(12, size / 2 - 1)));
        FontMetrics fm = g2.getFontMetrics();
        int tx = x + (size - fm.stringWidth(letter)) / 2;
        int ty = y + ((size - fm.getHeight()) / 2) + fm.getAscent();
        g2.drawString(letter, tx, ty);

        if (showStatus) {
            int dot = Math.max(9, size / 3);
            int dx = x + size - dot + 1;
            int dy = y + size - dot + 1;
            g2.setColor(BG_SIDEBAR);
            g2.fillOval(dx - 2, dy - 2, dot + 4, dot + 4);
            g2.setColor(online ? STATUS_ONLINE : STATUS_OFFLINE);
            g2.fillOval(dx, dy, dot, dot);
        }
    }

    /**
     * Custom rounded button with smooth hover transitions and anti-aliased rendering.
     */
    public static class RoundedButton extends JButton {
        private final Color normalColor;
        private final Color hoverColor;
        private boolean hovered;

        public RoundedButton(String text, Color normalColor, Color hoverColor, Color fgColor) {
            super(text);
            this.normalColor = normalColor;
            this.hoverColor = hoverColor;
            setForeground(fgColor);
            setFont(FONT_SUBHEADING);
            setFocusPainted(false);
            setBorderPainted(false);
            setContentAreaFilled(false);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setBorder(BorderFactory.createEmptyBorder(9, 16, 9, 16));

            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseEntered(java.awt.event.MouseEvent e) {
                    hovered = true;
                    repaint();
                }

                @Override
                public void mouseExited(java.awt.event.MouseEvent e) {
                    hovered = false;
                    repaint();
                }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            Color bg = !isEnabled()
                    ? BG_SELECTED.darker()
                    : (hovered ? hoverColor : normalColor);
            g2.setColor(bg);
            g2.fill(new RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), 10, 10));
            g2.dispose();
            super.paintComponent(g);
        }
    }

    private static final class DarkScrollBarUI extends BasicScrollBarUI {
        @Override
        protected void configureScrollBarColors() {
            thumbColor = new Color(51, 74, 118);
            trackColor = BG_DARKEST;
        }

        @Override
        protected JButton createDecreaseButton(int orientation) {
            return zeroButton();
        }

        @Override
        protected JButton createIncreaseButton(int orientation) {
            return zeroButton();
        }

        private JButton zeroButton() {
            JButton btn = new JButton();
            btn.setPreferredSize(new Dimension(0, 0));
            return btn;
        }

        @Override
        protected void paintThumb(Graphics g, JComponent c, Rectangle thumbBounds) {
            if (thumbBounds.isEmpty() || !scrollbar.isEnabled()) {
                return;
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setColor(thumbColor);
            g2.fillRoundRect(thumbBounds.x + 1, thumbBounds.y + 2,
                    thumbBounds.width - 2, thumbBounds.height - 4, 6, 6);
            g2.dispose();
        }
    }
}
