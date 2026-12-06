package com.chatsphere.gui;

import com.chatsphere.client.ChatClient;
import com.chatsphere.config.ConfigManager;
import com.chatsphere.protocol.Message;
import com.chatsphere.protocol.MessageType;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;

/**
 * Java Swing Login window for the ChatSphere desktop client.
 * Performs TCP connection and authentication on a background SwingWorker thread.
 */
public class LoginFrame extends JFrame {

    private final JTextField usernameField = new JTextField();
    private final JPasswordField passwordField = new JPasswordField();
    private final JTextField hostField = new JTextField();
    private final JTextField portField = new JTextField();
    private final JCheckBox showPasswordBox = new JCheckBox("Show password");
    private final JButton loginButton = UiTheme.createPrimaryButton("Sign In");
    private final JButton registerButton = UiTheme.createSecondaryButton("Create an Account");
    private final JLabel statusLabel = new JLabel(" ", SwingConstants.CENTER);

    public LoginFrame() {
        this(null, null, 0);
    }

    public LoginFrame(String prefilledUsername, String host, int port) {
        super("ChatSphere — Sign In");
        ConfigManager config = new ConfigManager();
        String initialHost = (host != null && !host.isBlank()) ? host : config.getServerHost();
        int initialPort = port > 0 ? port : config.getServerPort();

        hostField.setText(initialHost);
        portField.setText(String.valueOf(initialPort));
        if (prefilledUsername != null && !prefilledUsername.isBlank()) {
            usernameField.setText(prefilledUsername);
        }

        buildUi();
    }

    private void buildUi() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(500, 670));
        setSize(520, 700);
        setLocationRelativeTo(null);

        JPanel root = new JPanel(new GridBagLayout());
        root.setBackground(UiTheme.BG_DARKEST);
        root.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));

        JPanel card = UiTheme.createAuthCardPanel();

        // Brand emblem + header
        JPanel logo = createLogoEmblem();
        logo.setAlignmentX(Component.CENTER_ALIGNMENT);
        card.add(logo);
        card.add(Box.createVerticalStrut(10));

        JLabel title = new JLabel("ChatSphere");
        title.setFont(UiTheme.FONT_TITLE);
        title.setForeground(UiTheme.TEXT_PRIMARY);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        card.add(title);

        JLabel subtitle = new JLabel("Real-Time TCP Desktop Messenger");
        subtitle.setFont(UiTheme.FONT_SMALL);
        subtitle.setForeground(UiTheme.TEXT_SECONDARY);
        subtitle.setAlignmentX(Component.CENTER_ALIGNMENT);
        card.add(subtitle);
        card.add(Box.createVerticalStrut(22));

        // Username
        card.add(UiTheme.createFieldLabel("Username"));
        card.add(Box.createVerticalStrut(6));
        UiTheme.styleTextField(usernameField);
        usernameField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        usernameField.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(usernameField);
        card.add(Box.createVerticalStrut(14));

        // Password
        card.add(UiTheme.createFieldLabel("Password"));
        card.add(Box.createVerticalStrut(6));
        UiTheme.stylePasswordField(passwordField);
        passwordField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        passwordField.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(passwordField);

        showPasswordBox.setOpaque(false);
        showPasswordBox.setForeground(UiTheme.TEXT_SECONDARY);
        showPasswordBox.setFont(UiTheme.FONT_SMALL);
        showPasswordBox.setFocusPainted(false);
        showPasswordBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        char defaultEcho = passwordField.getEchoChar();
        showPasswordBox.addActionListener(e ->
                passwordField.setEchoChar(showPasswordBox.isSelected() ? (char) 0 : defaultEcho));
        card.add(Box.createVerticalStrut(4));
        card.add(showPasswordBox);
        card.add(Box.createVerticalStrut(12));

        // Server Host & Port
        JPanel serverRow = new JPanel(new GridLayout(1, 2, 10, 0));
        serverRow.setOpaque(false);
        serverRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
        serverRow.setAlignmentX(Component.LEFT_ALIGNMENT);

        JPanel hostCol = new JPanel(new BorderLayout(0, 4));
        hostCol.setOpaque(false);
        hostCol.add(UiTheme.createFieldLabel("Server Host"), BorderLayout.NORTH);
        UiTheme.styleTextField(hostField);
        hostCol.add(hostField, BorderLayout.CENTER);

        JPanel portCol = new JPanel(new BorderLayout(0, 4));
        portCol.setOpaque(false);
        portCol.add(UiTheme.createFieldLabel("TCP Port"), BorderLayout.NORTH);
        UiTheme.styleTextField(portField);
        portCol.add(portField, BorderLayout.CENTER);

        serverRow.add(hostCol);
        serverRow.add(portCol);
        card.add(serverRow);
        card.add(Box.createVerticalStrut(14));

        // Status label
        statusLabel.setFont(UiTheme.FONT_SMALL);
        statusLabel.setForeground(UiTheme.TEXT_SECONDARY);
        statusLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        statusLabel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        card.add(statusLabel);
        card.add(Box.createVerticalStrut(10));

        // Sign In Button
        loginButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        loginButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        loginButton.addActionListener(e -> performLogin());
        card.add(loginButton);
        card.add(Box.createVerticalStrut(10));

        // Register Button
        registerButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        registerButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        registerButton.addActionListener(e -> openRegisterScreen());
        card.add(registerButton);

        Dimension cardPref = card.getPreferredSize();
        card.setPreferredSize(new Dimension(420, Math.max(570, cardPref.height + 10)));

        getRootPane().setDefaultButton(loginButton);
        root.add(card);
        JScrollPane scroll = new JScrollPane(root);
        UiTheme.styleScrollPane(scroll);
        setContentPane(scroll);
    }

    private JPanel createLogoEmblem() {
        JPanel emblem = new JPanel() {
            @Override
            protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setPaint(new GradientPaint(0, 0, new Color(37, 99, 235), 52, 52, new Color(56, 189, 248)));
                g2.fillOval(2, 2, 48, 48);
                g2.setColor(Color.WHITE);
                g2.fillRoundRect(14, 17, 24, 16, 8, 8);
                g2.fillPolygon(new int[]{19, 25, 18}, new int[]{32, 32, 39}, 3);
                g2.dispose();
            }
        };
        emblem.setOpaque(false);
        emblem.setPreferredSize(new Dimension(52, 52));
        emblem.setMaximumSize(new Dimension(52, 52));
        return emblem;
    }

    private void setStatus(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }

    private void setFormEnabled(boolean enabled) {
        loginButton.setEnabled(enabled);
        registerButton.setEnabled(enabled);
        usernameField.setEnabled(enabled);
        passwordField.setEnabled(enabled);
        showPasswordBox.setEnabled(enabled);
        hostField.setEnabled(enabled);
        portField.setEnabled(enabled);
    }

    private void openRegisterScreen() {
        String host = hostField.getText().trim();
        int port = parsePortOrDefault();
        RegisterFrame registerFrame = new RegisterFrame(host, port);
        registerFrame.setVisible(true);
        dispose();
    }

    private int parsePortOrDefault() {
        try {
            int p = Integer.parseInt(portField.getText().trim());
            return (p >= 1 && p <= 65535) ? p : 5000;
        } catch (NumberFormatException ex) {
            return 5000;
        }
    }

    private void performLogin() {
        String username = usernameField.getText().trim();
        String password = new String(passwordField.getPassword());
        String host = hostField.getText().trim();
        String portRaw = portField.getText().trim();

        if (username.isEmpty() || password.isEmpty()) {
            setStatus("Please enter both username and password.", UiTheme.STATUS_ERROR);
            return;
        }
        if (host.isEmpty()) {
            setStatus("Server host cannot be empty.", UiTheme.STATUS_ERROR);
            return;
        }

        int port;
        try {
            port = Integer.parseInt(portRaw);
            if (port < 1 || port > 65535) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException ex) {
            setStatus("Port must be a valid number between 1 and 65535.", UiTheme.STATUS_ERROR);
            return;
        }

        setFormEnabled(false);
        setStatus("Connecting to " + host + ":" + port + "...", UiTheme.ACCENT_BLUE_HOVER);

        SwingWorker<LoginAttemptResult, Void> worker = new SwingWorker<>() {
            @Override
            protected LoginAttemptResult doInBackground() {
                ChatClient client = new ChatClient();
                try {
                    client.connect(host, port);
                    Message response = client.login(username, password);
                    if (response.getType() == MessageType.SUCCESS && client.getCurrentUser() != null) {
                        return new LoginAttemptResult(client, response, null);
                    }
                    client.close();
                    return new LoginAttemptResult(null, response, response.getContent());
                } catch (Exception ex) {
                    client.close();
                    return new LoginAttemptResult(null, null,
                            "Unable to connect to server: " + ex.getMessage());
                }
            }

            @Override
            protected void done() {
                try {
                    LoginAttemptResult result = get();
                    if (result.client != null) {
                        ChatFrame dashboard = new ChatFrame(result.client, result.loginResponse, host, port);
                        dashboard.setVisible(true);
                        dispose();
                    } else {
                        setFormEnabled(true);
                        setStatus(result.errorMessage != null ? result.errorMessage : "Login failed.",
                                UiTheme.STATUS_ERROR);
                    }
                } catch (Exception ex) {
                    setFormEnabled(true);
                    setStatus("Unexpected login error: " + ex.getMessage(), UiTheme.STATUS_ERROR);
                }
            }
        };
        worker.execute();
    }

    private record LoginAttemptResult(ChatClient client, Message loginResponse, String errorMessage) {
    }

    public static void main(String[] args) {
        UiTheme.applyLookAndFeelDefaults();
        SwingUtilities.invokeLater(() -> {
            LoginFrame frame = new LoginFrame();
            frame.setVisible(true);
        });
    }
}
