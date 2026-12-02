package com.management.kumitegame.web;

import com.management.config.GameStreamProperties;
import com.management.config.KumiteGameProperties;
import com.management.kumitegame.service.GameChange;
import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
import org.springframework.util.function.SingletonSupplier;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import tools.jackson.databind.json.JsonMapper;

/**
 * The open streams of every game, and what is sent on them: each change {@link GameChangeSource}
 * hands over, a heartbeat, and the end of every stream on shutdown.
 *
 * <p><strong>The open streams are the only state,</strong> in memory, and lost with the instance. A
 * browser opens its stream again by itself, sending the id of the last event it had, and gets the
 * game when it changed meanwhile.
 *
 * <p><strong>Each stream sends on a lane of its own:</strong> one virtual thread that takes what is
 * queued for it in order. Nothing is sent on the thread that hands a change over, which is the
 * scorekeeper's request: it only queues the change, and the first lane to send it maps and writes
 * it out, once for every stream. A send to a screen that stopped reading blocks its own lane until
 * the container's write timeout fails it, so a stalled screen delays neither a write's answer, nor
 * another screen, nor the shutdown. A stream's events leave in the order they were handed over.
 *
 * <p><strong>Every event is the game's public view,</strong> with the action that changed it, and
 * the game's version as its id. A screen keeps the highest version it has seen, so a missed event
 * does not matter.
 */
@Component
public final class SubscriberRegistry {

  private static final Logger log = LoggerFactory.getLogger(SubscriberRegistry.class);

  /** By game, each open stream with the lane everything sent on it takes, in order. */
  private final Map<String, Map<SseEmitter, ExecutorService>> streams = new ConcurrentHashMap<>();

  private final GameStreamProperties settings;
  private final KumiteGameProperties properties;
  private final JsonMapper jsonMapper;
  private final ScheduledFuture<?> heartbeats;
  private volatile boolean closed;

  /**
   * Takes every change from {@code source}, and sends a heartbeat at the configured rate from then
   * on. The scheduler only queues each heartbeat on the lanes, so one thread is enough for it.
   */
  public SubscriberRegistry(
      GameChangeSource source,
      GameStreamProperties settings,
      KumiteGameProperties properties,
      JsonMapper jsonMapper,
      TaskScheduler scheduler) {
    this.settings = settings;
    this.properties = properties;
    this.jsonMapper = jsonMapper;
    source.subscribe(this::publish);
    heartbeats = scheduler.scheduleAtFixedRate(this::heartbeat, settings.heartbeat());
  }

  /**
   * Opens a stream of one game. The stream is registered before the game is read, so a change that
   * lands in between is sent too, and the screen keeps the higher version.
   *
   * <p>The game as it stands is sent first, unless {@code lastEventId} already names its version or
   * a later one: a browser that opens its stream again sends the id of the last event it had.
   *
   * @param lastEventId the {@code Last-Event-ID} the browser sent; one that is not a version is
   *     taken as none
   * @param current reads the game as it now stands; a game that does not exist fails here, and no
   *     stream is kept
   * @return a stream already ended once the application is closing, checked again after it is
   *     registered, so none is left open past {@link #closeAll()}. A browser opens it again against
   *     an instance still running
   */
  public SseEmitter subscribe(
      String gameId, @Nullable String lastEventId, Supplier<GameChange> current) {
    SseEmitter emitter = new SseEmitter(settings.timeout().toMillis());
    ExecutorService lane =
        Executors.newSingleThreadExecutor(
            Thread.ofVirtual().name("game-stream-" + gameId).factory());
    emitter.onCompletion(() -> remove(gameId, emitter, lane));
    emitter.onError(failure -> remove(gameId, emitter, lane));
    emitter.onTimeout(emitter::complete);
    if (!closed) {
      streams.compute(
          gameId,
          (id, open) -> {
            Map<SseEmitter, ExecutorService> all = open == null ? new ConcurrentHashMap<>() : open;
            all.put(emitter, lane);
            return all;
          });
    }
    if (closed) {
      remove(gameId, emitter, lane);
      emitter.complete();
      return emitter;
    }
    try {
      GameChange now = current.get();
      Long seen = versionOf(lastEventId);
      if (seen == null || now.game().version() > seen) {
        String payload = payload(now);
        queue(
            gameId, lane, () -> send(gameId, emitter, lane, event(now.game().version(), payload)));
      }
    } catch (RuntimeException failure) {
      remove(gameId, emitter, lane);
      throw failure;
    }
    return emitter;
  }

  /**
   * Queues a change on every open stream of its game, and returns. Never throws: the change has
   * already been saved, and its writer is owed its answer.
   */
  void publish(GameChange change) {
    String gameId = change.game().game().id();
    Map<SseEmitter, ExecutorService> open = streams.get(gameId);
    if (open == null) {
      return;
    }
    long version = change.game().version();
    Supplier<String> payload = SingletonSupplier.of(() -> payload(change));
    open.forEach((emitter, lane) ->
        queue(gameId, lane, () -> send(gameId, emitter, lane, event(version, payload.get()))));
  }

  /** A comment on every open stream, which also finds a stream whose screen has gone. */
  void heartbeat() {
    streams.forEach((gameId, open) ->
        open.forEach((emitter, lane) ->
            queue(
                gameId, lane, () -> send(gameId, emitter, lane, SseEmitter.event().comment("")))));
  }

  /**
   * Ends every open stream as the application closes, before the web server stops: a graceful
   * shutdown would otherwise wait its whole timeout on streams that never end by themselves. Each
   * end is queued on its stream's lane, so a lane blocked on a screen that stopped reading never
   * holds up this thread.
   */
  @EventListener(ContextClosedEvent.class)
  void closeAll() {
    closed = true;
    heartbeats.cancel(false);
    streams.forEach((gameId, open) ->
        open.forEach((emitter, lane) -> {
          queue(gameId, lane, emitter::complete);
          lane.shutdown();
        }));
    streams.clear();
  }

  private String payload(GameChange change) {
    return jsonMapper
        .writerWithView(GameViews.Public.class)
        .writeValueAsString(KumiteGameMapper.toResponse(change, properties.sideColours()));
  }

  private static SseEmitter.SseEventBuilder event(long version, String payload) {
    return SseEmitter.event().id(Long.toString(version)).data(payload, MediaType.APPLICATION_JSON);
  }

  /** A stream that cannot be written to has gone: it is dropped, and the container ends it. */
  private void send(
      String gameId, SseEmitter emitter, ExecutorService lane, SseEmitter.SseEventBuilder event) {
    try {
      emitter.send(event);
    } catch (IOException | IllegalStateException gone) {
      log.debug("A stream of game {} is gone: {}", gameId, gone.getMessage());
      remove(gameId, emitter, lane);
    }
  }

  /** Queues work on a stream's lane. A failure in it is logged, and never reaches the caller. */
  private static void queue(String gameId, ExecutorService lane, Runnable work) {
    try {
      lane.execute(() -> {
        try {
          work.run();
        } catch (RuntimeException failure) {
          log.warn("Nothing was sent on a stream of game {}", gameId, failure);
        }
      });
    } catch (RejectedExecutionException ended) {
      log.debug("A stream of game {} has ended: nothing more is sent on it", gameId);
    }
  }

  private void remove(String gameId, SseEmitter emitter, ExecutorService lane) {
    streams.computeIfPresent(
        gameId,
        (id, open) -> {
          open.remove(emitter);
          return open.isEmpty() ? null : open;
        });
    lane.shutdownNow();
  }

  private static @Nullable Long versionOf(@Nullable String lastEventId) {
    if (lastEventId == null) {
      return null;
    }
    try {
      return Long.parseLong(lastEventId.strip());
    } catch (NumberFormatException unreadable) {
      return null;
    }
  }
}
