package com.management.kumitegametests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import com.management.athlete.service.AthleteService;
import com.management.kumitegame.domain.ClockAction;
import com.management.kumitegame.domain.ClockActionKind;
import com.management.kumitegame.domain.GameFormat;
import com.management.kumitegame.domain.GameState;
import com.management.kumitegame.domain.GameStatus;
import com.management.kumitegame.domain.NewClockAction;
import com.management.kumitegame.domain.NewGame;
import com.management.kumitegame.domain.Timer;
import com.management.kumitegame.domain.Warning;
import com.management.kumitegame.service.KumiteGameService;
import com.management.testsupport.IntegrationTestBase;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * A main clock left running when the application stopped, as after a crash on the laptop: the
 * restart pauses it at the time it had, under the {@code local} profile only.
 *
 * <p>Starts the application by hand, each time on this test's own database, with a 2 s bout, so the
 * clock runs out while the application is down.
 */
class ClockRecoveryIT {

  private static final long DURATION_MS = 2_000;
  private static final String GAMES = "/api/v1/kumite-games/";

  private final String database = "clock-recovery-" + UUID.randomUUID();

  private ConfigurableApplicationContext boot(String profile) {
    return IntegrationTestBase.startApplication(
        profile,
        IntegrationTestBase.replicaSetUri(),
        Map.of(
            "spring.mongodb.database", database, "kumite-game.rules.duration", DURATION_MS + "ms"));
  }

  @Test
  void local_pausesEveryClockLeftRunningOnce_andDevLeavesIt() throws Exception {
    String running;
    String paused;
    try (ConfigurableApplicationContext dev = boot("dev")) {
      KumiteGameService games = dev.getBean(KumiteGameService.class);
      running = created(dev);
      paused = created(dev);
      for (String gameId : List.of(running, paused)) {
        clock(games, gameId, "start", ClockActionKind.START);
      }
      clock(games, paused, "pause", ClockActionKind.PAUSE);
    }

    try (ConfigurableApplicationContext dev = boot("dev")) {
      KumiteGameService games = dev.getBean(KumiteGameService.class);
      await()
          .atMost(Duration.ofSeconds(10))
          .until(() -> games.get(running).state().status() == GameStatus.TIME_UP);
      assertThat(games.get(running).game().clockActions()).hasSize(1);
    }

    try (ConfigurableApplicationContext local = boot("local")) {
      KumiteGameService games = local.getBean(KumiteGameService.class);
      List<ClockAction> actions = games.get(running).game().clockActions();
      assertThat(actions).hasSize(2);
      ClockAction pause = actions.getLast();
      assertThat(pause.action()).isEqualTo(ClockActionKind.PAUSE);
      assertThat(pause.id()).isEqualTo("recover-" + actions.getFirst().meta().recordedAt());
      assertThat(pause.meta().recordedAt()).isEqualTo(actions.getFirst().meta().recordedAt());
      assertThat(pause.meta().raisedWarnings()).containsExactly(Warning.CLOCK_INTERRUPTED);
      GameState state = games.get(running).state();
      assertThat(state.status()).isEqualTo(GameStatus.FIGHTING);
      assertThat(state.mainClock().running()).isFalse();
      assertThat(state.mainClock().remainingMs()).isEqualTo(DURATION_MS);
      assertThat(games.get(paused).game().clockActions()).hasSize(2);

      assertThat(read(local, GAMES + running + "/full-view")).contains("CLOCK_INTERRUPTED");
      assertThat(read(local, GAMES + running))
          .contains(pause.id())
          .doesNotContain("CLOCK_INTERRUPTED");
    }

    try (ConfigurableApplicationContext local = boot("local")) {
      KumiteGameService games = local.getBean(KumiteGameService.class);
      assertThat(games.get(running).game().clockActions()).hasSize(2);
      assertThat(games.get(paused).game().clockActions()).hasSize(2);
    }
  }

  private static String created(ConfigurableApplicationContext context) {
    AthleteService athletes = context.getBean(AthleteService.class);
    String aka = athletes.create("Kenji", null).id();
    String ao = athletes.create("Haruto", null).id();
    return context
        .getBean(KumiteGameService.class)
        .create(
            new NewGame(GameFormat.ELIMINATION, false, false, aka, ao, List.of()),
            IntegrationTestBase.ADMIN)
        .game()
        .game()
        .id();
  }

  private static void clock(
      KumiteGameService games, String gameId, String id, ClockActionKind action) {
    games.recordClockAction(
        gameId,
        new NewClockAction(id, Timer.MAIN, null, action, DURATION_MS, null, null),
        null,
        IntegrationTestBase.ADMIN);
  }

  /** Over IPv4 loopback, where the local profile listens. */
  private static String read(ConfigurableApplicationContext context, String path) throws Exception {
    String port = context.getEnvironment().getProperty("local.server.port");
    HttpResponse<String> response =
        IntegrationTestBase.send(
            HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .header("Authorization", IntegrationTestBase.adminCredentials())
                .GET());
    assertThat(response.statusCode()).isEqualTo(200);
    return response.body();
  }
}
