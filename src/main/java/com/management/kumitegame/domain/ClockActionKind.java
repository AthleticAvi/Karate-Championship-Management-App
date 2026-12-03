package com.management.kumitegame.domain;

/** What a clock action did. The effect of each is in {@code ClockState}. */
public enum ClockActionKind {
  START,
  PAUSE,
  RESTART,
  ADD_TIME,
  SET_TIME,
  TIME_UP;

  /** Needs an amount: the time added, or the time set. */
  public boolean hasAmount() {
    return this == ADD_TIME || this == SET_TIME;
  }

  /** On the main clock, puts time back after it reached zero. */
  public boolean isPuttingTimeBack() {
    return this == ADD_TIME || this == RESTART || this == SET_TIME;
  }

  /**
   * On the main clock, a START once the game is TIME_UP, such as a late double tap at the buzzer:
   * recorded with a warning, and it changes nothing, so the clock stays stopped at zero and no
   * exchange opens. Only the game's own status counts: while DECIDED, a clock action warns as any
   * clock action then.
   */
  boolean isStartAfterTimeUp(GameStatus status) {
    return this == START && status == GameStatus.TIME_UP;
  }
}
