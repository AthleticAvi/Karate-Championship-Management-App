package com.management.athlete.domain;

import com.management.domain.IdentityChangedException;

/** An update lost to another write on the same athlete. */
public class AthleteChangedException extends IdentityChangedException {

  private final transient Athlete current;

  public AthleteChangedException(Athlete current, Throwable cause) {
    super("athlete", "Athlete " + current.id() + " was changed by another request", cause);
    this.current = current;
  }

  /** The athlete as it now stands. */
  @Override
  public Athlete current() {
    return current;
  }
}
