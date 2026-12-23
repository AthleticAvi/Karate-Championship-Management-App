package com.management.launcher;

import java.util.concurrent.atomic.AtomicBoolean;

/** What the operator or another process asked this launcher to do. */
final class Commands {

  private final AtomicBoolean openRequested = new AtomicBoolean();
  private final AtomicBoolean stopRequested = new AtomicBoolean();

  void requestOpen() {
    openRequested.set(true);
  }

  void requestStop() {
    stopRequested.set(true);
  }

  boolean isStopRequested() {
    return stopRequested.get();
  }

  /** Whether an open was asked for since the last call. */
  boolean takeOpen() {
    return openRequested.getAndSet(false);
  }
}
