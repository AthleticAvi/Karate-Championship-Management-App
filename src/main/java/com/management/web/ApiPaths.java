package com.management.web;

/**
 * The path of each resource and each sub-path under one: each controller maps its own from here,
 * and the role table names them from here, so the shared web package never reads a feature's.
 */
public final class ApiPaths {

  public static final String GAMES = "/kumite-games";

  /** The scorekeeper's view of one game, under the game's own path, which is the public view. */
  public static final String FULL_VIEW = "/full-view";

  /** The stream of one game's changes, as Server-Sent Events, under the game's own path. */
  public static final String CHANGES = "/changes";

  /** What a Scorekeeper does to one game, each under the game's own path. */
  public static final String SETTINGS = "/settings";

  public static final String SCORES = "/scores";

  public static final String PENALTIES = "/penalties";

  public static final String CLOCK_ACTIONS = "/clock-actions";

  public static final String SENSHU_RECORDS = "/senshu-records";

  public static final String ASSIGNMENTS = "/assignments";

  public static final String AMENDMENTS = "/amendments";

  public static final String RESULTS = "/results";

  public static final String STATUS_CHANGES = "/status-changes";

  /** A TIME_UP, the result and its approval, recorded in one write. */
  public static final String ENDINGS = "/endings";

  public static final String ATHLETES = "/athletes";

  public static final String REFEREES = "/referees";

  public static final String ACCOUNTS = "/accounts";

  /**
   * The account making the call. Outside {@link #ACCOUNTS}, because a username may be any word, so
   * no path under it is free of one.
   */
  public static final String ME = "/me";

  private ApiPaths() {
    throw new IllegalStateException("Utility class cannot be instantiated");
  }
}
