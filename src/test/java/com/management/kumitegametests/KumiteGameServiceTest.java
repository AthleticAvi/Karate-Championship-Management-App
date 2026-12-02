package com.management.kumitegametests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.BDDMockito.willReturn;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.management.athlete.domain.Athlete;
import com.management.athlete.service.AthleteService;
import com.management.config.KumiteGameProperties;
import com.management.kumitegame.data.KumiteGameDocument;
import com.management.kumitegame.data.KumiteGameDocumentMapper;
import com.management.kumitegame.data.KumiteGameRepository;
import com.management.kumitegame.domain.ActingRole;
import com.management.kumitegame.domain.ActionRefusedException;
import com.management.kumitegame.domain.Assignment;
import com.management.kumitegame.domain.AssignmentKind;
import com.management.kumitegame.domain.ClockActionKind;
import com.management.kumitegame.domain.Entry;
import com.management.kumitegame.domain.GameFormat;
import com.management.kumitegame.domain.GameNotFoundException;
import com.management.kumitegame.domain.GameStatus;
import com.management.kumitegame.domain.GameWarning;
import com.management.kumitegame.domain.InvalidGameRequestException;
import com.management.kumitegame.domain.KumiteGame;
import com.management.kumitegame.domain.NewAssignment;
import com.management.kumitegame.domain.NewClockAction;
import com.management.kumitegame.domain.NewEnding;
import com.management.kumitegame.domain.NewGame;
import com.management.kumitegame.domain.NewResult;
import com.management.kumitegame.domain.NewScore;
import com.management.kumitegame.domain.NewSettings;
import com.management.kumitegame.domain.NewStatusChange;
import com.management.kumitegame.domain.Outcome;
import com.management.kumitegame.domain.PanelMember;
import com.management.kumitegame.domain.PanelRole;
import com.management.kumitegame.domain.ResultReason;
import com.management.kumitegame.domain.ResultRules;
import com.management.kumitegame.domain.Score;
import com.management.kumitegame.domain.ScoreLevel;
import com.management.kumitegame.domain.ScoreSource;
import com.management.kumitegame.domain.Side;
import com.management.kumitegame.domain.StatusChangeKind;
import com.management.kumitegame.domain.SuggestedResult;
import com.management.kumitegame.domain.Timer;
import com.management.kumitegame.domain.Warning;
import com.management.kumitegame.service.GameChange;
import com.management.kumitegame.service.GameChangedException;
import com.management.kumitegame.service.GameRead;
import com.management.kumitegame.service.KumiteGameService;
import com.management.kumitegame.service.KumiteGameWriter;
import com.management.kumitegame.service.Recording;
import com.management.kumitegame.service.VersionedGameRead;
import com.management.referee.domain.Referee;
import com.management.referee.service.RefereeService;
import com.management.service.Versioned;
import com.management.testsupport.FakeRepositories;
import com.management.testsupport.InMemoryMongo;
import com.management.testsupport.TestClock;
import com.management.testsupport.TestGames;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.resilience.annotation.EnableResilientMethods;

/**
 * The game service over an in-memory store: the settings snapshot, reads before writes, and an
 * absolute action that loses a race.
 */
class KumiteGameServiceTest {

  private static final Athlete KENJI = new Athlete(TestGames.AKA_ATHLETE, "Kenji", null);
  private static final Referee SATO = new Referee(TestGames.REFEREE, "Sato");
  private static final Map<String, Athlete> ATHLETES =
      Map.of(
          TestGames.AKA_ATHLETE,
          KENJI,
          TestGames.AO_ATHLETE,
          new Athlete(TestGames.AO_ATHLETE, "Haruto", null));
  private static final Map<String, Referee> REFEREES = Map.of(TestGames.REFEREE, SATO);

  private final InMemoryMongo storage = new InMemoryMongo();
  private final KumiteGameRepository repository = FakeRepositories.kumiteGames(storage);
  private final AthleteService athletes = mock(AthleteService.class);
  private final RefereeService referees = mock(RefereeService.class);

  /** Every change the service published, in order. */
  private final List<Object> published = new ArrayList<>();

  @BeforeEach
  void knownAthletesAndReferees() {
    given(athletes.findAll(anyCollection()))
        .willAnswer(call -> existing(call.getArgument(0), ATHLETES));
    given(referees.findAll(anyCollection()))
        .willAnswer(call -> existing(call.getArgument(0), REFEREES));
  }

  private static <T> Map<String, T> existing(Collection<String> ids, Map<String, T> stored) {
    return ids.stream()
        .filter(stored::containsKey)
        .collect(Collectors.toMap(Function.identity(), stored::get));
  }

  private static KumiteGameProperties properties(Duration duration, int ipponPoints) {
    return properties(duration, ipponPoints, 8);
  }

  private static KumiteGameProperties properties(
      Duration duration, int ipponPoints, int leadToWin) {
    return properties(duration, ipponPoints, leadToWin, 10);
  }

  private static KumiteGameProperties properties(
      Duration duration, int ipponPoints, int leadToWin, int panelLimit) {
    return new KumiteGameProperties(
        new KumiteGameProperties.Rules(
            duration,
            List.of(Duration.ofSeconds(90), Duration.ofMinutes(2), Duration.ofMinutes(3)),
            Map.of(ScoreLevel.IPPON, ipponPoints, ScoreLevel.WAZA_ARI, 2, ScoreLevel.YUKO, 1),
            leadToWin,
            Duration.ofSeconds(15),
            Duration.ofMillis(1500),
            3,
            4,
            List.of(Duration.ofSeconds(10), Duration.ofSeconds(20), Duration.ofSeconds(30)),
            Duration.ofMinutes(3),
            Duration.ofSeconds(1),
            Duration.ofSeconds(1),
            panelLimit,
            "WKF 2026.01"),
        Map.of(Side.AKA, "red", Side.AO, "blue"));
  }

  private KumiteGameService service(KumiteGameProperties properties) {
    return service(properties, TestClock.FIXED);
  }

  private KumiteGameService service(KumiteGameProperties properties, Clock clock) {
    return new KumiteGameService(
        repository,
        new KumiteGameWriter(repository, TestGames.rules()),
        athletes,
        referees,
        properties,
        TestGames.rules(),
        published::add,
        clock);
  }

  private final KumiteGameService service = service(properties(Duration.ofMinutes(2), 3));

  private String created() {
    return service
        .create(TestGames.newGame(GameFormat.ELIMINATION, false, false), TestGames.SCOREKEEPER)
        .game()
        .game()
        .id();
  }

  /** A configuration change reaches new games only: one already created keeps its copy. */
  @Test
  void gameKeepsItsSnapshot_whenConfigurationChangesAfterCreation() {
    String before = created();

    KumiteGameService redeployed = service(properties(Duration.ofSeconds(90), 5));
    String after =
        redeployed
            .create(TestGames.newGame(GameFormat.ELIMINATION, false, false), "scorekeeper")
            .game()
            .game()
            .id();

    KumiteGame kept = redeployed.get(before).game();
    assertThat(kept.settings().durationMs()).isEqualTo(120_000);
    assertThat(kept.settings().pointsFor(ScoreLevel.IPPON)).isEqualTo(3);
    assertThat(redeployed.get(after).game().settings().durationMs()).isEqualTo(90_000);
    assertThat(redeployed.get(after).game().settings().pointsFor(ScoreLevel.IPPON)).isEqualTo(5);
  }

  /**
   * The suggestion reads the lead to win from the game's snapshot: a 6-point lead wins a game
   * created under a lead of 6, and not one created under 8, whatever configuration now says.
   */
  @Test
  void suggestion_readsTheLeadFromTheSnapshot_notFromConfiguration() {
    String underEight = created();
    KumiteGameService leadOfSix = service(properties(Duration.ofMinutes(2), 3, 6));
    String underSix =
        leadOfSix
            .create(TestGames.newGame(GameFormat.ELIMINATION, false, false), "scorekeeper")
            .game()
            .game()
            .id();
    for (String gameId : List.of(underEight, underSix)) {
      leadOfSix.recordClockAction(
          gameId,
          new NewClockAction("c", Timer.MAIN, null, ClockActionKind.START, 120_000, null, null),
          null,
          TestGames.SCOREKEEPER);
      for (String id : List.of("s1", "s2")) {
        leadOfSix.recordScore(
            gameId,
            new NewScore(id, Side.AKA, ScoreLevel.IPPON, ScoreSource.JUDGES, null, null),
            TestGames.SCOREKEEPER);
      }
    }

    // Read under a configuration of 6, and of 8: each game keeps the lead it was created with.
    for (KumiteGameService reader : List.of(leadOfSix, service)) {
      assertThat(reader.get(underEight).state().side(Side.AKA).total()).isEqualTo(6);
      assertThat(reader.get(underEight).state().suggested()).isNull();
      assertThat(reader.get(underSix).state().suggested())
          .isEqualTo(SuggestedResult.win(Side.AKA, ResultReason.LEAD));
    }
  }

  /** The panel limit a game is held to is the one configured, here 2 and not the shipped 10. */
  @Test
  void panelLimit_isReadFromConfiguration() {
    given(referees.findAll(anyCollection()))
        .willAnswer(call -> {
          Collection<String> ids = call.getArgument(0);
          return ids.stream()
              .collect(Collectors.toMap(Function.identity(), id -> new Referee(id, id)));
        });
    KumiteGameService limitOfTwo = service(properties(Duration.ofMinutes(2), 3, 8, 2));

    assertThatThrownBy(() -> limitOfTwo.create(withPanel(3), TestGames.SCOREKEEPER))
        .isInstanceOf(InvalidGameRequestException.class)
        .hasMessageContaining("at most 2 referees");
    assertThat(storage.count(KumiteGameDocument.class)).isZero();
    String gameId = limitOfTwo.create(withPanel(2), TestGames.SCOREKEEPER).game().game().id();
    assertThatThrownBy(() ->
            limitOfTwo.recordAssignment(
                gameId,
                new NewAssignment(
                    "a1", AssignmentKind.PANEL_ADD, null, null, "judge-3", PanelRole.JUDGE),
                TestGames.SCOREKEEPER))
        .isInstanceOf(ActionRefusedException.class)
        .hasMessageContaining("already holds 2 referees");
    assertThat(limitOfTwo.get(gameId).state().panel()).hasSize(2);
  }

  /**
   * A panel the game refuses costs no read: unknown referees, too many of them, answer the limit.
   */
  @Test
  void create_withPanelOverTheLimit_isRefusedBeforeAnyRead() {
    assertThatThrownBy(() -> service.create(withPanel(11), TestGames.SCOREKEEPER))
        .isInstanceOf(InvalidGameRequestException.class)
        .hasMessageContaining("at most 10 referees");
    verify(referees, never()).findAll(anyCollection());
    verify(athletes, never()).findAll(anyCollection());
    assertThat(storage.count(KumiteGameDocument.class)).isZero();
  }

  private static NewGame withPanel(int size) {
    return new NewGame(
        GameFormat.ELIMINATION,
        false,
        false,
        TestGames.AKA_ATHLETE,
        TestGames.AO_ATHLETE,
        IntStream.rangeClosed(1, size)
            .mapToObj(judge -> new PanelMember("judge-" + judge, PanelRole.JUDGE))
            .toList());
  }

  @Test
  void create_namesTheAthletesAndReferees_lookedUpWhenRead() {
    Recording recording =
        service.create(TestGames.newGame(GameFormat.ELIMINATION, false, false), "scorekeeper");

    assertThat(recording.game().athletes()).isEqualTo(ATHLETES);
    assertThat(recording.game().referees()).isEqualTo(REFEREES);
    assertThat(recording.game().serverTime()).isEqualTo(TestClock.NOW);
    assertThat(recording.raisedWarnings()).isEmpty();
  }

  /** The read that checks the athletes and referees exist is the one the answer names them from. */
  @Test
  void create_readsTheAthletesAndRefereesOnce() {
    service.create(TestGames.newGame(GameFormat.ELIMINATION, false, false), "scorekeeper");

    verify(athletes).findAll(anyCollection());
    verify(referees).findAll(anyCollection());
  }

  /**
   * Each version comes from the record it describes: the game's from its document, each athlete's
   * and referee's from the same lookup as its name. One that no longer exists is absent.
   */
  @Test
  void getVersioned_readsTheGameWithTheVersionOfEveryRecordItShows() {
    String gameId = created();
    given(athletes.findAllVersioned(anyCollection()))
        .willReturn(Map.of(TestGames.AKA_ATHLETE, new Versioned<>(KENJI, 4)));
    given(referees.findAllVersioned(anyCollection()))
        .willReturn(Map.of(TestGames.REFEREE, new Versioned<>(SATO, 2)));
    long stored = storage.findById(KumiteGameDocument.class, gameId).orElseThrow().getVersion();

    VersionedGameRead versioned = service.getVersioned(gameId);

    assertThat(versioned.gameVersion()).isEqualTo(stored);
    assertThat(versioned.athleteVersions()).containsExactly(Map.entry(TestGames.AKA_ATHLETE, 4L));
    assertThat(versioned.refereeVersions()).containsExactly(Map.entry(TestGames.REFEREE, 2L));
    assertThat(versioned.athletes()).containsExactly(Map.entry(TestGames.AKA_ATHLETE, KENJI));
    assertThat(versioned.referees()).isEqualTo(REFEREES);
    assertThat(versioned.game().id()).isEqualTo(gameId);
    verify(athletes).findAllVersioned(Set.of(TestGames.AKA_ATHLETE, TestGames.AO_ATHLETE));
    verify(referees).findAllVersioned(Set.of(TestGames.REFEREE));
  }

  /**
   * The versions are read without the full fold: a caller answering 304 needs only them and whether
   * the clock passed zero, which asks no result rule. The fold, when asked for, reads nothing, so
   * the read shows exactly the records the versions describe and a body matches its tag. Folds are
   * counted through the result rules, which every fold of a game that is not VOIDED asks.
   */
  @Test
  void getVersioned_asksNoResultRule_andTheReadFoldsWhatItReadWithoutReadingAgain() {
    final String gameId = created();
    given(athletes.findAllVersioned(anyCollection()))
        .willReturn(Map.of(TestGames.AKA_ATHLETE, new Versioned<>(KENJI, 4)));
    given(referees.findAllVersioned(anyCollection()))
        .willReturn(Map.of(TestGames.REFEREE, new Versioned<>(SATO, 2)));
    AtomicInteger folds = new AtomicInteger();
    ResultRules counted =
        standing -> {
          folds.incrementAndGet();
          return TestGames.rules().suggest(standing);
        };
    final KumiteGameService watched =
        new KumiteGameService(
            repository,
            new KumiteGameWriter(repository, counted),
            athletes,
            referees,
            properties(Duration.ofMinutes(2), 3),
            counted,
            event -> {},
            TestClock.FIXED);

    VersionedGameRead versioned = watched.getVersioned(gameId);
    assertThat(folds).as("the versions ask no result rule").hasValue(0);
    clearInvocations(repository, athletes, referees);

    GameRead read = watched.read(versioned);

    assertThat(folds).as("the read folds").hasValue(1);
    verifyNoInteractions(repository, athletes, referees);
    assertThat(read.game()).isSameAs(versioned.game());
    assertThat(read.version()).isEqualTo(versioned.gameVersion());
    assertThat(read.athletes()).isEqualTo(versioned.athletes());
    assertThat(read.referees()).isEqualTo(versioned.referees());
    assertThat(read.serverTime()).isEqualTo(TestClock.NOW);
  }

  /**
   * The game's version is answered in two places, for the tag and on the read, and both are the
   * stored one: a caller sends back the read's on an absolute action. The double never raises a
   * version, so the stored game is read at one that is neither 0 nor 1.
   */
  @Test
  void getVersioned_answersTheStoredVersion_forTheTagAndOnTheRead() {
    String gameId = created();
    KumiteGameDocument stored =
        spy(storage.findById(KumiteGameDocument.class, gameId).orElseThrow());
    willReturn(7L).given(stored).getVersion();
    given(repository.findById(gameId)).willReturn(Optional.of(stored));
    given(athletes.findAllVersioned(anyCollection())).willReturn(Map.of());
    given(referees.findAllVersioned(anyCollection())).willReturn(Map.of());

    VersionedGameRead versioned = service.getVersioned(gameId);

    assertThat(versioned.gameVersion()).isEqualTo(7);
    assertThat(service.read(versioned).version()).isEqualTo(versioned.gameVersion());
  }

  /**
   * The game started at {@link TestClock#NOW} with 2 minutes, and nothing was sent since. Read 121
   * s later, its clock has passed zero: the versions say so, and the read, folded at their instant,
   * shows the time up. Nothing is written.
   */
  @Test
  void getVersioned_saysWhenTheClockPassedZero_andTheReadIsFoldedAtItsInstant() {
    String gameId = created();
    service.recordClockAction(
        gameId,
        new NewClockAction("c1", Timer.MAIN, null, ClockActionKind.START, 120_000, null, null),
        null,
        TestGames.SCOREKEEPER);
    given(athletes.findAllVersioned(anyCollection())).willReturn(Map.of());
    given(referees.findAllVersioned(anyCollection())).willReturn(Map.of());
    Instant later = TestClock.NOW.plusSeconds(121);
    KumiteGameService afterZero =
        service(properties(Duration.ofMinutes(2), 3), Clock.fixed(later, ZoneOffset.UTC));
    long stored = storage.findById(KumiteGameDocument.class, gameId).orElseThrow().getVersion();

    assertThat(service.getVersioned(gameId).pastZero()).isFalse();
    VersionedGameRead versioned = afterZero.getVersioned(gameId);

    assertThat(versioned.pastZero()).isTrue();
    assertThat(versioned.readAt()).isEqualTo(later);
    assertThat(versioned.gameVersion()).isEqualTo(stored);
    GameRead read = afterZero.read(versioned);
    assertThat(read.state().status()).isEqualTo(GameStatus.TIME_UP);
    assertThat(read.serverTime()).isEqualTo(later);
  }

  /** One failing result rule must not take every game down with it. */
  @Test
  void resultRulesThatThrow_leaveTheGameReadAndWritten_withNoSuggestion_andTheWarning() {
    ResultRules failing =
        standing -> {
          throw new IllegalStateException("a rule that fails");
        };
    KumiteGameService degraded =
        new KumiteGameService(
            repository,
            new KumiteGameWriter(repository, failing),
            athletes,
            referees,
            properties(Duration.ofMinutes(2), 3),
            failing,
            event -> {},
            TestClock.FIXED);
    Recording created =
        degraded.create(
            TestGames.newGame(GameFormat.ELIMINATION, false, false), TestGames.SCOREKEEPER);
    String gameId = created.game().game().id();

    degraded.recordScore(
        gameId,
        new NewScore("s1", Side.AKA, ScoreLevel.IPPON, ScoreSource.JUDGES, null, null),
        TestGames.SCOREKEEPER);

    GameRead read = degraded.get(gameId);
    assertThat(created.raisedWarnings()).containsExactly(Warning.SUGGESTION_UNAVAILABLE);
    assertThat(read.game().scores(Side.AKA)).extracting(Score::id).containsExactly("s1");
    assertThat(read.state().side(Side.AKA).total()).isEqualTo(3);
    assertThat(read.state().suggested()).isNull();
    assertThat(read.state().warnings())
        .extracting(GameWarning::code)
        .containsExactly(Warning.SUGGESTION_UNAVAILABLE);
  }

  @Test
  void create_withAnAthleteThatDoesNotExist_writesNothing() {
    assertThatThrownBy(() ->
            service.create(
                new NewGame(
                    GameFormat.ELIMINATION,
                    false,
                    false,
                    "nobody",
                    TestGames.AO_ATHLETE,
                    List.of()),
                "scorekeeper"))
        .isInstanceOf(InvalidGameRequestException.class)
        .hasMessageContaining("nobody");
    assertThat(storage.count(KumiteGameDocument.class)).isZero();
  }

  @Test
  void assignment_ofMissingReferee_writesNothing() {
    String gameId = created();
    clearInvocations(repository);

    assertThatThrownBy(() ->
            service.recordAssignment(
                gameId,
                new NewAssignment(
                    "a1", AssignmentKind.PANEL_ADD, null, null, "nobody", PanelRole.JUDGE),
                "scorekeeper"))
        .isInstanceOf(InvalidGameRequestException.class);
    verify(repository, never()).save(any(KumiteGameDocument.class));
  }

  /** The game is read first, so a missing one answers as missing, whatever the assignment names. */
  @Test
  void assignment_toMissingGame_isNotFound_beforeTheRefereeIsRead() {
    assertThatThrownBy(() ->
            service.recordAssignment(
                "no-game",
                new NewAssignment(
                    "a1", AssignmentKind.PANEL_ADD, null, null, "nobody", PanelRole.JUDGE),
                "scorekeeper"))
        .isInstanceOf(GameNotFoundException.class);
    verify(referees, never()).findAll(anyCollection());
  }

  /** An assignment the game refuses costs no read of the athlete it names. */
  @Test
  void assignment_theGameRefuses_isRefusedBeforeTheAthleteIsRead() {
    String gameId = created();
    clearInvocations(athletes);

    assertThatThrownBy(() ->
            service.recordAssignment(
                gameId,
                new NewAssignment(
                    "a1", AssignmentKind.ATHLETE, Side.AKA, TestGames.AO_ATHLETE, null, null),
                "scorekeeper"))
        .isInstanceOf(ActionRefusedException.class);
    verify(athletes, never()).findAll(anyCollection());
  }

  /** SET_TIME sets a value, so it takes the absolute path: a lost race is not retried. */
  @Test
  void setTime_thatLosesRace_answersTheCurrentGame_andOtherClockActionsAppend() {
    String gameId = created();
    service.recordClockAction(
        gameId,
        new NewClockAction("c1", Timer.MAIN, null, ClockActionKind.START, 120_000, null, null),
        null,
        "scorekeeper");
    long read = service.get(gameId).version();
    willThrow(new OptimisticLockingFailureException("stale version"))
        .given(repository)
        .save(any(KumiteGameDocument.class));

    assertThatThrownBy(() ->
            service.recordClockAction(
                gameId,
                new NewClockAction(
                    "c2", Timer.MAIN, null, ClockActionKind.SET_TIME, 119_000, 60_000L, null),
                read,
                "scorekeeper"))
        .isInstanceOfSatisfying(
            GameChangedException.class,
            changed -> assertThat(changed.current().game().clockActions()).hasSize(1));
  }

  @Test
  void athleteAssignment_ofAthleteThatDoesNotExist_writesNothing() {
    String gameId = created();
    clearInvocations(repository);

    assertThatThrownBy(() ->
            service.recordAssignment(
                gameId,
                new NewAssignment("a1", AssignmentKind.ATHLETE, Side.AKA, "nobody", null, null),
                "scorekeeper"))
        .isInstanceOf(InvalidGameRequestException.class);
    verify(repository, never()).save(any(KumiteGameDocument.class));
  }

  @Test
  void retriedEntry_writesNothing() {
    String gameId = created();
    NewScore yuko = new NewScore("s1", Side.AKA, ScoreLevel.YUKO, ScoreSource.JUDGES, null, null);
    service.recordScore(gameId, yuko, "scorekeeper");
    clearInvocations(repository);

    Recording retry = service.recordScore(gameId, yuko, "scorekeeper");

    verify(repository, never()).save(any(KumiteGameDocument.class));
    assertThat(retry.game().game().scores(Side.AKA)).hasSize(1);
  }

  /**
   * Another write lands between this action's read and its save. A result sets a value, so it is
   * not retried: the caller gets the game as it now stands, with the other write in it.
   */
  @Test
  void absoluteAction_thatLosesRace_answersTheCurrentGameAndIsNotRetried() {
    String gameId = created();
    long read = service.get(gameId).version();
    willAnswer(
            call -> {
              KumiteGameDocument stored = storage.findById(KumiteGameDocument.class, gameId).get();
              KumiteGame other = KumiteGameDocumentMapper.toDomain(stored, TestGames.rules());
              other.recordScore(
                  new NewScore("other", Side.AO, ScoreLevel.IPPON, ScoreSource.JUDGES, null, null),
                  "another-scorekeeper",
                  TestClock.NOW);
              storage.save(KumiteGameDocumentMapper.toDocument(other, stored));
              throw new OptimisticLockingFailureException("stale version");
            })
        .given(repository)
        .save(any(KumiteGameDocument.class));

    assertThatThrownBy(() ->
            service.recordResult(
                gameId,
                new NewResult("r1", Outcome.WIN, Side.AKA, ResultReason.POINTS, null, false),
                read,
                "scorekeeper"))
        .isInstanceOfSatisfying(
            GameChangedException.class,
            changed -> {
              assertThat(changed.current().game().scores(Side.AO)).hasSize(1);
              assertThat(changed.current().game().results()).isEmpty();
            });
    verify(repository).save(any(KumiteGameDocument.class));
  }

  /** Approve, reopen and void take the same path: a lost race answers the game, untried again. */
  @Test
  void statusChange_thatLosesRace_answersTheCurrentGameAndIsNotRetried() {
    String gameId = created();
    long read = service.get(gameId).version();
    willAnswer(
            call -> {
              KumiteGameDocument stored = storage.findById(KumiteGameDocument.class, gameId).get();
              KumiteGame other = KumiteGameDocumentMapper.toDomain(stored, TestGames.rules());
              other.recordResult(
                  new NewResult("other", Outcome.WIN, Side.AO, ResultReason.KIKEN, null, false),
                  "another-scorekeeper",
                  TestClock.NOW);
              storage.save(KumiteGameDocumentMapper.toDocument(other, stored));
              throw new OptimisticLockingFailureException("stale version");
            })
        .given(repository)
        .save(any(KumiteGameDocument.class));

    assertThatThrownBy(() ->
            service.recordStatusChange(
                gameId,
                new NewStatusChange("v1", StatusChangeKind.VOID, "never fought"),
                read,
                ActingRole.ADMIN,
                "admin"))
        .isInstanceOfSatisfying(
            GameChangedException.class,
            changed -> {
              assertThat(changed.current().state().status()).isEqualTo(GameStatus.DECIDED);
              assertThat(changed.current().game().statusChanges()).isEmpty();
            });
    verify(repository).save(any(KumiteGameDocument.class));
  }

  /** The version a screen read before another scorekeeper's write moved the game on. */
  private long staleVersion(String gameId) {
    return service.get(gameId).version() - 1;
  }

  private static NewSettings ninetySeconds() {
    return new NewSettings(
        90_000,
        List.of(90_000L),
        Map.of(ScoreLevel.IPPON, 3, ScoreLevel.WAZA_ARI, 2, ScoreLevel.YUKO, 1),
        8,
        15_000,
        1_500,
        3,
        4,
        List.of(10_000L),
        180_000,
        1_000);
  }

  @Test
  void settingsChange_withStaleVersion_answersTheCurrentGame_andWritesNothing() {
    String gameId = created();
    long stale = staleVersion(gameId);
    clearInvocations(repository);

    assertThatThrownBy(() -> service.changeSettings(gameId, ninetySeconds(), stale))
        .isInstanceOfSatisfying(
            GameChangedException.class,
            changed ->
                assertThat(changed.current().game().settings().durationMs()).isEqualTo(120_000));
    verify(repository, never()).save(any(KumiteGameDocument.class));
  }

  @Test
  void setTime_withStaleVersion_answersTheCurrentGame_andWritesNothing() {
    String gameId = created();
    long stale = staleVersion(gameId);
    clearInvocations(repository);

    assertThatThrownBy(() ->
            service.recordClockAction(
                gameId,
                new NewClockAction(
                    "c1", Timer.MAIN, null, ClockActionKind.SET_TIME, 120_000, 60_000L, null),
                stale,
                "scorekeeper"))
        .isInstanceOfSatisfying(
            GameChangedException.class,
            changed -> assertThat(changed.current().game().clockActions()).isEmpty());
    verify(repository, never()).save(any(KumiteGameDocument.class));
  }

  @Test
  void result_withStaleVersion_answersTheCurrentGame_andWritesNothing() {
    String gameId = created();
    long stale = staleVersion(gameId);
    clearInvocations(repository);

    assertThatThrownBy(() ->
            service.recordResult(
                gameId,
                new NewResult("r1", Outcome.WIN, Side.AKA, ResultReason.KIKEN, null, false),
                stale,
                "scorekeeper"))
        .isInstanceOfSatisfying(
            GameChangedException.class,
            changed -> assertThat(changed.current().game().results()).isEmpty());
    verify(repository, never()).save(any(KumiteGameDocument.class));
  }

  @Test
  void statusChange_withStaleVersion_answersTheCurrentGame_andWritesNothing() {
    String gameId = created();
    long stale = staleVersion(gameId);
    clearInvocations(repository);

    assertThatThrownBy(() ->
            service.recordStatusChange(
                gameId,
                new NewStatusChange("v1", StatusChangeKind.VOID, "never fought"),
                stale,
                ActingRole.ADMIN,
                "admin"))
        .isInstanceOfSatisfying(
            GameChangedException.class,
            changed ->
                assertThat(changed.current().state().status()).isNotEqualTo(GameStatus.VOIDED));
    verify(repository, never()).save(any(KumiteGameDocument.class));
  }

  /** An ending whose steps are named {@code t1}, {@code r1} and {@code a1}, a KIKEN for AKA. */
  private static NewEnding ending(String approvalId) {
    return new NewEnding(
        "t1",
        120_000,
        new NewResult("r1", Outcome.WIN, Side.AKA, ResultReason.KIKEN, null, false),
        approvalId);
  }

  private String started() {
    String gameId = created();
    service.recordClockAction(
        gameId,
        new NewClockAction("c1", Timer.MAIN, null, ClockActionKind.START, 120_000, null, null),
        null,
        TestGames.SCOREKEEPER);
    clearInvocations(repository);
    published.clear();
    return gameId;
  }

  /** Three entries, one save, one change published, naming the approval. */
  @Test
  void ending_ofFightingGame_isOneWrite_publishedOnce() {
    String gameId = started();

    Recording ended =
        service.recordEnding(
            gameId,
            ending("a1"),
            service.get(gameId).version(),
            ActingRole.SCOREKEEPER,
            TestGames.SCOREKEEPER);

    verify(repository).save(any(KumiteGameDocument.class));
    assertThat(ended.game().state().status()).isEqualTo(GameStatus.APPROVED);
    KumiteGame stored = service.get(gameId).game();
    assertThat(stored.clockActions()).extracting(Entry::id).containsExactly("c1", "t1");
    assertThat(stored.results()).extracting(Entry::id).containsExactly("r1");
    assertThat(stored.statusChanges()).extracting(Entry::id).containsExactly("a1");
    assertThat(changes())
        .singleElement()
        .extracting(KumiteGameServiceTest::lastActionId)
        .isEqualTo("a1");
  }

  @Test
  void ending_withStaleVersion_answersTheCurrentGame_andWritesNothing() {
    String gameId = started();
    long stale = staleVersion(gameId);

    assertThatThrownBy(() ->
            service.recordEnding(
                gameId, ending("a1"), stale, ActingRole.SCOREKEEPER, TestGames.SCOREKEEPER))
        .isInstanceOfSatisfying(
            GameChangedException.class,
            changed -> {
              assertThat(changed.current().state().status()).isEqualTo(GameStatus.FIGHTING);
              assertThat(changed.current().game().results()).isEmpty();
            });
    verify(repository, never()).save(any(KumiteGameDocument.class));
    assertThat(published).isEmpty();
  }

  /** The approval is refused after the TIME_UP and the result were applied: none of them lands. */
  @Test
  void ending_withRefusedLastStep_writesNothing() {
    String gameId = started();

    assertThatThrownBy(() ->
            service.recordEnding(
                gameId,
                ending("r1"),
                service.get(gameId).version(),
                ActingRole.SCOREKEEPER,
                TestGames.SCOREKEEPER))
        .isInstanceOf(ActionRefusedException.class);

    verify(repository, never()).save(any(KumiteGameDocument.class));
    assertThat(published).isEmpty();
    KumiteGame stored = service.get(gameId).game();
    assertThat(stored.clockActions()).extracting(Entry::id).containsExactly("c1");
    assertThat(stored.results()).isEmpty();
    assertThat(stored.statusChanges()).isEmpty();
  }

  /**
   * The first attempt moved the game on, so the retry's version is stale: it answers as a retry.
   */
  @Test
  void retriedEnding_whoseFirstAttemptLanded_answersAsRetry_withStaleVersion() {
    String gameId = started();
    long read = service.get(gameId).version();
    service.recordEnding(gameId, ending("a1"), read, ActingRole.SCOREKEEPER, TestGames.SCOREKEEPER);
    clearInvocations(repository);
    published.clear();

    Recording retry =
        service.recordEnding(
            gameId, ending("a1"), read - 1, ActingRole.SCOREKEEPER, TestGames.SCOREKEEPER);

    verify(repository, never()).save(any(KumiteGameDocument.class));
    assertThat(published).isEmpty();
    assertThat(retry.game().state().status()).isEqualTo(GameStatus.APPROVED);
  }

  @Test
  void result_withCurrentVersion_isRecorded() {
    String gameId = created();
    long current = service.get(gameId).version();

    Recording recorded =
        service.recordResult(
            gameId,
            new NewResult("r1", Outcome.WIN, Side.AKA, ResultReason.KIKEN, null, false),
            current,
            "scorekeeper");

    assertThat(recorded.game().state().status()).isEqualTo(GameStatus.DECIDED);
    assertThat(service.get(gameId).game().results()).hasSize(1);
  }

  /**
   * The first attempt landed and moved the game on, so the retry's version is stale: it still
   * answers as a retry does, with the stored warnings and nothing written.
   */
  @Test
  void retriedResult_whoseFirstAttemptLanded_answersAsRetry_withStaleVersion() {
    String gameId = created();
    long read = service.get(gameId).version();
    NewResult kiken = new NewResult("r1", Outcome.WIN, Side.AKA, ResultReason.KIKEN, null, false);
    service.recordResult(gameId, kiken, read, "scorekeeper");
    clearInvocations(repository);

    Recording retry = service.recordResult(gameId, kiken, read - 1, "scorekeeper");

    verify(repository, never()).save(any(KumiteGameDocument.class));
    assertThat(retry.game().game().results()).hasSize(1);
  }

  @Test
  void setTime_withoutVersion_isRefused_andWritesNothing() {
    String gameId = created();
    clearInvocations(repository);

    assertThatThrownBy(() ->
            service.recordClockAction(
                gameId,
                new NewClockAction(
                    "c1", Timer.MAIN, null, ClockActionKind.SET_TIME, 120_000, 60_000L, null),
                null,
                "scorekeeper"))
        .isInstanceOf(InvalidGameRequestException.class)
        .hasMessageContaining("expectedVersion");
    verify(repository, never()).save(any(KumiteGameDocument.class));
  }

  /**
   * An appended clock action carries no version: one sent would read as a check that is not made.
   */
  @Test
  void appendedClockAction_withVersion_isRefused_andWritesNothing() {
    String gameId = created();
    long current = service.get(gameId).version();
    clearInvocations(repository);

    assertThatThrownBy(() ->
            service.recordClockAction(
                gameId,
                new NewClockAction(
                    "c1", Timer.MAIN, null, ClockActionKind.START, 120_000, null, null),
                current,
                "scorekeeper"))
        .isInstanceOf(InvalidGameRequestException.class)
        .hasMessageContaining("expectedVersion");
    verify(repository, never()).save(any(KumiteGameDocument.class));
  }

  /**
   * At a restart, a main clock left running is paused once, by the application, and published. A
   * paused or unstarted clock is left as it is, and a game that fails never stops the others.
   */
  @Test
  void pauseClocksLeftRunning_pausesEachRunningClockOnce_andSkipsOneThatFails() {
    String gone = created();
    KumiteGameDocument goneDocument =
        storage.findById(KumiteGameDocument.class, gone).orElseThrow();
    storage.delete(goneDocument);
    String running = created();
    String paused = created();
    String notStarted = created();
    for (String gameId : List.of(running, paused)) {
      service.recordClockAction(
          gameId,
          new NewClockAction("c", Timer.MAIN, null, ClockActionKind.START, 120_000, null, null),
          null,
          TestGames.SCOREKEEPER);
    }
    service.recordClockAction(
        paused,
        new NewClockAction("p", Timer.MAIN, null, ClockActionKind.PAUSE, 120_000, null, null),
        null,
        TestGames.SCOREKEEPER);
    given(repository.findAll())
        .willAnswer(call -> {
          List<KumiteGameDocument> all = new ArrayList<>(List.of(goneDocument));
          for (String gameId : List.of(running, paused, notStarted)) {
            all.add(storage.findById(KumiteGameDocument.class, gameId).orElseThrow());
          }
          return all;
        });
    published.clear();
    Instant restart = TestClock.NOW.plusSeconds(3600);

    service.pauseClocksLeftRunning(restart);
    service.pauseClocksLeftRunning(restart);

    assertThat(service.get(running).game().clockActions())
        .hasSize(2)
        .last()
        .satisfies(pause -> {
          assertThat(pause.id()).isEqualTo("recover-" + TestClock.NOW);
          assertThat(pause.action()).isEqualTo(ClockActionKind.PAUSE);
          assertThat(pause.meta().recordedBy()).isEqualTo(KumiteGameService.SYSTEM);
          assertThat(pause.meta().raisedWarnings()).containsExactly(Warning.CLOCK_INTERRUPTED);
        });
    assertThat(service.get(running).game().state(restart).status()).isEqualTo(GameStatus.FIGHTING);
    assertThat(service.get(paused).game().clockActions()).hasSize(2);
    assertThat(service.get(notStarted).game().clockActions()).isEmpty();
    assertThat(changes())
        .singleElement()
        .satisfies(change -> {
          assertThat(change.game().game().id()).isEqualTo(running);
          assertThat(lastActionId(change)).isEqualTo("recover-" + TestClock.NOW);
        });
  }

  private List<GameChange> changes() {
    return published.stream().map(GameChange.class::cast).toList();
  }

  private static String lastActionId(GameChange change) {
    Entry last = change.lastAction();
    return last == null ? "none" : last.id();
  }

  private static NewScore yuko(String id) {
    return new NewScore(id, Side.AKA, ScoreLevel.YUKO, ScoreSource.JUDGES, null, null);
  }

  /**
   * A create and a score are each published once, after the save, as the game now reads at its
   * stored version, naming the entry recorded last: the score, or the last of the creation's.
   */
  @Test
  void writeThatLands_isPublishedOnce_atTheStoredVersion_namingTheEntryItRecorded() {
    String gameId = created();
    GameChange create = changes().getFirst();
    assertThat(changes()).hasSize(1);
    assertThat(create.lastAction()).isInstanceOf(Assignment.class);
    assertThat(lastActionId(create)).isEqualTo(create.game().game().lastEntry().orElseThrow().id());

    Recording scored = service.recordScore(gameId, yuko("s1"), TestGames.SCOREKEEPER);

    assertThat(changes()).hasSize(2);
    GameChange change = changes().getLast();
    assertThat(lastActionId(change)).isEqualTo("s1");
    assertThat(change.game().version())
        .isEqualTo(storage.findById(KumiteGameDocument.class, gameId).orElseThrow().getVersion())
        .isEqualTo(scored.game().version());
    assertThat(change.game().game().scores(Side.AKA)).extracting(Score::id).containsExactly("s1");
  }

  /** A retry already on record wrote nothing, so it publishes nothing. */
  @Test
  void retryAlreadyOnRecord_publishesNothing() {
    String gameId = created();
    service.recordScore(gameId, yuko("s1"), TestGames.SCOREKEEPER);
    published.clear();

    Recording retried = service.recordScore(gameId, yuko("s1"), TestGames.SCOREKEEPER);

    assertThat(retried.game().game().scores(Side.AKA)).hasSize(1);
    assertThat(published).isEmpty();
  }

  /** A settings change records no entry, so its change names no action. */
  @Test
  void settingsChange_isPublished_namingNoAction() {
    String gameId = created();
    published.clear();

    service.changeSettings(gameId, ninetySeconds(), service.get(gameId).version());

    assertThat(changes())
        .singleElement()
        .satisfies(change -> {
          assertThat(change.lastAction()).isNull();
          assertThat(change.game().game().settings().durationMs()).isEqualTo(90_000);
        });
  }

  /** A stale absolute action writes nothing, and a refused one too: neither publishes. */
  @Test
  void staleOrRefusedAction_publishesNothing() {
    String gameId = created();
    long current = service.get(gameId).version();
    published.clear();

    assertThatThrownBy(() -> service.changeSettings(gameId, ninetySeconds(), current + 5))
        .isInstanceOf(GameChangedException.class);
    assertThatThrownBy(() ->
            service.recordStatusChange(
                gameId,
                new NewStatusChange("a1", StatusChangeKind.APPROVE, null),
                current,
                ActingRole.ADMIN,
                "admin"))
        .isInstanceOf(ActionRefusedException.class);

    assertThat(published).isEmpty();
  }

  /**
   * The game as it stands names its entry recorded last, whatever came after it: after a settings
   * change, the entry before it. A screen plays an action once by its id.
   */
  @Test
  void current_namesTheEntryRecordedLast_evenAfterSettingsChange() {
    String gameId = created();
    service.recordScore(gameId, yuko("s1"), TestGames.SCOREKEEPER);
    service.changeSettings(gameId, ninetySeconds(), service.get(gameId).version());

    GameChange current = service.current(gameId);

    assertThat(lastActionId(current)).isEqualTo("s1");
    assertThat(current.game().game().settings().durationMs()).isEqualTo(90_000);
  }

  /**
   * An append that loses a race is retried by the writer's real proxy, and lands on the second
   * attempt: published once, as the attempt that landed left the game.
   */
  @Test
  void appendRetriedAfterLostRace_publishesOnce() {
    String gameId = created();
    published.clear();
    willThrow(new OptimisticLockingFailureException("stale version"))
        .willAnswer(call -> storage.save(call.getArgument(0)))
        .given(repository)
        .save(any(KumiteGameDocument.class));

    try (AnnotationConfigApplicationContext retrying = new AnnotationConfigApplicationContext()) {
      retrying.registerBean(KumiteGameRepository.class, () -> repository);
      retrying.registerBean(ResultRules.class, TestGames::rules);
      retrying.register(RetryingWriter.class);
      retrying.refresh();
      KumiteGameService withRetries =
          new KumiteGameService(
              repository,
              retrying.getBean(KumiteGameWriter.class),
              athletes,
              referees,
              properties(Duration.ofMinutes(2), 3),
              TestGames.rules(),
              published::add,
              TestClock.FIXED);

      withRetries.recordScore(gameId, yuko("s1"), TestGames.SCOREKEEPER);
    }

    verify(repository, times(2)).save(any(KumiteGameDocument.class));
    assertThat(changes())
        .singleElement()
        .satisfies(change -> {
          assertThat(lastActionId(change)).isEqualTo("s1");
          assertThat(change.game().game().scores(Side.AKA)).hasSize(1);
        });
  }

  /** The writer behind its real proxy, so its retry runs as in the application. */
  @Configuration(proxyBeanMethods = false)
  @EnableResilientMethods
  @Import(KumiteGameWriter.class)
  static class RetryingWriter {}
}
