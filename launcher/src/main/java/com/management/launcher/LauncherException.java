package com.management.launcher;

import org.jspecify.annotations.Nullable;

/**
 * A failure the operator can be told about: what to say, and the path, port or address it is about.
 */
final class LauncherException extends RuntimeException {

  private static final long serialVersionUID = 1L;

  private final Message operatorMessage;
  private final String detail;

  LauncherException(Message operatorMessage, String detail, @Nullable Throwable cause) {
    super(operatorMessage + ": " + detail, cause);
    this.operatorMessage = operatorMessage;
    this.detail = detail;
  }

  LauncherException(Message operatorMessage, String detail) {
    this(operatorMessage, detail, null);
  }

  Message operatorMessage() {
    return operatorMessage;
  }

  String detail() {
    return detail;
  }
}
