package com.management.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotNull;
import java.time.Duration;
import org.hibernate.validator.constraints.time.DurationMin;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * How long a screen's stream of a game stays open, and how often a silent one is sent a heartbeat,
 * bound from {@code game-stream.*} and validated at startup.
 *
 * @param timeout how long one stream stays open before the server ends it. A browser opens it again
 *     by itself, and gets the game only if it changed meanwhile
 * @param heartbeat how often each open stream is sent a comment, so a proxy that ends a silent
 *     connection keeps it, and a stream whose screen has gone is found and closed
 */
@Validated
@ConfigurationProperties("game-stream")
public record GameStreamProperties(
    @NotNull @DurationMin(millis = 1) Duration timeout,
    @NotNull @DurationMin(millis = 1) Duration heartbeat) {

  @AssertTrue(message = "the heartbeat must come before the stream times out")
  public boolean isHeartbeatWithinTimeout() {
    return timeout == null || heartbeat == null || heartbeat.compareTo(timeout) < 0;
  }
}
