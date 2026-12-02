package com.management.kumitegame.web;

import com.management.kumitegame.service.GameChange;
import java.util.function.Consumer;

/**
 * Where the changes a game's stream sends come from. {@link SubscriberRegistry} takes every change
 * through this port, so another source, such as a MongoDB change stream when the application is
 * hosted on more than one instance, replaces {@link PublishedGameChanges} without touching the
 * registry or the controller.
 */
public interface GameChangeSource {

  /** Hands every change committed from now on to {@code consumer}, on the thread that has it. */
  void subscribe(Consumer<GameChange> consumer);
}
