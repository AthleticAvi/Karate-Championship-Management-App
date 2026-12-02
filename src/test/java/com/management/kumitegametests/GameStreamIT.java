package com.management.kumitegametests;

import static org.assertj.core.api.Assertions.assertThat;

import com.management.athlete.data.AthleteDocumentMapper;
import com.management.athlete.data.AthleteRepository;
import com.management.kumitegame.service.GameChange;
import com.management.kumitegame.service.GameRead;
import com.management.kumitegame.service.KumiteGameService;
import com.management.referee.data.RefereeDocumentMapper;
import com.management.referee.data.RefereeRepository;
import com.management.testsupport.IntegrationTestBase;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * A game's stream over real HTTP: the game first, one event per write that lands, the version as
 * the id, the reconnect, a screen that stops reading, the heartbeat and the shutdown.
 */
class GameStreamIT extends IntegrationTestBase {

  private static final String GAMES = "/api/v1/kumite-games";

  /** Longer than any event takes to arrive here, and far under a write that waits on a screen. */
  private static final Duration PROMPTLY = Duration.ofSeconds(5);

  @Autowired private AthleteRepository athletes;
  @Autowired private RefereeRepository referees;
  @Autowired private KumiteGameService kumiteGameService;
  @Autowired private ApplicationEventPublisher events;
  @LocalServerPort private int port;

  private String aka;
  private String ao;
  private String referee;

  @BeforeEach
  void athletesAndReferee() {
    aka = athletes.save(AthleteDocumentMapper.toNewDocument("Kenji 健二", 61.5)).getId();
    ao = athletes.save(AthleteDocumentMapper.toNewDocument("Haruto", null)).getId();
    referee = referees.save(RefereeDocumentMapper.toNewDocument("Sato")).getId();
  }

  private String address() {
    return "http://localhost:" + port;
  }

  /**
   * One event of a stream: the comment of a heartbeat, or a change with its id and data.
   *
   * @param comment true for a line that starts with a colon, which a browser ignores
   */
  private record Event(@Nullable String id, @Nullable JsonNode data, boolean comment) {

    JsonNode game() {
      return Objects.requireNonNull(data, "a change carries data").get("game");
    }

    JsonNode lastAction() {
      return Objects.requireNonNull(data, "a change carries data").get("lastAction");
    }
  }

  /** A browser's stream, read line by line on a thread of its own, as an {@code EventSource}. */
  private static final class EventStream implements AutoCloseable {

    private final BlockingQueue<Event> events = new LinkedBlockingQueue<>();
    private final CountDownLatch ended = new CountDownLatch(1);
    private final HttpClient client = HttpClient.newHttpClient();
    private final HttpResponse<Stream<String>> response;

    EventStream(String uri, @Nullable String lastEventId) throws Exception {
      HttpRequest.Builder request =
          HttpRequest.newBuilder(URI.create(uri)).header("Accept", "text/event-stream");
      if (lastEventId != null) {
        request.header("Last-Event-ID", lastEventId);
      }
      response = client.send(request.GET().build(), BodyHandlers.ofLines());
      Thread.ofVirtual().start(this::read);
    }

    int status() {
      return response.statusCode();
    }

    private void read() {
      String id = null;
      StringBuilder data = new StringBuilder();
      try {
        for (String line : (Iterable<String>) response.body()::iterator) {
          if (line.isEmpty()) {
            if (!data.isEmpty()) {
              events.add(new Event(id, JsonMapper.shared().readTree(data.toString()), false));
            }
            id = null;
            data.setLength(0);
          } else if (line.startsWith(":")) {
            events.add(new Event(null, null, true));
          } else if (line.startsWith("id:")) {
            id = line.substring("id:".length()).strip();
          } else if (line.startsWith("data:")) {
            data.append(line.substring("data:".length()));
          }
        }
      } catch (RuntimeException closed) {
        // The test closed the stream.
      } finally {
        ended.countDown();
      }
    }

    /** The next change, skipping heartbeats. */
    Event nextChange() throws InterruptedException {
      while (true) {
        Event event = events.poll(PROMPTLY.toMillis(), TimeUnit.MILLISECONDS);
        assertThat(event).as("a change arrives").isNotNull();
        if (!event.comment()) {
          return event;
        }
      }
    }

    /** Whether a heartbeat arrives in time. */
    boolean heartbeatWithin(Duration wait) throws InterruptedException {
      long until = System.nanoTime() + wait.toNanos();
      while (System.nanoTime() < until) {
        Event event = events.poll(10, TimeUnit.MILLISECONDS);
        if (event != null && event.comment()) {
          return true;
        }
      }
      return false;
    }

    /** No change within {@code wait}: heartbeats only. */
    void assertNoChangeWithin(Duration wait) throws InterruptedException {
      long until = System.nanoTime() + wait.toNanos();
      while (System.nanoTime() < until) {
        Event event = events.poll(10, TimeUnit.MILLISECONDS);
        assertThat(event == null || event.comment()).as("no change was sent").isTrue();
      }
    }

    boolean endedWithin(Duration wait) throws InterruptedException {
      return ended.await(wait.toMillis(), TimeUnit.MILLISECONDS);
    }

    @Override
    public void close() {
      response.body().close();
      client.shutdownNow();
    }
  }

  private EventStream follow(String gameId, @Nullable String lastEventId) throws Exception {
    return new EventStream(address() + GAMES + "/" + gameId + "/changes", lastEventId);
  }

  private HttpResponse<String> send(String method, String path, String body) throws Exception {
    return send(address(), method, path, body);
  }

  private static HttpResponse<String> send(String address, String method, String path, String body)
      throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      return client.send(
          HttpRequest.newBuilder(URI.create(address + path))
              .header("Authorization", adminCredentials())
              .header("Content-Type", "application/json")
              .method(method, BodyPublishers.ofString(body))
              .build(),
          BodyHandlers.ofString());
    }
  }

  private static JsonNode json(HttpResponse<String> response) {
    return JsonMapper.shared().readTree(response.body());
  }

  private static String gameBody(String aka, String ao, String referee) {
    return """
    {"format": "ELIMINATION", "medalGame": false, "extraGame": false,
     "akaAthleteId": "%s", "aoAthleteId": "%s",
     "panel": [{"refereeId": "%s", "role": "REFEREE"}]}
    """
        .formatted(aka, ao, referee);
  }

  private static String score(String id) {
    return """
    {"id": "%s", "side": "AKA", "level": "YUKO", "source": "JUDGES"}
    """
        .formatted(id);
  }

  private static String settings(long expectedVersion) {
    return """
    {"durationMs": 90000, "durationsOfferedMs": [90000],
     "pointValues": {"IPPON": 3, "WAZA_ARI": 2, "YUKO": 1}, "leadToWin": 8,
     "finalWindowMs": 15000, "lateScoreWindowMs": 1500, "chuiLimit": 3,
     "roundRobinForfeitPoints": 4, "addTimeStepsMs": [10000],
     "medicalTimeMs": 180000, "timeShownToleranceMs": 1000,
     "expectedVersion": %d}
    """
        .formatted(expectedVersion);
  }

  private String create() throws Exception {
    HttpResponse<String> created = send("POST", GAMES, gameBody(aka, ao, referee));
    assertThat(created.statusCode()).isEqualTo(201);
    return json(created).get("game").get("id").asString();
  }

  private JsonNode scored(String gameId, String scoreId) throws Exception {
    HttpResponse<String> scored = send("POST", GAMES + "/" + gameId + "/scores", score(scoreId));
    assertThat(scored.statusCode()).isEqualTo(200);
    return json(scored).get("game");
  }

  /**
   * The game as it stands comes first, then one event per write that lands, each the public view at
   * the version that is its id, naming the action. A settings change names none, and a retry
   * already on record sends nothing.
   */
  @Test
  void stream_sendsTheGame_thenEachWriteThatLands_withItsVersionAsId_andItsAction()
      throws Exception {
    String gameId = create();
    try (EventStream stream = follow(gameId, null)) {
      assertThat(stream.status()).isEqualTo(200);
      Event first = stream.nextChange();
      assertThat(first.game().get("id").asString()).isEqualTo(gameId);
      assertThat(first.id()).isEqualTo(first.game().get("version").asString());
      assertThat(first.game().get("aka").get("athlete").get("name").asString())
          .isEqualTo("Kenji 健二");

      JsonNode answered = scored(gameId, "s1");
      Event scoredEvent = stream.nextChange();
      assertThat(scoredEvent.id()).isEqualTo(answered.get("version").asString());
      assertThat(scoredEvent.lastAction().get("kind").asString()).isEqualTo("SCORE");
      assertThat(scoredEvent.lastAction().get("entryId").asString()).isEqualTo("s1");
      JsonNode meta = scoredEvent.game().get("aka").get("scores").get(0).get("meta");
      assertThat(meta.has("recordedBy")).as("the public view names no recorder").isFalse();
      assertThat(scoredEvent.game().has("warnings")).isFalse();

      scored(gameId, "s1");
      stream.assertNoChangeWithin(Duration.ofMillis(500));

      HttpResponse<String> changed =
          send(
              "PUT",
              GAMES + "/" + gameId + "/settings",
              settings(answered.get("version").asLong()));
      assertThat(changed.statusCode()).isEqualTo(200);
      Event settingsEvent = stream.nextChange();
      assertThat(settingsEvent.lastAction().isNull()).isTrue();
      assertThat(settingsEvent.game().get("settings").get("durationMs").asLong()).isEqualTo(90_000);
    }
  }

  /**
   * A browser opening its stream again sends the id of the last event it had: an older one gets the
   * game as it stands, the current one nothing, and one that is not a version the game.
   */
  @Test
  void reopenedStream_getsTheGameOnlyWhenItChangedSinceTheLastEventId() throws Exception {
    String gameId = create();
    String before = json(send("GET", GAMES + "/" + gameId, "")).get("version").asString();
    String now = scored(gameId, "s1").get("version").asString();

    try (EventStream older = follow(gameId, before)) {
      Event caughtUp = older.nextChange();
      assertThat(caughtUp.id()).isEqualTo(now);
      assertThat(caughtUp.lastAction().get("entryId").asString()).isEqualTo("s1");
    }
    try (EventStream current = follow(gameId, now)) {
      assertThat(current.status()).isEqualTo(200);
      current.assertNoChangeWithin(Duration.ofMillis(500));
      scored(gameId, "s2");
      assertThat(current.nextChange().lastAction().get("entryId").asString()).isEqualTo("s2");
    }
    try (EventStream unreadable = follow(gameId, "not-a-version")) {
      assertThat(unreadable.nextChange().id())
          .isEqualTo(json(send("GET", GAMES + "/" + gameId, "")).get("version").asString());
    }
  }

  /**
   * Changes handed over one after another reach a screen in that order, however close together, so
   * a screen that keeps the highest version drops none of their actions. Published straight to the
   * application's events, faster than any scorekeeper writes.
   */
  @Test
  void changesInQuickSuccession_reachTheScreenInTheOrderTheyWereHandedOver() throws Exception {
    String gameId = create();
    try (EventStream stream = follow(gameId, null)) {
      long first = Long.parseLong(stream.nextChange().id());
      GameRead read = kumiteGameService.get(gameId);
      List<String> handedOver = new ArrayList<>();
      for (long version = first + 1; version <= first + 200; version++) {
        events.publishEvent(
            new GameChange(
                new GameRead(
                    read.game(),
                    version,
                    read.state(),
                    read.athletes(),
                    read.referees(),
                    read.serverTime()),
                null));
        handedOver.add(Long.toString(version));
      }

      List<String> received = new ArrayList<>();
      for (int i = 0; i < handedOver.size(); i++) {
        received.add(stream.nextChange().id());
      }

      assertThat(received).containsExactlyElementsOf(handedOver);
    }
  }

  /** A stream asks for events, and a game that does not exist still answers its problem detail. */
  @Test
  void unknownGame_isNotFound_asProblemDetail() throws Exception {
    try (HttpClient client = HttpClient.newHttpClient()) {
      HttpResponse<String> answer =
          client.send(
              HttpRequest.newBuilder(URI.create(address() + GAMES + "/no-such-game/changes"))
                  .header("Accept", "text/event-stream")
                  .build(),
              BodyHandlers.ofString());

      assertThat(answer.statusCode()).isEqualTo(404);
      assertThat(answer.headers().firstValue("Content-Type")).hasValue("application/problem+json");
      assertThat(json(answer).get("status").asInt()).isEqualTo(404);
    }
  }

  /**
   * A screen that opened its stream and stopped reading fills the socket, and every send to it
   * blocks. The scorekeeper's writes still answer at once, and another screen still gets each one.
   */
  @Test
  void stalledScreen_delaysNeitherTheWriteNorAnotherScreen() throws Exception {
    String gameId = create();
    try (Socket stalled = new Socket()) {
      stalled.setReceiveBufferSize(1024);
      stalled.connect(new InetSocketAddress("localhost", port));
      OutputStream out = stalled.getOutputStream();
      out.write(
          ("GET "
                  + GAMES
                  + "/"
                  + gameId
                  + "/changes HTTP/1.1\r\nHost: localhost\r\n"
                  + "Accept: text/event-stream\r\n\r\n")
              .getBytes(StandardCharsets.US_ASCII));
      out.flush();

      try (EventStream healthy = follow(gameId, null)) {
        healthy.nextChange();
        List<Long> answerMillis = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
          long start = System.nanoTime();
          JsonNode game = scored(gameId, "s" + i);
          answerMillis.add(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start));
          Event seen = healthy.nextChange();
          assertThat(seen.id()).isEqualTo(game.get("version").asString());
        }
        assertThat(answerMillis)
            .as("no write waited on the stalled screen")
            .allMatch(ms -> ms < 2_000);
      }
    }
  }

  /** A game in an application started by hand, made through its own API. */
  private static String gameIn(String address) throws Exception {
    String athlete =
        json(send(address, "POST", "/api/v1/athletes", "{\"name\": \"Kenji\"}"))
            .get("id")
            .asString();
    String other =
        json(send(address, "POST", "/api/v1/athletes", "{\"name\": \"Haruto\"}"))
            .get("id")
            .asString();
    String judge =
        json(send(address, "POST", "/api/v1/referees", "{\"name\": \"Sato\"}"))
            .get("id")
            .asString();
    HttpResponse<String> created = send(address, "POST", GAMES, gameBody(athlete, other, judge));
    assertThat(created.statusCode()).isEqualTo(201);
    return address + GAMES + "/" + json(created).get("game").get("id").asString() + "/changes";
  }

  /**
   * In an application of its own, with a short heartbeat and the shipped timeout: an open stream is
   * sent comments, and closing the application ends it, so the graceful shutdown's 20 seconds are
   * not spent waiting on it.
   */
  @Test
  void heartbeat_keepsOpenStreamAlive_andShutdownEndsItWithoutWaiting() throws Exception {
    ConfigurableApplicationContext application =
        startApplication(replicaSetUri(), Map.of("game-stream.heartbeat", "100ms"));
    try (EventStream stream = new EventStream(gameIn(addressOf(application)), null)) {
      stream.nextChange();
      assertThat(stream.heartbeatWithin(PROMPTLY)).as("a heartbeat arrives").isTrue();
      assertThat(stream.heartbeatWithin(PROMPTLY)).as("and keeps arriving").isTrue();

      long start = System.nanoTime();
      application.close();
      long closedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

      assertThat(closedMillis).as("shutdown did not wait on the open stream").isLessThan(10_000);
      assertThat(stream.endedWithin(PROMPTLY)).as("the stream ended").isTrue();
    } finally {
      application.close();
    }
  }

  /** The server ends a stream after its timeout, and the browser opens it again by itself. */
  @Test
  void stream_isEndedAfterItsTimeout() throws Exception {
    try (ConfigurableApplicationContext application =
            startApplication(
                replicaSetUri(),
                Map.of("game-stream.timeout", "1s", "game-stream.heartbeat", "100ms"));
        EventStream stream = new EventStream(gameIn(addressOf(application)), null)) {
      stream.nextChange();
      assertThat(stream.endedWithin(PROMPTLY)).as("the server ended it").isTrue();
    }
  }
}
