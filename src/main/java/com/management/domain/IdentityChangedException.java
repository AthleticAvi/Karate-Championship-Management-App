package com.management.domain;

/**
 * A change to a named identity lost to another write on it.
 *
 * <p>A change sets values, so it is not retried: that would overwrite what the caller never saw.
 * The identity as it now stands goes back instead, so the caller can decide. Each kind has its own
 * subclass, which holds that identity in its own type, and its feature's handler answers with
 * {@link #current()}, in its own response shape. A kind no feature answers reaches the catch-all, a
 * 500.
 *
 * <p>{@link #current()} is an {@code Object} here because Java allows no generic exception type:
 * each subclass narrows it.
 */
public abstract class IdentityChangedException extends RuntimeException {

  private final String noun;

  /** The noun is in lower case, such as {@code athlete}. */
  protected IdentityChangedException(String noun, String message, Throwable cause) {
    super(message, cause);
    this.noun = noun;
  }

  public String noun() {
    return noun;
  }

  /** The domain type as it now stands. */
  public abstract Object current();
}
