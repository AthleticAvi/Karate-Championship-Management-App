package com.management.kumitegame.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;

/**
 * Warns when the time a screen showed is further from the derived clock than the settings allow,
 * and bounds the time a PAUSE stops a running clock at.
 *
 * <p>The screen's time is what the scorekeeper reacted to, and network delay moves the server's
 * instant by an unknown amount. A PAUSE of a running clock keeps it only within a range, so a
 * client can never add time by pausing: from the derived time less the tolerance, up to the time
 * left at the clock's last action less the time it has run beyond the pause delay limit, never
 * below zero. Outside that, the derived time stands and the action warns. A PAUSE is never refused:
 * the clock must stop.
 */
final class ClockTolerance {

  private ClockTolerance() {
    throw new IllegalStateException("Utility class cannot be instantiated");
  }

  /** For a clock action: what the screen showed against the timer it pressed. */
  static void checkTimeShown(
      ClockState clock,
      ClockActionKind action,
      long timeShownMs,
      Instant at,
      Settings settings,
      List<Warning> raised) {
    boolean outside =
        boundsPause(clock, action, settings)
            ? !isInPauseRange(clock, timeShownMs, at, settings)
            : isOutside(clock, timeShownMs, at, settings);
    if (outside) {
      raised.add(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
    }
  }

  /**
   * The time shown a clock action takes into the clock: as sent, unless it is a PAUSE of a running
   * clock outside the PAUSE range, which takes the derived time instead.
   */
  static long timeShownKept(
      ClockState clock, ClockActionKind action, long timeShownMs, Instant at, Settings settings) {
    if (boundsPause(clock, action, settings) && !isInPauseRange(clock, timeShownMs, at, settings)) {
      return clock.remainingAt(at);
    }
    return timeShownMs;
  }

  /** For a score or penalty: the clock remaining it was sent with, against the main clock. */
  static void checkClockRemaining(
      ClockState mainClock,
      @Nullable Long clockRemainingMs,
      Instant at,
      Settings settings,
      List<Warning> raised) {
    if (clockRemainingMs != null && isOutside(mainClock, clockRemainingMs, at, settings)) {
      raised.add(Warning.CLOCK_REMAINING_OUT_OF_TOLERANCE);
    }
  }

  /**
   * Only a PAUSE of a running clock takes the time shown, and a game created before the limit
   * existed keeps it unbounded, so its stored history folds as it always did, but for a clock that
   * ran out on its own before the PAUSE: see {@link GameFold}.
   */
  private static boolean boundsPause(ClockState clock, ClockActionKind action, Settings settings) {
    return action == ClockActionKind.PAUSE
        && clock.running()
        && settings.pauseDelayLimitMs() != null;
  }

  /**
   * The highest is the time left at the clock's last action, less the time passed beyond the limit:
   * the derived time plus the limit, counted past zero, so a PAUSE that arrives long after the
   * clock ran out puts no time back. Never below zero, so a screen showing the zero the clock
   * derives is kept. Written so a large limit cannot overflow.
   */
  private static boolean isInPauseRange(
      ClockState clock, long shownMs, Instant at, Settings settings) {
    long lowest = clock.remainingAt(at) - settings.timeShownToleranceMs();
    long limit = Objects.requireNonNull(settings.pauseDelayLimitMs());
    long highest = Math.max(0, clock.remainingMs() - Math.max(0, clock.passedAt(at) - limit));
    return shownMs >= lowest && shownMs <= highest;
  }

  private static boolean isOutside(ClockState clock, long shownMs, Instant at, Settings settings) {
    return Math.abs(shownMs - clock.remainingAt(at)) > settings.timeShownToleranceMs();
  }
}
