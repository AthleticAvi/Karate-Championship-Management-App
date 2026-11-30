package com.management.referee.web;

import com.management.referee.domain.RefereeChangedException;
import com.management.web.ConflictProblem;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * The referee's own conflict: a rename that lost to another write. 409, with the referee as it now
 * stands.
 *
 * <p>Scoped to the referee's controller and ordered first, so it answers before the global handler,
 * which answers every other failure: see {@code [errors]} in {@code
 * src/main/java/com/management/web/README.md}.
 */
@RestControllerAdvice(basePackageClasses = RefereeController.class)
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RefereeExceptionHandler {

  @ExceptionHandler(RefereeChangedException.class)
  public ProblemDetail handleRefereeChanged(RefereeChangedException ex) {
    return ConflictProblem.withCurrent(ex, ex.noun(), RefereeMapper.toResponse(ex.current()));
  }
}
