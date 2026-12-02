package com.management.kumitegame.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import com.management.kumitegame.domain.KumiteGame;
import com.management.kumitegame.service.GameChange;
import com.management.kumitegame.service.GameRead;
import com.management.testsupport.TestClock;
import com.management.testsupport.TestGames;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** The events a write publishes reach every consumer, and never fail the write. */
class PublishedGameChangesTest {

  private static GameChange change() {
    KumiteGame game = TestGames.game();
    return new GameChange(
        new GameRead(game, 3, game.state(TestClock.NOW), Map.of(), Map.of(), TestClock.NOW), null);
  }

  /**
   * The event arrives on the writer's thread after the save: a consumer that fails must not answer
   * the saved write as failed, and the next consumer still gets the change.
   */
  @Test
  void failingConsumer_neverReachesTheWriter_andTheNextStillGetsTheChange() {
    PublishedGameChanges source = new PublishedGameChanges();
    List<GameChange> received = new ArrayList<>();
    source.subscribe(change -> {
      throw new IllegalStateException("a consumer that fails");
    });
    source.subscribe(received::add);
    GameChange change = change();

    assertThatCode(() -> source.on(change)).doesNotThrowAnyException();

    assertThat(received).containsExactly(change);
  }
}
