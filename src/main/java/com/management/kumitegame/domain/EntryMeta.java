package com.management.kumitegame.domain;

import java.time.Instant;
import java.util.List;

/**
 * What every entry carries, composed into each one rather than inherited.
 *
 * @param id given by the client, one per action, and the key a retry is recognised by; given by the
 *     game for a PAUSE of a clock left running
 * @param order one counter across the whole game, so the lists read in order tell the game
 * @param recordedAt the server's instant; for a PAUSE of a clock left running, that of the entry
 *     before it
 * @param recordedBy the signed-in account that recorded it, or the application, for what it records
 *     on its own
 * @param raisedWarnings what the action breached, applied all the same
 */
public record EntryMeta(
    String id, int order, Instant recordedAt, String recordedBy, List<Warning> raisedWarnings) {

  public EntryMeta {
    raisedWarnings = List.copyOf(raisedWarnings);
  }
}
