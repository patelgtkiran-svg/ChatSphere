package com.chatsphere.server;

import org.mindrot.jbcrypt.BCrypt;

import java.util.regex.Pattern;

/**
 * Server-side validation and BCrypt password hashing utilities.
 */
public final class SecurityUtils {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9_]{3,20}$");
    private static final Pattern GROUP_NAME_PATTERN = Pattern.compile("^[a-zA-Z0-9 _\\-]{2,40}$");
    private static final int BCRYPT_COST = 10;

    private SecurityUtils() {
    }

    /**
     * Validates that a username is 3-20 characters of letters, digits, or underscores.
     */
    public static boolean isValidUsername(String username) {
        return username != null && USERNAME_PATTERN.matcher(username.trim()).matches();
    }

    /**
     * Validates that a password meets minimum length requirements (6-100 non-blank characters).
     */
    public static boolean isValidPassword(String password) {
        return password != null && !password.isBlank() && password.length() >= 6 && password.length() <= 100;
    }

    /**
     * Validates that a group name is 2-40 characters of letters, digits, spaces, hyphens, or underscores.
     */
    public static boolean isValidGroupName(String groupName) {
        return groupName != null && GROUP_NAME_PATTERN.matcher(groupName.trim()).matches();
    }

    /**
     * Generates a salted BCrypt hash for persistent storage.
     */
    public static String hashPassword(String plainPassword) {
        if (!isValidPassword(plainPassword)) {
            throw new IllegalArgumentException("Password must be between 6 and 100 characters.");
        }
        return BCrypt.hashpw(plainPassword, BCrypt.gensalt(BCRYPT_COST));
    }

    /**
     * Verifies a plaintext password against a stored BCrypt hash.
     */
    public static boolean verifyPassword(String plainPassword, String passwordHash) {
        if (plainPassword == null || passwordHash == null || passwordHash.isBlank()) {
            return false;
        }
        try {
            return BCrypt.checkpw(plainPassword, passwordHash);
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }
}
