package com.management.referee.domain;

import com.management.domain.IdentityChangedException;

/** A rename lost to another write on the same referee. */
public class RefereeChangedException extends IdentityChangedException {

  private final transient Referee current;

  public RefereeChangedException(Referee current, Throwable cause) {
    super("referee", "Referee " + current.id() + " was changed by another request", cause);
    this.current = current;
  }

  /** The referee as it now stands. */
  @Override
  public Referee current() {
    return current;
  }
}
