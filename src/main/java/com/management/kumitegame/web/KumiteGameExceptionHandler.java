package com.management.kumitegame.web;

import com.management.config.KumiteGameProperties;
import com.management.kumitegame.service.GameChangedException;
import com.management.web.ConflictProblem;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * The game's own conflict: an absolute action on a game that has changed since the version the
 * caller sent, or that lost to another write inside the request. 409, with the game as it now
 * stands.
 *
 * <p>Scoped to the game's controller and ordered first, so it answers before the global handler,
 * which answers every other failure: see {@code [errors]} in {@code
 * src/main/java/com/management/web/README.md}.
 */
@RestControllerAdvice(basePackageClasses = KumiteGameController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class KumiteGameExceptionHandler {

  private final KumiteGameProperties properties;

  /** The side colours, so a game sent back in {@code current} reads as every other answer does. */
  public KumiteGameExceptionHandler(KumiteGameProperties properties) {
    this.properties = properties;
  }

  /**
   * Setting the time, recording a result, changing the settings or a status change sets a value, so
   * applying it anyway would overwrite what the caller never saw.
   */
  @ExceptionHandler(GameChangedException.class)
  public ProblemDetail handleGameChanged(GameChangedException ex) {
    return ConflictProblem.withCurrent(
        ex, "game", KumiteGameMapper.toResponse(ex.current(), properties.sideColours()));
  }
}
