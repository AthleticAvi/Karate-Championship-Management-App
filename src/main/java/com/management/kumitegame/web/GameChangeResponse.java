package com.management.kumitegame.web;

import org.jspecify.annotations.Nullable;

/**
 * One event on a game's stream: the game's public view as it now stands, and the action that
 * changed it. The event's id is the game's {@code version}: a screen keeps the highest it has seen,
 * so order and a missed event do not matter.
 *
 * @param lastAction the entry recorded last, so a screen plays its animation once, by its id,
 *     without comparing two games. Empty after a settings change, which records no entry
 */
public record GameChangeResponse(KumiteGameResponse game, @Nullable LastActionResponse lastAction) {

  /**
   * The action that changed the game. Find the entry by its id in the game, for what it holds.
   *
   * @param kind the list the entry sits in
   * @param entryId the entry's {@code meta.id}
   */
  public record LastActionResponse(Kind kind, String entryId) {}

  /** One per kind of entry, as the actions on a game name them. */
  public enum Kind {
    SCORE,
    PENALTY,
    CLOCK_ACTION,
    SENSHU_RECORD,
    ASSIGNMENT,
    AMENDMENT,
    RESULT,
    STATUS_CHANGE
  }
}
