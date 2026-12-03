package com.management.web;

import java.util.List;
import org.springframework.http.HttpMethod;

/**
 * Who may call each endpoint: the one statement of the role table.
 *
 * <p>The filter chain builds its rules from this, and the API description reads it for the failures
 * and the scheme each operation states, so the two cannot disagree. It lives here because the
 * description may only sit in this package, and the {@code security} package already depends on
 * this one. It names each path from {@link ApiPaths}, as each controller maps it, so this package
 * reads no feature's. Anything not listed is refused, whoever asks.
 */
public final class ApiAccess {

  /** {@link #SCOREKEEPER} also admits an Admin. */
  public enum Level {
    PUBLIC,
    SCOREKEEPER,
    ADMIN
  }

  /** One endpoint. The path is the mapped pattern, as the description also names it. */
  public record Rule(HttpMethod method, String path, Level level) {}

  private static final String GAMES = ApiVersionConfiguration.PREFIX + ApiPaths.GAMES;
  private static final String ONE_GAME = GAMES + "/{gameId}";
  private static final String ATHLETES = ApiVersionConfiguration.PREFIX + ApiPaths.ATHLETES;
  private static final String ONE_ATHLETE = ATHLETES + "/{athleteId}";
  private static final String REFEREES = ApiVersionConfiguration.PREFIX + ApiPaths.REFEREES;
  private static final String ONE_REFEREE = REFEREES + "/{refereeId}";
  private static final String ACCOUNTS = ApiVersionConfiguration.PREFIX + ApiPaths.ACCOUNTS;
  private static final String ME = ApiVersionConfiguration.PREFIX + ApiPaths.ME;

  /**
   * Anyone may list and read athletes, referees and games, a game as its public view, and follow a
   * game's changes, each the public view: a browser's stream cannot send credentials. A game's full
   * view, with who recorded what and the warnings, is a Scorekeeper's or an Admin's. Athletes
   * follow the referee levels. A status change admits both, because which role a move needs depends
   * on the game's status: the game refuses an Admin's move from a Scorekeeper. An ending admits
   * both, as the result and the approval it records do. Any account may ask who it is, which is how
   * a client checks credentials.
   */
  public static final List<Rule> RULES =
      List.of(
          new Rule(HttpMethod.GET, ATHLETES, Level.PUBLIC),
          new Rule(HttpMethod.GET, ONE_ATHLETE, Level.PUBLIC),
          new Rule(HttpMethod.GET, REFEREES, Level.PUBLIC),
          new Rule(HttpMethod.GET, ONE_REFEREE, Level.PUBLIC),
          new Rule(HttpMethod.GET, GAMES, Level.PUBLIC),
          new Rule(HttpMethod.GET, ONE_GAME, Level.PUBLIC),
          new Rule(HttpMethod.GET, ONE_GAME + ApiPaths.CHANGES, Level.PUBLIC),
          new Rule(HttpMethod.POST, GAMES, Level.SCOREKEEPER),
          new Rule(HttpMethod.GET, ONE_GAME + ApiPaths.FULL_VIEW, Level.SCOREKEEPER),
          new Rule(HttpMethod.PUT, ONE_GAME + ApiPaths.SETTINGS, Level.SCOREKEEPER),
          new Rule(HttpMethod.POST, ONE_GAME + ApiPaths.SCORES, Level.SCOREKEEPER),
          new Rule(HttpMethod.POST, ONE_GAME + ApiPaths.PENALTIES, Level.SCOREKEEPER),
          new Rule(HttpMethod.POST, ONE_GAME + ApiPaths.CLOCK_ACTIONS, Level.SCOREKEEPER),
          new Rule(HttpMethod.POST, ONE_GAME + ApiPaths.SENSHU_RECORDS, Level.SCOREKEEPER),
          new Rule(HttpMethod.POST, ONE_GAME + ApiPaths.ASSIGNMENTS, Level.SCOREKEEPER),
          new Rule(HttpMethod.POST, ONE_GAME + ApiPaths.AMENDMENTS, Level.SCOREKEEPER),
          new Rule(HttpMethod.POST, ONE_GAME + ApiPaths.RESULTS, Level.SCOREKEEPER),
          new Rule(HttpMethod.POST, ONE_GAME + ApiPaths.STATUS_CHANGES, Level.SCOREKEEPER),
          new Rule(HttpMethod.POST, ONE_GAME + ApiPaths.ENDINGS, Level.SCOREKEEPER),
          new Rule(HttpMethod.GET, ME, Level.SCOREKEEPER),
          new Rule(HttpMethod.POST, ATHLETES, Level.ADMIN),
          new Rule(HttpMethod.PUT, ONE_ATHLETE, Level.ADMIN),
          new Rule(HttpMethod.DELETE, ONE_ATHLETE, Level.ADMIN),
          new Rule(HttpMethod.POST, REFEREES, Level.ADMIN),
          new Rule(HttpMethod.PUT, ONE_REFEREE, Level.ADMIN),
          new Rule(HttpMethod.DELETE, ONE_REFEREE, Level.ADMIN),
          new Rule(HttpMethod.POST, ACCOUNTS, Level.ADMIN),
          new Rule(HttpMethod.DELETE, ACCOUNTS + "/{username}", Level.ADMIN));

  private ApiAccess() {
    throw new IllegalStateException("Utility class cannot be instantiated");
  }

  static Level levelOf(String method, String path) {
    return RULES.stream()
        .filter(rule -> rule.method().name().equals(method) && rule.path().equals(path))
        .findFirst()
        .map(Rule::level)
        .orElseThrow(() -> new IllegalStateException("No access rule for " + method + " " + path));
  }
}
