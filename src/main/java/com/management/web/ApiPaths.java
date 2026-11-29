package com.management.web;

/**
 * The path of each resource, under the version prefix: each controller maps its own from here, and
 * the role table names them from here, so the shared web package never reads a feature's.
 */
public final class ApiPaths {

  public static final String GAMES = "/kumite-games";

  /** The scorekeeper's view of one game, under the game's own path, which is the public view. */
  public static final String FULL_VIEW = "/full-view";

  public static final String ATHLETES = "/athletes";

  public static final String REFEREES = "/referees";

  public static final String ACCOUNTS = "/accounts";

  private ApiPaths() {
    throw new IllegalStateException("Utility class cannot be instantiated");
  }
}
