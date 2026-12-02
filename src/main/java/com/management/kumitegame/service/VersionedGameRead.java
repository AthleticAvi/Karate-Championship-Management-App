package com.management.kumitegame.service;

import com.management.athlete.domain.Athlete;
import com.management.kumitegame.domain.KumiteGame;
import com.management.referee.domain.Referee;
import java.time.Instant;
import java.util.Map;

/**
 * What a game's read was made from, as read and not yet folded: the game at its stored version, and
 * each athlete and referee it names that still exists, with the version each was read at. Each
 * version comes from the same read as what it describes, and the clock is checked at the instant
 * they were taken, so a tag built from them changes whenever the read could.
 *
 * <p>Plain data. {@link KumiteGameService#read(VersionedGameRead)} folds it into the read, so a
 * caller that only needs the versions, such as one answering 304, never builds the read.
 *
 * <p>The athlete and referee versions stay out of their aggregate types: see {@code [pattern]} in
 * {@code src/main/java/com/management/referee/README.md}.
 *
 * @param game the game as stored, its history not folded
 * @param athleteVersions by athlete id, the same ids as {@code athletes}, because the service
 *     builds both from one read; one deleted in the accepted race is absent from both
 * @param refereeVersions by referee id, the same ids as {@code referees}
 * @param readAt the server's time when the versions were taken: the read is folded at it
 * @param pastZero whether the game's running clock had passed zero at {@code readAt}, so it reads
 *     as time up though no entry says so. No version changes then, so a tag needs it
 */
public record VersionedGameRead(
    long gameVersion,
    KumiteGame game,
    Map<String, Athlete> athletes,
    Map<String, Long> athleteVersions,
    Map<String, Referee> referees,
    Map<String, Long> refereeVersions,
    Instant readAt,
    boolean pastZero) {

  public VersionedGameRead {
    athletes = Map.copyOf(athletes);
    athleteVersions = Map.copyOf(athleteVersions);
    referees = Map.copyOf(referees);
    refereeVersions = Map.copyOf(refereeVersions);
  }
}
