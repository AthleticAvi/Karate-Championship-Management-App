package com.management.launcher;

import java.time.Duration;
import java.util.function.BooleanSupplier;

/** Waiting for something outside this process that gives no signal of its own. */
final class Waiting {

  private static final long PAUSE_MILLIS = 200;

  private Waiting() {
    throw new AssertionError("No instances");
  }

  /** Whether {@code done} became true within {@code limit}, and before {@code abandoned} did. */
  static boolean until(BooleanSupplier done, Duration limit, BooleanSupplier abandoned) {
    long deadline = System.nanoTime() + limit.toNanos();
    while (true) {
      if (done.getAsBoolean()) {
        return true;
      }
      if (abandoned.getAsBoolean() || System.nanoTime() - deadline > 0) {
        return false;
      }
      pause();
    }
  }

  static void pause() {
    try {
      Thread.sleep(PAUSE_MILLIS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while waiting", e);
    }
  }
}
