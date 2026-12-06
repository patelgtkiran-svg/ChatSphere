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
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.util.regex.Pattern;

/**
 * Java Swing Registration window for creating new ChatSphere accounts over TCP.
 */
public class RegisterFrame extends JFrame {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_]{3,20}$");

    private final JTextField usernameField = new JTextField();
    private final JPasswordField passwordField = new JPasswordField();
    private final JPasswordField confirmPasswordField = new JPasswordField();
    private final JCheckBox showPasswordsBox = new JCheckBox("Show passwords");
    private final JTextField hostField = new JTextField();
    private final JTextField portField = new JTextField();
    private final JButton createButton = UiTheme.createPrimaryButton("Create Account");
    private final JButton backButton = UiTheme.createSecondaryButton("Back to Sign In");
    private final JLabel statusLabel = new JLabel(" ", SwingConstants.CENTER);

    public RegisterFrame(String host, int port) {
        super("ChatSphere — Create Account");
        ConfigManager config = new ConfigManager();
        hostField.setText((host != null && !host.isBlank()) ? host : config.getServerHost());
        portField.setText(String.valueOf(port > 0 ? port : config.getServerPort()));
        buildUi();
    }

    private void buildUi() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(500, 700));
        setSize(520, 720);
        setLocationRelativeTo(null);

        JPanel root = new JPanel(new GridBagLayout());
        root.setBackground(UiTheme.BG_DARKEST);
        root.setBorder(BorderFactory.createEmptyBorder(24, 24, 24, 24));

        JPanel card = UiTheme.createAuthCardPanel();

        JLabel title = new JLabel("Create Account");
        title.setFont(UiTheme.FONT_TITLE);
        title.setForeground(UiTheme.TEXT_PRIMARY);
        title.setAlignmentX(Component.CENTER_ALIGNMENT);
        card.add(title);

        JLabel subtitle = new JLabel("Join ChatSphere real-time TCP messaging");
        subtitle.setFont(UiTheme.FONT_SMALL);
        subtitle.setForeground(UiTheme.TEXT_SECONDARY);
        subtitle.setAlignmentX(Component.CENTER_ALIGNMENT);
        card.add(subtitle);
        card.add(Box.createVerticalStrut(22));

        card.add(UiTheme.createFieldLabel("Username (3-20 chars: letters, digits, _)"));
        card.add(Box.createVerticalStrut(6));
        UiTheme.styleTextField(usernameField);
        usernameField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        usernameField.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(usernameField);
        card.add(Box.createVerticalStrut(12));

        card.add(UiTheme.createFieldLabel("Password (6-100 characters)"));
        card.add(Box.createVerticalStrut(6));
        UiTheme.stylePasswordField(passwordField);
        passwordField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        passwordField.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(passwordField);
        card.add(Box.createVerticalStrut(12));

        card.add(UiTheme.createFieldLabel("Confirm Password"));
        card.add(Box.createVerticalStrut(6));
        UiTheme.stylePasswordField(confirmPasswordField);
        confirmPasswordField.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        confirmPasswordField.setAlignmentX(Component.LEFT_ALIGNMENT);
        card.add(confirmPasswordField);

        showPasswordsBox.setOpaque(false);
        showPasswordsBox.setForeground(UiTheme.TEXT_SECONDARY);
        showPasswordsBox.setFont(UiTheme.FONT_SMALL);
        showPasswordsBox.setFocusPainted(false);
        showPasswordsBox.setAlignmentX(Component.LEFT_ALIGNMENT);
        char defaultEcho = passwordField.getEchoChar();
        showPasswordsBox.addActionListener(e -> {
            char echo = showPasswordsBox.isSelected() ? (char) 0 : defaultEcho;
            passwordField.setEchoChar(echo);
            confirmPasswordField.setEchoChar(echo);
        });
        card.add(Box.createVerticalStrut(4));
        card.add(showPasswordsBox);
        card.add(Box.createVerticalStrut(12));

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

        statusLabel.setFont(UiTheme.FONT_SMALL);
        statusLabel.setForeground(UiTheme.TEXT_SECONDARY);
        statusLabel.setAlignmentX(Component.CENTER_ALIGNMENT);
        statusLabel.setMaximumSize(new Dimension(Integer.MAX_VALUE, 28));
        card.add(statusLabel);
        card.add(Box.createVerticalStrut(10));

        createButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 42));
        createButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        createButton.addActionListener(e -> performRegister());
        card.add(createButton);
        card.add(Box.createVerticalStrut(10));

        backButton.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
        backButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        backButton.addActionListener(e -> returnToLogin(null));
        card.add(backButton);

        Dimension cardPref = card.getPreferredSize();
        card.setPreferredSize(new Dimension(420, Math.max(600, cardPref.height + 10)));

        getRootPane().setDefaultButton(createButton);
        root.add(card);
        JScrollPane scroll = new JScrollPane(root);
        UiTheme.styleScrollPane(scroll);
        setContentPane(scroll);
    }

    private void setStatus(String text, Color color) {
        statusLabel.setText(text);
        statusLabel.setForeground(color);
    }

    private void setFormEnabled(boolean enabled) {
        createButton.setEnabled(enabled);
        backButton.setEnabled(enabled);
        usernameField.setEnabled(enabled);
        passwordField.setEnabled(enabled);
        confirmPasswordField.setEnabled(enabled);
        showPasswordsBox.setEnabled(enabled);
        hostField.setEnabled(enabled);
        portField.setEnabled(enabled);
    }

    private void returnToLogin(String prefilledUsername) {
        String host = hostField.getText().trim();
        int port;
        try {
            port = Integer.parseInt(portField.getText().trim());
        } catch (NumberFormatException ex) {
            port = 5000;
        }
        LoginFrame login = new LoginFrame(prefilledUsername, host, port);
        login.setVisible(true);
        dispose();
    }

    private void performRegister() {
        String username = usernameField.getText().trim();
        String password = new String(passwordField.getPassword());
        String confirm = new String(confirmPasswordField.getPassword());
        String host = hostField.getText().trim();
        String portRaw = portField.getText().trim();

        if (!USERNAME_PATTERN.matcher(username).matches()) {
            setStatus("Username must be 3-20 characters (letters, digits, underscore).", UiTheme.STATUS_ERROR);
            return;
        }
        if (password.isBlank() || password.length() < 6 || password.length() > 100) {
            setStatus("Password must be 6-100 non-blank characters.", UiTheme.STATUS_ERROR);
            return;
        }
        if (!password.equals(confirm)) {
            setStatus("Passwords do not match.", UiTheme.STATUS_ERROR);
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
            setStatus("Port must be between 1 and 65535.", UiTheme.STATUS_ERROR);
            return;
        }

        setFormEnabled(false);
        setStatus("Registering on " + host + ":" + port + "...", UiTheme.ACCENT_BLUE_HOVER);

        SwingWorker<Message, Void> worker = new SwingWorker<>() {
            private String failure;

            @Override
            protected Message doInBackground() {
                try (ChatClient client = new ChatClient()) {
                    client.connect(host, port);
                    return client.register(username, password);
                } catch (Exception ex) {
                    failure = "Unable to connect to server: " + ex.getMessage();
                    return null;
                }
            }

            @Override
            protected void done() {
                setFormEnabled(true);
                try {
                    Message response = get();
                    if (response == null) {
                        setStatus(failure, UiTheme.STATUS_ERROR);
                        return;
                    }
                    if (response.getType() == MessageType.SUCCESS) {
                        setStatus("Account created! Redirecting to login...", UiTheme.STATUS_SUCCESS);
                        JOptionPane.showMessageDialog(
                                RegisterFrame.this,
                                "Account '" + username + "' registered successfully!\nYou can now sign in.",
                                "Registration Complete",
                                JOptionPane.INFORMATION_MESSAGE);
                        returnToLogin(username);
                    } else {
                        setStatus(response.getContent(), UiTheme.STATUS_ERROR);
                    }
                } catch (Exception ex) {
                    setStatus("Registration failed: " + ex.getMessage(), UiTheme.STATUS_ERROR);
                }
            }
        };
        worker.execute();
    }
}
