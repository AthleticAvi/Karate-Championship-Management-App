package com.management.kumitegame.web;

import com.management.kumitegame.service.GameChange;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * The changes this instance's own writes publish, as application events: the one source while the
 * application runs as one instance. A change made by another instance never reaches it.
 *
 * <p>An event arrives on the writer's thread, after the save, so a consumer hands anything slow to
 * another thread. A consumer that fails is logged and never reaches the writer: the change is
 * already saved, and a failure would answer the write as failed, and a retry would replay it.
 */
@Component
class PublishedGameChanges implements GameChangeSource {

  private static final Logger log = LoggerFactory.getLogger(PublishedGameChanges.class);

  private final List<Consumer<GameChange>> consumers = new CopyOnWriteArrayList<>();

  @Override
  public void subscribe(Consumer<GameChange> consumer) {
    consumers.add(consumer);
  }

  @EventListener
  void on(GameChange change) {
    for (Consumer<GameChange> consumer : consumers) {
      try {
        consumer.accept(change);
      } catch (RuntimeException failure) {
        log.warn("A change to game {} was not passed on", change.game().game().id(), failure);
      }
    }
  }
}
