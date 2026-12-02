package com.management.kumitegame.service;

import com.management.kumitegame.domain.Entry;
import org.jspecify.annotations.Nullable;

/**
 * A game as a committed change leaves it, and the action that changed it, so a screen can play the
 * action once without comparing two games.
 *
 * <p>Published as an application event after each write that landed. A retry already on record
 * landed nothing, and publishes nothing.
 *
 * @param game the game as read after the write, at the stored version it now stands at
 * @param lastAction the entry recorded last, by its order; empty for a settings change, which
 *     records no entry and animates nothing
 */
public record GameChange(GameRead game, @Nullable Entry lastAction) {}
