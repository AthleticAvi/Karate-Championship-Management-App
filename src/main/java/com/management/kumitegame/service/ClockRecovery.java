package com.management.kumitegame.service;

import com.management.config.DatastoreAccepted;
import java.time.Clock;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * On the offline laptop, pauses every main clock left running when the application stopped, such as
 * after a crash or a power loss, so a game comes back at the time it had and not at time up.
 *
 * <p><strong>Under the {@code local} profile only.</strong> A hosted instance that restarts does
 * not interrupt a bout: the screens keep the time.
 *
 * <p>Runs once, after {@link DatastoreAccepted}, so nothing is written to a datastore about to be
 * refused. Nothing orders it against the first Admin's setup, which may then stop the application:
 * the pauses stay, and the next start adds nothing. The datastore may first answer after the port
 * opens, so a game acted on since this bean was built is live and kept. A failure is logged and
 * never stops the application: the scorekeeper can still pause and set the time by hand.
 */
@Component
@Profile("local")
class ClockRecovery {

  private static final Logger log = LoggerFactory.getLogger(ClockRecovery.class);

  private final KumiteGameService games;
  private final Instant startedAt;

  ClockRecovery(KumiteGameService games, Clock clock) {
    this.games = games;
    this.startedAt = clock.instant();
  }

  @EventListener(DatastoreAccepted.class)
  void pauseClocksLeftRunning() {
    try {
      games.pauseClocksLeftRunning(startedAt);
    } catch (RuntimeException failed) {
      log.warn("The games could not be read, so no clock left running was paused", failed);
    }
  }
}
