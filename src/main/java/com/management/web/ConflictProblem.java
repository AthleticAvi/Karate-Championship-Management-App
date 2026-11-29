package com.management.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;

/**
 * The one shape of a write that lost to another: 409, with what it lost to in {@code current}.
 *
 * <p>A change sets values, so retrying it would overwrite what the caller never saw. The record as
 * it now stands goes back instead, in its feature's response shape, so the caller can decide
 * without a second read. Each feature's handler maps the record and calls this, so the form stays
 * the same everywhere while this package reads no feature's types.
 */
public final class ConflictProblem {

  private static final Logger log = LoggerFactory.getLogger(ConflictProblem.class);

  private ConflictProblem() {
    throw new IllegalStateException("Utility class cannot be instantiated");
  }

  /**
   * The 409, its detail naming what changed.
   *
   * @param noun what changed, in lower case, such as {@code game}
   * @param current the record as it now stands, in its response shape
   */
  public static ProblemDetail withCurrent(Exception ex, String noun, Object current) {
    log.debug("Concurrent update (409): {}", ex.getMessage());
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.CONFLICT,
            "Someone else changed this "
                + noun
                + " at the same moment. It is returned as it now stands.");
    problem.setTitle("Concurrent update");
    problem.setProperty("current", current);
    return problem;
  }
}
