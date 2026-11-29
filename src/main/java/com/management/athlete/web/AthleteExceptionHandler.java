package com.management.athlete.web;

import com.management.athlete.domain.AthleteChangedException;
import com.management.web.ConflictProblem;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * The athlete's own conflict: an update that lost to another write. 409, with the athlete as it now
 * stands.
 *
 * <p>Scoped to the athlete's controller and ordered first, so it answers before the global handler,
 * which answers every other failure: see {@code [errors]} in {@code
 * src/main/java/com/management/web/README.md}.
 */
@RestControllerAdvice(basePackageClasses = AthleteController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class AthleteExceptionHandler {

  @ExceptionHandler(AthleteChangedException.class)
  public ProblemDetail handleAthleteChanged(AthleteChangedException ex) {
    return ConflictProblem.withCurrent(ex, ex.noun(), AthleteMapper.toResponse(ex.current()));
  }
}
