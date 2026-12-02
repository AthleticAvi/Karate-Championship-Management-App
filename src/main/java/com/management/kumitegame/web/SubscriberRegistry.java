package com.management.kumitegame.web;

import com.management.config.GameStreamProperties;
import com.management.config.KumiteGameProperties;
import com.management.kumitegame.service.GameChange;
import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.task.SimpleAsyncTaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.MediaType;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.stereotype.Component;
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
 * <p><strong>Nothing is sent on the thread that hands a change over,</strong> which is the
 * scorekeeper's request: a change is mapped and written out once on a virtual thread, and each
 * stream is sent it on a virtual thread of its own. A send to a screen that stopped reading blocks
 * only its own thread, until the container's write timeout fails it, so a stalled screen delays
 * neither the write's answer nor another screen, however many stall.
 *
 * <p><strong>Every event is the game's public view,</strong> with the action that changed it, and
 * the game's version as its id. A screen keeps the highest version it has seen, so order and a
 * missed event do not matter.
 */
@Component
public final class SubscriberRegistry {

  private static final Logger log = LoggerFactory.getLogger(SubscriberRegistry.class);

  private final Map<String, Set<SseEmitter>> streams = new ConcurrentHashMap<>();
  private final GameStreamProperties settings;
  private final KumiteGameProperties properties;
  private final JsonMapper jsonMapper;
  private final SimpleAsyncTaskExecutor sender = new SimpleAsyncTaskExecutor("game-stream-");
  private final ScheduledFuture<?> heartbeats;
  private volatile boolean closed;

  /**
   * Takes every change from {@code source}, and sends a heartbeat at the configured rate from then
   * on. The scheduler only hands each heartbeat to the senders, so one thread is enough for it.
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
    sender.setVirtualThreads(true);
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
    SseEmitter stream = new SseEmitter(settings.timeout().toMillis());
    stream.onCompletion(() -> remove(gameId, stream));
    stream.onError(failure -> remove(gameId, stream));
    stream.onTimeout(stream::complete);
    if (closed) {
      stream.complete();
      return stream;
    }
    streams.compute(
        gameId,
        (id, open) -> {
          Set<SseEmitter> all = open == null ? ConcurrentHashMap.newKeySet() : open;
          all.add(stream);
          return all;
        });
    if (closed) {
      remove(gameId, stream);
      stream.complete();
      return stream;
    }
    try {
      GameChange now = current.get();
      Long seen = versionOf(lastEventId);
      if (seen == null || now.game().version() > seen) {
        send(gameId, stream, event(now.game().version(), payload(now)));
      }
    } catch (RuntimeException failure) {
      remove(gameId, stream);
      throw failure;
    }
    return stream;
  }

  /**
   * Sends a change to every open stream of its game, off the calling thread. Never throws: the
   * change has already been saved, and its writer is owed its answer.
   */
  void publish(GameChange change) {
    String gameId = change.game().game().id();
    if (!streams.containsKey(gameId)) {
      return;
    }
    run(() -> {
      String payload = payload(change);
      long version = change.game().version();
      streams
          .getOrDefault(gameId, Set.of())
          .forEach(stream -> run(() -> send(gameId, stream, event(version, payload))));
    });
  }

  /** A comment on every open stream, which also finds a stream whose screen has gone. */
  void heartbeat() {
    streams.forEach((gameId, open) ->
        open.forEach(stream -> run(() -> send(gameId, stream, SseEmitter.event().comment("")))));
  }

  /**
   * Ends every open stream as the application closes, before the web server stops: a graceful
   * shutdown would otherwise wait its whole timeout on streams that never end by themselves.
   */
  @EventListener(ContextClosedEvent.class)
  void closeAll() {
    closed = true;
    heartbeats.cancel(false);
    sender.close();
    streams.values().forEach(open -> open.forEach(SseEmitter::complete));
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
  private void send(String gameId, SseEmitter stream, SseEmitter.SseEventBuilder event) {
    try {
      stream.send(event);
    } catch (IOException | IllegalStateException gone) {
      log.debug("A stream of game {} is gone: {}", gameId, gone.getMessage());
      remove(gameId, stream);
    }
  }

  private void run(Runnable task) {
    try {
      sender.execute(task);
    } catch (TaskRejectedException rejected) {
      log.debug("Nothing more is sent: the application is closing", rejected);
    }
  }

  private void remove(String gameId, SseEmitter stream) {
    streams.computeIfPresent(
        gameId,
        (id, open) -> {
          open.remove(stream);
          return open.isEmpty() ? null : open;
        });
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
