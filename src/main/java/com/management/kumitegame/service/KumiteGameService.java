package com.management.kumitegame.service;

import com.management.athlete.domain.Athlete;
import com.management.athlete.service.AthleteService;
import com.management.config.KumiteGameProperties;
import com.management.kumitegame.data.KumiteGameDocument;
import com.management.kumitegame.data.KumiteGameDocumentMapper;
import com.management.kumitegame.data.KumiteGameRepository;
import com.management.kumitegame.domain.ActingRole;
import com.management.kumitegame.domain.Assignment;
import com.management.kumitegame.domain.AssignmentKind;
import com.management.kumitegame.domain.ClockActionKind;
import com.management.kumitegame.domain.GameNotFoundException;
import com.management.kumitegame.domain.GameState;
import com.management.kumitegame.domain.GameStatus;
import com.management.kumitegame.domain.GameWarning;
import com.management.kumitegame.domain.InvalidGameRequestException;
import com.management.kumitegame.domain.KumiteGame;
import com.management.kumitegame.domain.NewAmendment;
import com.management.kumitegame.domain.NewAssignment;
import com.management.kumitegame.domain.NewClockAction;
import com.management.kumitegame.domain.NewEnding;
import com.management.kumitegame.domain.NewGame;
import com.management.kumitegame.domain.NewPenalty;
import com.management.kumitegame.domain.NewResult;
import com.management.kumitegame.domain.NewScore;
import com.management.kumitegame.domain.NewSenshuRecord;
import com.management.kumitegame.domain.NewSettings;
import com.management.kumitegame.domain.NewStatusChange;
import com.management.kumitegame.domain.PanelMember;
import com.management.kumitegame.domain.Recorded;
import com.management.kumitegame.domain.ResultRules;
import com.management.kumitegame.domain.Side;
import com.management.referee.domain.Referee;
import com.management.referee.service.RefereeService;
import com.management.service.Versioned;
import java.time.Clock;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;

/**
 * The game aggregate: create, read, and every action recorded on a game, each one write to one
 * document.
 *
 * <p>Athletes and referees are read, never written: a game holds their ids, and their names are
 * looked up when the game is read. An athlete or referee a game is given must exist, and is read
 * before anything is written.
 *
 * <p><strong>Appends retry, absolute actions do not.</strong> A score, penalty, clock action,
 * SENSHU record, assignment or amendment goes through {@link KumiteGameWriter#append}. Setting the
 * time, recording a result, changing the settings, approving, reopening or voiding, and ending a
 * game, which records a result and approves it, set a value, so each is made against the version
 * the caller read: a stale one, or a race lost inside the request, answers 409 with the game as it
 * now stands. See {@code [version-writes]} in {@code
 * context/workflow/design/concurrency-consistency.md}.
 *
 * <p><strong>Every write that lands is published</strong> as a {@link GameChange}, after the save
 * and never from inside an attempt, so an append retried after a lost race publishes once. A retry
 * already on record, and an action refused or answered 409, write nothing and publish nothing. The
 * listeners run on the calling thread, so one must hand any slow work to another.
 */
@Service
public class KumiteGameService {

  private static final Logger log = LoggerFactory.getLogger(KumiteGameService.class);

  /**
   * Who records what the application does on its own, as {@code recordedBy}. Outside the pattern a
   * username must match, so no account can ever be named the same.
   */
  public static final String SYSTEM = "(system)";

  /** Newest first, then by id, so games created in one instant keep their place between pages. */
  private static final Sort NEWEST_FIRST =
      Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"));

  private final KumiteGameRepository kumiteGameRepository;
  private final KumiteGameWriter writer;
  private final AthleteService athleteService;
  private final RefereeService refereeService;
  private final KumiteGameProperties properties;
  private final ResultRules rules;
  private final ApplicationEventPublisher events;
  private final Clock clock;

  public KumiteGameService(
      KumiteGameRepository kumiteGameRepository,
      KumiteGameWriter writer,
      AthleteService athleteService,
      RefereeService refereeService,
      KumiteGameProperties properties,
      ResultRules rules,
      ApplicationEventPublisher events,
      Clock clock) {
    this.kumiteGameRepository = kumiteGameRepository;
    this.writer = writer;
    this.athleteService = athleteService;
    this.refereeService = refereeService;
    this.properties = properties;
    this.rules = rules;
    this.events = events;
    this.clock = clock;
  }

  /**
   * Creates a game with a copy of the configured settings. Everything that can fail does so before
   * the one insert. The game checks what it was sent first, such as the size of the panel, so a
   * request it refuses costs no read; then the athletes and referees are read, once: the answer
   * names them as that read found them.
   *
   * <p>Not retried by id: a retried create makes a second game. The id and the ids of the first
   * entries are given here.
   */
  public Recording create(NewGame newGame, String recordedBy) {
    KumiteGame game =
        KumiteGame.create(
            UUID.randomUUID().toString(),
            newGame,
            properties.rules().snapshot(),
            () -> UUID.randomUUID().toString(),
            recordedBy,
            clock.instant(),
            rules);
    Map<String, Athlete> athletes =
        requireAthletes(List.of(newGame.akaAthleteId(), newGame.aoAthleteId()));
    Map<String, Referee> referees =
        requireReferees(newGame.panel().stream().map(PanelMember::refereeId).toList());
    KumiteGameDocument inserted =
        kumiteGameRepository.insert(KumiteGameDocumentMapper.toNewDocument(game));
    GameRead read =
        read(
            KumiteGameDocumentMapper.toDomain(inserted, rules),
            inserted.getVersion(),
            athletes,
            referees);
    published(read, true);
    return new Recording(read, read.state().warnings().stream().map(GameWarning::code).toList());
  }

  public GameRead get(String gameId) {
    KumiteGameDocument stored = stored(gameId);
    return read(KumiteGameDocumentMapper.toDomain(stored, rules), stored.getVersion());
  }

  /**
   * The game as it now stands, in the shape a change is published in: its last action is the entry
   * recorded last, whichever action came after it.
   */
  public GameChange current(String gameId) {
    GameRead read = get(gameId);
    return new GameChange(read, read.game().lastEntry().orElse(null));
  }

  /**
   * What the game's read is made from, with the version of every stored record it shows, so a
   * reader can tell whether anything it shows has changed. Each version is read with what it
   * describes: the game's with the game, an athlete's or a referee's with its name. Taken at one
   * instant, with whether the running clock has passed zero then, which no version shows. The
   * entries are replayed for that alone: no result rule is asked and no read is built. See {@link
   * #read(VersionedGameRead)}.
   */
  public VersionedGameRead getVersioned(String gameId) {
    KumiteGameDocument stored = stored(gameId);
    KumiteGame game = KumiteGameDocumentMapper.toDomain(stored, rules);
    Map<String, Versioned<Athlete>> athletes = athleteService.findAllVersioned(athleteIds(game));
    Map<String, Versioned<Referee>> referees = refereeService.findAllVersioned(refereeIds(game));
    Instant now = clock.instant();
    return new VersionedGameRead(
        stored.getVersion(),
        game,
        Versioned.values(athletes),
        Versioned.versions(athletes),
        Versioned.values(referees),
        Versioned.versions(referees),
        now,
        game.isPastZero(now));
  }

  /**
   * A page of games, newest first: those in one of {@code statuses}, or in any status when it is
   * empty, and with {@code athleteId} on a side now, when it is given. The caller picks the page
   * and its size, never the order. Every game on it is folded at one instant, so a game whose
   * running clock passed zero is TIME_UP for the filter as for its read.
   *
   * <p>The status and the athlete on each side are folded from the entries, never stored, so no
   * query can filter by them. Every game that may match is read and folded, then the page is cut:
   * at one championship's load, tens to hundreds of small documents, that is enough. The athletes
   * and referees the page names are read once for the whole page.
   */
  public Page<GameRead> list(
      Set<GameStatus> statuses, @Nullable String athleteId, Pageable pageable) {
    List<KumiteGameDocument> stored =
        athleteId == null
            ? kumiteGameRepository.findAll(NEWEST_FIRST)
            : kumiteGameRepository.findByAssignmentsAthleteId(athleteId, NEWEST_FIRST);
    Instant now = clock.instant();
    List<Folded> matching =
        stored.stream()
            .flatMap(document ->
                readable(document).stream()
                    .map(game -> new Folded(game, document.getVersion(), game.state(now))))
            .filter(folded -> matches(folded.state(), statuses, athleteId))
            .toList();
    List<Folded> page =
        matching.stream().skip(pageable.getOffset()).limit(pageable.getPageSize()).toList();
    Map<String, Athlete> athletes =
        athleteService.findAll(idsOf(page, KumiteGameService::athleteIds));
    Map<String, Referee> referees =
        refereeService.findAll(idsOf(page, KumiteGameService::refereeIds));
    return new PageImpl<>(
        page.stream()
            .map(folded ->
                new GameRead(
                    folded.game(),
                    folded.version(),
                    folded.state(),
                    named(athletes, athleteIds(folded.game())),
                    named(referees, refereeIds(folded.game())),
                    now))
            .toList(),
        PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), NEWEST_FIRST),
        matching.size());
  }

  /**
   * Absolute. A change has no entry id, so one sent again after it landed answers 409. It records
   * no entry, so it is published with no last action.
   */
  public Recording changeSettings(String gameId, NewSettings settings, long expectedVersion) {
    return absolute(
        gameId, expectedVersion, false, game -> game.changeSettings(settings, clock.instant()));
  }

  public Recording recordScore(String gameId, NewScore score, String recordedBy) {
    return append(gameId, game -> game.recordScore(score, recordedBy, clock.instant()));
  }

  public Recording recordPenalty(String gameId, NewPenalty penalty, String recordedBy) {
    return append(gameId, game -> game.recordPenalty(penalty, recordedBy, clock.instant()));
  }

  /**
   * SET_TIME sets a value, so it is absolute and needs the version the caller read. Every other
   * clock action is appended and carries none: one sent is refused, so no caller believes an append
   * was checked against it.
   */
  public Recording recordClockAction(
      String gameId, NewClockAction action, @Nullable Long expectedVersion, String recordedBy) {
    Function<KumiteGame, Recorded> record =
        game -> game.recordClockAction(action, recordedBy, clock.instant());
    if (action.action() != ClockActionKind.SET_TIME) {
      if (expectedVersion != null) {
        throw new InvalidGameRequestException(
            "Only SET_TIME takes expectedVersion: " + action.action() + " is appended.");
      }
      return append(gameId, record);
    }
    if (expectedVersion == null) {
      throw new InvalidGameRequestException(
          "SET_TIME needs expectedVersion, the version of the game it was chosen against.");
    }
    return absolute(gameId, expectedVersion, true, record);
  }

  public Recording recordSenshu(String gameId, NewSenshuRecord record, String recordedBy) {
    return append(gameId, game -> game.recordSenshu(record, recordedBy, clock.instant()));
  }

  /**
   * The game checks the assignment first, as a create does, so a missing game answers 404 and an
   * assignment it refuses costs no read. Then the athlete or referee it names must exist, read
   * before anything is written. A retry already on record answers as the first did, unread. The
   * lookup is part of the action, so a lost race reads it again with the game.
   */
  public Recording recordAssignment(String gameId, NewAssignment assignment, String recordedBy) {
    return append(
        gameId,
        game -> {
          Recorded recorded = game.recordAssignment(assignment, recordedBy, clock.instant());
          if (!recorded.replayed()) {
            requireNamed(assignment);
          }
          return recorded;
        });
  }

  public Recording recordAmendment(String gameId, NewAmendment amendment, String recordedBy) {
    return append(gameId, game -> game.recordAmendment(amendment, recordedBy, clock.instant()));
  }

  public Recording recordResult(
      String gameId, NewResult result, long expectedVersion, String recordedBy) {
    return absolute(
        gameId,
        expectedVersion,
        true,
        game -> game.recordResult(result, recordedBy, clock.instant()));
  }

  /**
   * Approves, reopens or voids. Absolute: a move chosen against a status that has since changed is
   * not what the caller meant.
   *
   * @param role the role the signed-in account acts under, which some moves need
   */
  public Recording recordStatusChange(
      String gameId,
      NewStatusChange change,
      long expectedVersion,
      ActingRole role,
      String recordedBy) {
    return absolute(
        gameId,
        expectedVersion,
        true,
        game -> game.recordStatusChange(change, role, recordedBy, clock.instant()));
  }

  /**
   * Ends the game in one command: a TIME_UP while FIGHTING, the result, then APPROVE, in one write.
   * Absolute, like the result and the approval it holds: a step the game refuses, a stale version
   * and a race lost inside the request each write nothing. Published once, naming the APPROVE.
   *
   * @param role the role the signed-in account acts under, as the approval sent alone takes it
   */
  public Recording recordEnding(
      String gameId, NewEnding ending, long expectedVersion, ActingRole role, String recordedBy) {
    return absolute(
        gameId,
        expectedVersion,
        true,
        game -> game.recordEnding(ending, role, recordedBy, clock.instant()));
  }

  /**
   * Pauses each game's main clock left running when the application stopped, as {@link
   * KumiteGame#pauseClockLeftRunning} says, each in an append of its own, published as any write.
   * Every game is read, then read again by the writer: at one championship's load, tens to hundreds
   * of small documents, that is enough. A game that fails, such as one this build cannot read, is
   * logged and left as it is, so one game never stops the others. A document the datastore cannot
   * convert at all fails the read of every game, and so the whole sweep, which the caller logs.
   *
   * @param startedAt when the application started: a game acted on since then is live, and kept
   */
  public void pauseClocksLeftRunning(Instant startedAt) {
    for (KumiteGameDocument document : kumiteGameRepository.findAll()) {
      String gameId = document.getId();
      try {
        KumiteGameWriter.Applied applied =
            writer.append(gameId, game -> game.pauseClockLeftRunning(SYSTEM, startedAt));
        if (!applied.recorded().replayed()) {
          recording(applied, true);
          log.info(
              "Paused the main clock of game {}, left running when the application stopped",
              gameId);
        }
      } catch (RuntimeException failed) {
        log.warn("Game {} was not checked for a main clock left running", gameId, failed);
      }
    }
  }

  private Recording append(String gameId, Function<KumiteGame, Recorded> action) {
    return recording(writer.append(gameId, action), true);
  }

  /**
   * A stale version, or a race lost inside the request, answers the game as it now stands.
   *
   * @param recordsAnEntry whether the action records an entry, which a change then names
   */
  private Recording absolute(
      String gameId,
      long expectedVersion,
      boolean recordsAnEntry,
      Function<KumiteGame, Recorded> action) {
    KumiteGameWriter.Applied applied;
    try {
      applied = writer.applyAt(gameId, expectedVersion, action);
    } catch (OptimisticLockingFailureException lost) {
      throw new GameChangedException(get(gameId), lost);
    }
    return recording(applied, recordsAnEntry);
  }

  /** The answer, published first when the action wrote: a retry already on record wrote nothing. */
  private Recording recording(KumiteGameWriter.Applied applied, boolean recordsAnEntry) {
    GameRead read = read(applied.game(), applied.version());
    if (!applied.recorded().replayed()) {
      published(read, recordsAnEntry);
    }
    return new Recording(read, applied.recorded().raisedWarnings());
  }

  /** Publishes a write that landed, naming the entry recorded last when the action recorded one. */
  private void published(GameRead read, boolean recordsAnEntry) {
    events.publishEvent(
        new GameChange(read, recordsAnEntry ? read.game().lastEntry().orElse(null) : null));
  }

  private static boolean matches(
      GameState state, Set<GameStatus> statuses, @Nullable String athleteId) {
    return (statuses.isEmpty() || statuses.contains(state.status()))
        && (athleteId == null
            || athleteId.equals(state.side(Side.AKA).athleteId())
            || athleteId.equals(state.side(Side.AO).athleteId()));
  }

  /**
   * The stored game, or none when this build cannot read it, such as one stored by a newer build. A
   * list leaves it out and logs it, so one game never takes every list down: reading that game
   * alone still fails.
   */
  private Optional<KumiteGame> readable(KumiteGameDocument document) {
    try {
      return Optional.of(KumiteGameDocumentMapper.toDomain(document, rules));
    } catch (RuntimeException unreadable) {
      log.warn(
          "Game {} is left out of a list: this build cannot read it", document.getId(), unreadable);
      return Optional.empty();
    }
  }

  private static Set<String> idsOf(List<Folded> games, Function<KumiteGame, Set<String>> idsOfOne) {
    return games.stream()
        .flatMap(folded -> idsOfOne.apply(folded.game()).stream())
        .collect(Collectors.toSet());
  }

  /** A game with what its entries fold to, folded once for both the filter and the read. */
  private record Folded(KumiteGame game, long version, GameState state) {}

  /** Those of {@code byId} that one game names, so its read holds only its own. */
  private static <T> Map<String, T> named(Map<String, T> byId, Set<String> ids) {
    return byId.entrySet().stream()
        .filter(entry -> ids.contains(entry.getKey()))
        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
  }

  private KumiteGameDocument stored(String gameId) {
    return kumiteGameRepository
        .findById(gameId)
        .orElseThrow(() -> new GameNotFoundException("No game has the id " + gameId));
  }

  /**
   * The read as {@link #get} gives it, from what {@link #getVersioned} read: the history folded at
   * the instant the versions were taken. It reads nothing, so the read shows exactly the versions
   * it came with and the clock as the tag saw it, and a body built from it matches the tag built
   * from them.
   */
  public GameRead read(VersionedGameRead versioned) {
    return read(
        versioned.game(),
        versioned.gameVersion(),
        versioned.athletes(),
        versioned.referees(),
        versioned.readAt());
  }

  /** The game at that stored version, with the athletes and referees it names as they now stand. */
  private GameRead read(KumiteGame game, long version) {
    return read(
        game,
        version,
        athleteService.findAll(athleteIds(game)),
        refereeService.findAll(refereeIds(game)));
  }

  private GameRead read(
      KumiteGame game, long version, Map<String, Athlete> athletes, Map<String, Referee> referees) {
    return read(game, version, athletes, referees, clock.instant());
  }

  /** Folded at the instant it is served at, so the clock and the status agree with its time. */
  private static GameRead read(
      KumiteGame game,
      long version,
      Map<String, Athlete> athletes,
      Map<String, Referee> referees,
      Instant now) {
    return new GameRead(game, version, game.state(now), athletes, referees, now);
  }

  /** Every athlete the game names, a replaced one included, so every entry still finds its name. */
  private static Set<String> athleteIds(KumiteGame game) {
    return Set.copyOf(
        game.assignments().stream().map(Assignment::athleteId).filter(Objects::nonNull).toList());
  }

  /** Every referee the game names, a removed one included. */
  private static Set<String> refereeIds(KumiteGame game) {
    return Set.copyOf(
        game.assignments().stream().map(Assignment::refereeId).filter(Objects::nonNull).toList());
  }

  /** The athlete an athlete assignment puts on, or the referee a panel add adds, must exist. */
  private void requireNamed(NewAssignment assignment) {
    String athleteId = assignment.athleteId();
    String refereeId = assignment.refereeId();
    if (assignment.kind() == AssignmentKind.ATHLETE && athleteId != null) {
      requireAthletes(List.of(athleteId));
    }
    if (assignment.kind() == AssignmentKind.PANEL_ADD && refereeId != null) {
      requireReferees(List.of(refereeId));
    }
  }

  /** Every athlete named, by id. */
  private Map<String, Athlete> requireAthletes(Collection<String> athleteIds) {
    return requireAll(athleteIds, athleteService.findAll(athleteIds), "athlete");
  }

  /** Every referee named, by id. */
  private Map<String, Referee> requireReferees(Collection<String> refereeIds) {
    return requireAll(refereeIds, refereeService.findAll(refereeIds), "referee");
  }

  /** Refuses the first id that was not found, before anything is written, or answers them all. */
  private static <T> Map<String, T> requireAll(
      Collection<String> ids, Map<String, T> found, String noun) {
    ids.stream()
        .filter(id -> !found.containsKey(id))
        .findFirst()
        .ifPresent(missing -> {
          throw new InvalidGameRequestException("No " + noun + " has the id " + missing + ".");
        });
    return found;
  }
}
