package com.management.kumitegame.domain;

/**
 * The end of a game in one command, as the client sent it: a TIME_UP on the main clock, the result,
 * and its approval. Each step carries the id the client made for it, as when it is sent alone.
 *
 * @param timeUpId the TIME_UP's id; unused when the game is not FIGHTING, so no TIME_UP is recorded
 * @param timeShownMs what the main clock's screen showed, as a TIME_UP sent alone carries it
 * @param approvalId the APPROVE's id
 */
public record NewEnding(String timeUpId, long timeShownMs, NewResult result, String approvalId) {

  NewClockAction timeUp() {
    return new NewClockAction(
        timeUpId, Timer.MAIN, null, ClockActionKind.TIME_UP, timeShownMs, null, null);
  }

  NewStatusChange approval() {
    return new NewStatusChange(approvalId, StatusChangeKind.APPROVE, null);
  }
}
