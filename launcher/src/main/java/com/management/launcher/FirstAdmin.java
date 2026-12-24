package com.management.launcher;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The first Admin the operator chose. {@link #toString()} leaves the password out.
 *
 * <p>The limits are the application's own, checked here so the operator hears about them in the
 * prompt: see {@code [accounts]} in {@code src/main/java/com/management/config/README.md}.
 */
record FirstAdmin(String username, String password) {

  private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._-]{1,64}");
  private static final int LONGEST_PASSWORD_BYTES = 72;

  /** The framework would resolve this inside the value, and hash something else. */
  private static final String PLACEHOLDER = "${";

  /** What is wrong with these values, or empty when the application takes them. */
  static Optional<Message> problemWith(String username, String password, String repeated) {
    if (!USERNAME.matcher(username).matches()) {
      return Optional.of(Message.USERNAME_INVALID);
    }
    if (password.isBlank()) {
      return Optional.of(Message.PASSWORD_MISSING);
    }
    if (password.getBytes(StandardCharsets.UTF_8).length > LONGEST_PASSWORD_BYTES) {
      return Optional.of(Message.PASSWORD_TOO_LONG);
    }
    if (password.contains(PLACEHOLDER)) {
      return Optional.of(Message.PASSWORD_INVALID);
    }
    if (!password.equals(repeated)) {
      return Optional.of(Message.PASSWORDS_DIFFER);
    }
    return Optional.empty();
  }

  @Override
  public String toString() {
    return "FirstAdmin{username=" + username + "}";
  }
}
