package com.management.kumitegame.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.management.testsupport.TestClock;
import com.management.testsupport.TestGames;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The game's rules, without a container: the status matrix, the clock table, every warning, the
 * CANCEL rules, and a retried action applying once.
 */
class KumiteGameTest {

  private static final Instant T0 = TestClock.NOW;
  private static final String SK = TestGames.SCOREKEEPER;

  private final KumiteGame game = TestGames.game();
  private int next;

  private String id() {
    return "entry-" + ++next;
  }

  /** Judges named {@code judge-1} onwards. */
  private static List<PanelMember> panelOf(int size) {
    return IntStream.rangeClosed(1, size)
        .mapToObj(judge -> new PanelMember("judge-" + judge, PanelRole.JUDGE))
        .toList();
  }

  private static KumiteGame created(List<PanelMember> panel, Settings settings) {
    return KumiteGame.create(
        "game-5",
        new NewGame(GameFormat.ELIMINATION, false, false, "a", "b", panel),
        settings,
        TestGames.ids("x"),
        SK,
        T0,
        TestGames.rules());
  }

  private static Instant at(double seconds) {
    return T0.plusMillis(Math.round(seconds * 1000));
  }

  private Recorded clock(
      ClockActionKind action, long shownMs, @Nullable Long amountMs, Instant at) {
    return game.recordClockAction(
        new NewClockAction(id(), Timer.MAIN, null, action, shownMs, amountMs, null), SK, at);
  }

  private Recorded medical(Side side, ClockActionKind action, long shownMs, Instant at) {
    return game.recordClockAction(
        new NewClockAction(id(), Timer.MEDICAL, side, action, shownMs, null, null), SK, at);
  }

  private Recorded score(Side side, ScoreLevel level, @Nullable Long clockRemainingMs, Instant at) {
    return game.recordScore(
        new NewScore(id(), side, level, ScoreSource.JUDGES, null, clockRemainingMs), SK, at);
  }

  private Recorded penalty(Side side, PenaltyLevel level, Instant at) {
    return game.recordPenalty(new NewPenalty(id(), side, level, null, null, null), SK, at);
  }

  private Recorded result(Outcome outcome, @Nullable Side winner, ResultReason reason, Instant at) {
    return game.recordResult(new NewResult(id(), outcome, winner, reason, null, false), SK, at);
  }

  private Recorded cancel(String targetId) {
    return game.recordAmendment(
        new NewAmendment(id(), AmendmentKind.CANCEL, targetId, null), SK, T0);
  }

  private String lastId() {
    return "entry-" + next;
  }

  private void start() {
    clock(ClockActionKind.START, 120_000, null, T0);
  }

  /** Reached through entries only, as a game reaches it. */
  private void bring(GameStatus status) {
    if (status == GameStatus.FIGHTING || status == GameStatus.TIME_UP) {
      start();
    }
    if (status == GameStatus.TIME_UP) {
      clock(ClockActionKind.TIME_UP, 0, null, at(120));
    }
    if (status == GameStatus.DECIDED || status == GameStatus.APPROVED) {
      result(Outcome.WIN, Side.AKA, ResultReason.KIKEN, T0);
    }
    if (status == GameStatus.APPROVED) {
      change(StatusChangeKind.APPROVE, null, ActingRole.SCOREKEEPER);
    }
    if (status == GameStatus.VOIDED) {
      change(StatusChangeKind.VOID, "never fought", ActingRole.ADMIN);
    }
    assertThat(game.state(T0).status()).isEqualTo(status);
  }

  private Recorded change(StatusChangeKind kind, @Nullable String reason, ActingRole role) {
    return game.recordStatusChange(new NewStatusChange(id(), kind, reason), role, SK, T0);
  }

  /** An action of each kind, taken just after the status was reached, raising nothing else. */
  private Recorded act(EntryKind kind, GameStatus status) {
    Instant at = status == GameStatus.TIME_UP ? at(120.5) : at(1);
    return switch (kind) {
      case SCORE -> score(Side.AKA, ScoreLevel.YUKO, null, at);
      case PENALTY -> penalty(Side.AO, PenaltyLevel.CHUI, at);
      case CLOCK_ACTION -> medical(Side.AKA, ClockActionKind.START, 180_000, at);
      case SENSHU_RECORD ->
          game.recordSenshu(
              new NewSenshuRecord(id(), Side.AKA, SenshuRecordKind.AWARDED, null, null, null),
              SK,
              at);
      case AMENDMENT ->
          game.recordAmendment(
              new NewAmendment(id(), AmendmentKind.ACKNOWLEDGE, "created-1", null), SK, at);
      case ASSIGNMENT ->
          game.recordAssignment(
              new NewAssignment(
                  id(), AssignmentKind.PANEL_ADD, null, null, "referee-2", PanelRole.JUDGE),
              SK,
              at);
      case SETTINGS_CHANGE -> game.changeSettings(newSettings(100_000), T0);
      case RESULT -> agreeingResult(status, at);
      case APPROVE -> change(StatusChangeKind.APPROVE, null, ActingRole.SCOREKEEPER);
      case REOPEN -> change(StatusChangeKind.REOPEN, "protest accepted", ActingRole.ADMIN);
      case VOID -> change(StatusChangeKind.VOID, "protest accepted", ActingRole.ADMIN);
    };
  }

  /**
   * A result the rules agree with, so the matrix shows only what the status raises: the suggestion
   * when there is one, KIKEN when there is none. Before the start, POINTS, which the rules cannot
   * agree with either.
   */
  private Recorded agreeingResult(GameStatus status, Instant at) {
    SuggestedResult suggested = game.state(T0).suggested();
    if (suggested != null) {
      Side winner = suggested.outcome() == Outcome.WIN ? Side.AO : null;
      return game.recordResult(
          new NewResult(
              id(),
              suggested.outcome(),
              suggested.winner() == null ? winner : suggested.winner(),
              suggested.reason(),
              null,
              suggested.bothDisqualified()),
          SK,
          at);
    }
    return result(
        Outcome.WIN,
        Side.AO,
        status == GameStatus.NOT_STARTED ? ResultReason.POINTS : ResultReason.KIKEN,
        at);
  }

  private static NewSettings newSettings(long durationMs) {
    Settings defaults = TestGames.settings();
    return new NewSettings(
        durationMs,
        defaults.durationsOfferedMs(),
        defaults.pointValues(),
        defaults.leadToWin(),
        defaults.finalWindowMs(),
        defaults.lateScoreWindowMs(),
        defaults.chuiLimit(),
        defaults.roundRobinForfeitPoints(),
        defaults.addTimeStepsMs(),
        defaults.medicalTimeMs(),
        defaults.timeShownToleranceMs());
  }

  /** The planning record's status matrix, row by row: applied, applied with a warning, refused. */
  @ParameterizedTest(name = "{0} while {1}: {2}")
  @CsvSource({
    "SCORE, NOT_STARTED, SCORE_BEFORE_START",
    "SCORE, FIGHTING, APPLIED",
    "SCORE, TIME_UP, APPLIED",
    "SCORE, DECIDED, SCORE_AFTER_RESULT",
    "PENALTY, NOT_STARTED, APPLIED",
    "PENALTY, FIGHTING, APPLIED",
    "PENALTY, TIME_UP, APPLIED",
    "PENALTY, DECIDED, APPLIED",
    "CLOCK_ACTION, NOT_STARTED, APPLIED",
    "CLOCK_ACTION, FIGHTING, APPLIED",
    "CLOCK_ACTION, TIME_UP, APPLIED",
    "CLOCK_ACTION, DECIDED, CLOCK_ACTION_AFTER_RESULT",
    "SENSHU_RECORD, NOT_STARTED, SENSHU_BEFORE_START",
    "SENSHU_RECORD, FIGHTING, APPLIED",
    "SENSHU_RECORD, TIME_UP, APPLIED",
    "SENSHU_RECORD, DECIDED, SENSHU_AFTER_RESULT",
    "AMENDMENT, NOT_STARTED, APPLIED",
    "AMENDMENT, FIGHTING, APPLIED",
    "AMENDMENT, TIME_UP, APPLIED",
    "AMENDMENT, DECIDED, APPLIED",
    "ASSIGNMENT, NOT_STARTED, APPLIED",
    "ASSIGNMENT, FIGHTING, ASSIGNMENT_AFTER_START",
    "ASSIGNMENT, TIME_UP, ASSIGNMENT_AFTER_START",
    "ASSIGNMENT, DECIDED, ASSIGNMENT_AFTER_START",
    "SETTINGS_CHANGE, NOT_STARTED, APPLIED",
    "SETTINGS_CHANGE, FIGHTING, REFUSED",
    "SETTINGS_CHANGE, TIME_UP, REFUSED",
    "SETTINGS_CHANGE, DECIDED, REFUSED",
    "RESULT, NOT_STARTED, RESULT_BEFORE_START RESULT_DIFFERS_FROM_SUGGESTION",
    "RESULT, FIGHTING, APPLIED",
    "RESULT, TIME_UP, APPLIED",
    "RESULT, DECIDED, RESULT_WHILE_DECIDED",
    "SCORE, APPROVED, REFUSED",
    "SCORE, VOIDED, REFUSED",
    "PENALTY, APPROVED, REFUSED",
    "PENALTY, VOIDED, REFUSED",
    "CLOCK_ACTION, APPROVED, REFUSED",
    "CLOCK_ACTION, VOIDED, REFUSED",
    "SENSHU_RECORD, APPROVED, REFUSED",
    "SENSHU_RECORD, VOIDED, REFUSED",
    "AMENDMENT, APPROVED, REFUSED",
    "AMENDMENT, VOIDED, REFUSED",
    "ASSIGNMENT, APPROVED, REFUSED",
    "ASSIGNMENT, VOIDED, REFUSED",
    "SETTINGS_CHANGE, APPROVED, REFUSED",
    "SETTINGS_CHANGE, VOIDED, REFUSED",
    "RESULT, APPROVED, REFUSED",
    "RESULT, VOIDED, REFUSED",
    "APPROVE, NOT_STARTED, REFUSED",
    "APPROVE, FIGHTING, REFUSED",
    "APPROVE, TIME_UP, REFUSED",
    "APPROVE, DECIDED, APPLIED",
    "APPROVE, APPROVED, REFUSED",
    "APPROVE, VOIDED, REFUSED",
    "REOPEN, NOT_STARTED, REFUSED",
    "REOPEN, FIGHTING, REFUSED",
    "REOPEN, TIME_UP, REFUSED",
    "REOPEN, DECIDED, APPLIED",
    "REOPEN, APPROVED, APPLIED",
    "REOPEN, VOIDED, REFUSED",
    "VOID, NOT_STARTED, APPLIED",
    "VOID, FIGHTING, APPLIED",
    "VOID, TIME_UP, APPLIED",
    "VOID, DECIDED, APPLIED",
    "VOID, APPROVED, APPLIED",
    "VOID, VOIDED, REFUSED"
  })
  void statusMatrix(EntryKind kind, GameStatus status, String expected) {
    bring(status);
    int entries = game.entriesInOrder().size();

    if (expected.equals("REFUSED")) {
      assertThatThrownBy(() -> act(kind, status)).isInstanceOf(ActionRefusedException.class);
      assertThat(game.entriesInOrder()).hasSize(entries);
      return;
    }
    Recorded recorded = act(kind, status);

    List<Warning> warnings =
        expected.equals("APPLIED")
            ? List.of()
            : Stream.of(expected.split(" ")).map(Warning::valueOf).toList();
    assertThat(recorded.raisedWarnings()).isEqualTo(warnings);
    assertThat(recorded.replayed()).isFalse();
    if (kind != EntryKind.SETTINGS_CHANGE) {
      Entry stored = game.entriesInOrder().getLast().entry();
      assertThat(stored.id()).isEqualTo(lastId());
      assertThat(stored.meta().raisedWarnings()).isEqualTo(warnings);
    }
  }

  /** The matrix as code holds every status the game has, so no cell is left to a default. */
  @ParameterizedTest
  @EnumSource(EntryKind.class)
  void everyKind_hasCellForEveryStatus(EntryKind kind) {
    for (GameStatus status : GameStatus.values()) {
      assertThat(kind.admission(status)).isNotNull();
    }
  }

  @ParameterizedTest
  @EnumSource(
      value = ResultReason.class,
      names = {"KIKEN", "SHIKKAKU"})
  void resultBeforeTheStart_forAnAbsentOrDisqualifiedAthlete_raisesNothing(ResultReason reason) {
    assertThat(result(Outcome.WIN, Side.AO, reason, T0).raisedWarnings()).isEmpty();
    assertThat(game.state(T0).status()).isEqualTo(GameStatus.DECIDED);
  }

  @Nested
  class Clock {

    @Test
    void start_runsTheClock_keepsTheTime_andOpensAnExchange() {
      start();

      GameState state = game.state(T0);
      assertThat(state.mainClock().running()).isTrue();
      assertThat(state.mainClock().remainingAt(T0)).isEqualTo(120_000);
      assertThat(state.mainClock().remainingAt(at(10))).isEqualTo(110_000);
      assertThat(state.exchange()).isEqualTo(1);
      assertThat(state.status()).isEqualTo(GameStatus.FIGHTING);
    }

    @Test
    void pause_stopsAtTheTimeShown_andKeepsTheExchange() {
      start();
      clock(ClockActionKind.PAUSE, 110_200, null, at(10));

      GameState state = game.state(T0);
      assertThat(state.mainClock().running()).isFalse();
      assertThat(state.mainClock().remainingAt(at(60))).isEqualTo(110_200);
      assertThat(state.exchange()).isEqualTo(1);
    }

    @Test
    void restart_pausesAtTheStartingDuration_andKeepsTheExchange() {
      start();
      clock(ClockActionKind.RESTART, 110_000, null, at(10));

      GameState state = game.state(T0);
      assertThat(state.mainClock().running()).isFalse();
      assertThat(state.mainClock().remainingAt(at(60))).isEqualTo(120_000);
      assertThat(state.exchange()).isEqualTo(1);
    }

    @Test
    void addTime_keepsTheRunState_andAddsTheAmount() {
      start();
      clock(ClockActionKind.ADD_TIME, 110_000, 10_000L, at(10));

      GameState state = game.state(T0);
      assertThat(state.mainClock().running()).isTrue();
      assertThat(state.mainClock().remainingAt(at(10))).isEqualTo(120_000);
      assertThat(state.exchange()).isEqualTo(1);
    }

    @Test
    void setTime_pausesAtTheAmount_andKeepsTheExchange() {
      start();
      clock(ClockActionKind.SET_TIME, 110_000, 50_000L, at(10));

      GameState state = game.state(T0);
      assertThat(state.mainClock().running()).isFalse();
      assertThat(state.mainClock().remainingAt(at(60))).isEqualTo(50_000);
      assertThat(state.exchange()).isEqualTo(1);
    }

    @Test
    void timeUp_pausesAtZero_andNeverEndsTheGame() {
      start();
      clock(ClockActionKind.TIME_UP, 0, null, at(120));

      GameState state = game.state(T0);
      assertThat(state.mainClock().running()).isFalse();
      assertThat(state.mainClock().remainingAt(at(130))).isZero();
      assertThat(state.exchange()).isEqualTo(1);
      assertThat(state.status()).isEqualTo(GameStatus.TIME_UP);
      assertThat(state.currentResult()).isNull();
    }

    @Test
    void secondTimeUp_isRecordedAndChangesNothing() {
      start();
      clock(ClockActionKind.TIME_UP, 0, null, at(120));
      GameState before = game.state(T0);

      Recorded second = clock(ClockActionKind.TIME_UP, 0, null, at(125));

      GameState after = game.state(T0);
      assertThat(second.raisedWarnings()).isEmpty();
      assertThat(game.clockActions()).hasSize(3);
      assertThat(after.status()).isEqualTo(GameStatus.TIME_UP);
      assertThat(after.timeUpAt()).isEqualTo(before.timeUpAt());
      assertThat(after.mainClock().remainingAt(at(130))).isZero();
      assertThat(after.exchange()).isEqualTo(before.exchange());
    }

    @ParameterizedTest
    @CsvSource({"ADD_TIME, 10000", "RESTART, ", "SET_TIME, 30000"})
    void timePutBackAfterZero_returnsToFighting(ClockActionKind action, @Nullable Long amount) {
      start();
      clock(ClockActionKind.TIME_UP, 0, null, at(120));

      clock(action, 0, amount, at(130));

      assertThat(game.state(T0).status()).isEqualTo(GameStatus.FIGHTING);
      assertThat(game.state(T0).timeUpAt()).isNull();
    }

    /**
     * A START at 0:00, such as a late double tap at the buzzer, is recorded with a warning. The
     * clock stays stopped at zero and no exchange opens, so a later score takes the last one.
     */
    @Test
    void startAfterTimeUp_isRecordedWithWarning_andChangesNothing() {
      start();
      clock(ClockActionKind.TIME_UP, 0, null, at(120));

      Recorded late = clock(ClockActionKind.START, 0, null, at(121));

      assertThat(late.raisedWarnings()).containsExactly(Warning.START_AFTER_TIME_UP);
      assertThat(game.entriesInOrder().getLast().entry().meta().raisedWarnings())
          .containsExactly(Warning.START_AFTER_TIME_UP);
      assertStoppedAtZeroInTheFirstExchange(at(120));
    }

    /** The scorekeeper's tap at 0:00 meets a clock the server ran out, with no TIME_UP sent. */
    @Test
    void startAfterDerivedTimeUp_isRecordedWithWarning_andChangesNothing() {
      start();

      Recorded late = clock(ClockActionKind.START, 0, null, at(125));

      assertThat(late.raisedWarnings()).containsExactly(Warning.START_AFTER_TIME_UP);
      assertStoppedAtZeroInTheFirstExchange(at(120));
    }

    private void assertStoppedAtZeroInTheFirstExchange(Instant timeUpAt) {
      GameState state = game.state(at(130));
      assertThat(state.status()).isEqualTo(GameStatus.TIME_UP);
      assertThat(state.timeUpAt()).isEqualTo(timeUpAt);
      assertThat(state.mainClock().running()).isFalse();
      assertThat(state.mainClock().remainingAt(at(130))).isZero();
      assertThat(state.exchange()).isEqualTo(1);
      score(Side.AKA, ScoreLevel.YUKO, null, at(130));
      assertThat(((Score) game.entriesInOrder().getLast().entry()).exchange()).isEqualTo(1);
    }

    /** Time put back after a START at 0:00 leaves the clock stopped until the next START. */
    @ParameterizedTest
    @CsvSource({"ADD_TIME, 10000", "RESTART, ", "SET_TIME, 30000"})
    void timePutBackAfterStartAtZero_returnsToFighting_withTheClockStopped(
        ClockActionKind action, @Nullable Long amount) {
      start();
      clock(ClockActionKind.TIME_UP, 0, null, at(120));
      clock(ClockActionKind.START, 0, null, at(121));

      clock(action, 0, amount, at(130));

      GameState state = game.state(at(140));
      assertThat(state.status()).isEqualTo(GameStatus.FIGHTING);
      assertThat(state.timeUpAt()).isNull();
      assertThat(state.mainClock().running()).isFalse();
      assertThat(state.exchange()).isEqualTo(1);
      clock(ClockActionKind.START, state.mainClock().remainingAt(at(140)), null, at(140));
      assertThat(game.state(at(140)).exchange()).isEqualTo(2);
    }

    /** A START on a clock already running, such as a double tap, opens no new exchange. */
    @Test
    void startWhileRunning_opensNoExchange() {
      start();
      clock(ClockActionKind.START, 119_000, null, at(1));

      assertThat(game.state(T0).exchange()).isEqualTo(1);
      clock(ClockActionKind.PAUSE, 110_000, null, at(10));
      clock(ClockActionKind.START, 110_000, null, at(20));
      assertThat(game.state(T0).exchange()).isEqualTo(2);
    }

    /** Setting the clock to zero puts no time back, so the game stays TIME_UP. */
    @Test
    void setTimeToZero_afterZero_staysTimeUp() {
      start();
      clock(ClockActionKind.TIME_UP, 0, null, at(120));

      clock(ClockActionKind.SET_TIME, 0, 0L, at(125));

      assertThat(game.state(T0).status()).isEqualTo(GameStatus.TIME_UP);
      assertThat(game.state(T0).timeUpAt()).isEqualTo(at(120));
    }

    /** Only a result ends a game: no clock action takes it out of FIGHTING or TIME_UP. */
    @ParameterizedTest
    @EnumSource(ClockActionKind.class)
    void noClockAction_endsTheGame(ClockActionKind action) {
      start();
      clock(action, 119_000, action.hasAmount() ? 5_000L : null, at(1));

      assertThat(game.state(T0).status()).isNotEqualTo(GameStatus.DECIDED);
      assertThat(game.state(T0).currentResult()).isNull();
    }

    @Test
    void onlyResult_decidesTheGame() {
      start();
      clock(ClockActionKind.TIME_UP, 0, null, at(120));

      result(Outcome.WIN, Side.AKA, ResultReason.HANTEI, at(130));

      assertThat(game.state(T0).status()).isEqualTo(GameStatus.DECIDED);
    }

    @Test
    void medicalTimer_runsPerSide_withoutTouchingStatusOrExchange() {
      start();
      clock(ClockActionKind.PAUSE, 110_000, null, at(10));
      medical(Side.AO, ClockActionKind.START, 180_000, at(11));
      medical(Side.AO, ClockActionKind.TIME_UP, 0, at(191));

      GameState state = game.state(T0);
      assertThat(state.status()).isEqualTo(GameStatus.FIGHTING);
      assertThat(state.exchange()).isEqualTo(1);
      assertThat(state.medicalClock(Side.AO).remainingAt(at(200))).isZero();
      assertThat(state.medicalClock(Side.AKA).remainingAt(at(200))).isEqualTo(180_000);
      assertThat(state.mainClock().remainingAt(at(200))).isEqualTo(110_000);
    }

    @Test
    void medicalTimerWithoutSide_orMainClockWithSide_isRefused() {
      assertThatThrownBy(() ->
              game.recordClockAction(
                  new NewClockAction(
                      id(), Timer.MEDICAL, null, ClockActionKind.START, 0, null, null),
                  SK,
                  T0))
          .isInstanceOf(InvalidGameRequestException.class);
      assertThatThrownBy(() ->
              game.recordClockAction(
                  new NewClockAction(
                      id(), Timer.MAIN, Side.AKA, ClockActionKind.START, 0, null, null),
                  SK,
                  T0))
          .isInstanceOf(InvalidGameRequestException.class);
    }

    @Test
    void addOrSetTime_withoutAnAmount_isRefused() {
      assertThatThrownBy(() -> clock(ClockActionKind.ADD_TIME, 120_000, null, T0))
          .isInstanceOf(InvalidGameRequestException.class);
      assertThatThrownBy(() -> clock(ClockActionKind.SET_TIME, 120_000, null, T0))
          .isInstanceOf(InvalidGameRequestException.class);
      assertThatThrownBy(() -> clock(ClockActionKind.ADD_TIME, 120_000, 0L, T0))
          .isInstanceOf(InvalidGameRequestException.class);
      assertThat(game.clockActions()).isEmpty();
    }
  }

  /**
   * A PAUSE of a running clock keeps the time shown from the derived time less the tolerance up to
   * the smaller of the derived time plus the pause delay limit and the time the clock last started
   * with. Outside that, the derived time stands and it warns. Defaults: 1 s each. Here the clock
   * started with 120 s at T0, so 110 s is derived at 10 s.
   */
  @Nested
  class PauseBound {

    private static Settings withPauseDelayLimit(@Nullable Long limitMs) {
      Settings defaults = TestGames.settings();
      return new Settings(
          defaults.durationMs(),
          defaults.durationsOfferedMs(),
          defaults.pointValues(),
          defaults.leadToWin(),
          defaults.finalWindowMs(),
          defaults.lateScoreWindowMs(),
          defaults.chuiLimit(),
          defaults.roundRobinForfeitPoints(),
          defaults.addTimeStepsMs(),
          defaults.medicalTimeMs(),
          defaults.timeShownToleranceMs(),
          limitMs,
          defaults.panelLimit(),
          defaults.rulebookVersion());
    }

    private static Recorded pause(KumiteGame on, long shownMs, Instant at) {
      return on.recordClockAction(
          new NewClockAction("pause", Timer.MAIN, null, ClockActionKind.PAUSE, shownMs, null, null),
          SK,
          at);
    }

    private static KumiteGame startedWith(Settings settings) {
      KumiteGame started = created(panelOf(1), settings);
      started.recordClockAction(
          new NewClockAction("start", Timer.MAIN, null, ClockActionKind.START, 120_000, null, null),
          SK,
          T0);
      return started;
    }

    @ParameterizedTest(name = "{0} ms shown")
    @CsvSource({"109000", "109500", "110000", "110800", "111000"})
    void inRange_keepsTheTimeShown_withNoWarning(long shownMs) {
      start();

      Recorded paused = clock(ClockActionKind.PAUSE, shownMs, null, at(10));

      assertThat(paused.raisedWarnings()).isEmpty();
      assertThat(game.state(T0).mainClock().running()).isFalse();
      assertThat(game.state(T0).mainClock().remainingAt(at(60))).isEqualTo(shownMs);
    }

    /** Above derived plus the limit, or below derived less the tolerance. */
    @ParameterizedTest(name = "{0} ms shown")
    @CsvSource({"111001", "119000", "108999", "100000"})
    void outOfRange_stopsAtTheDerivedTime_andWarns(long shownMs) {
      start();

      Recorded paused = clock(ClockActionKind.PAUSE, shownMs, null, at(10));

      assertThat(paused.raisedWarnings()).containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
      assertThat(game.clockActions().getLast().meta().raisedWarnings())
          .containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
      assertThat(game.state(T0).mainClock().running()).isFalse();
      assertThat(game.state(T0).mainClock().remainingAt(at(60))).isEqualTo(110_000);
      // The entry keeps what the screen showed: only the derived clock is bounded.
      assertThat(game.clockActions().getLast().timeShownMs()).isEqualTo(shownMs);
    }

    /** Never more than the clock had when it started, even within the limit of the derived time. */
    @Test
    void aboveTheTimeAtTheStart_stopsAtTheDerivedTime_andWarns() {
      start();

      Recorded paused = clock(ClockActionKind.PAUSE, 120_200, null, at(0.5));

      assertThat(paused.raisedWarnings()).containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
      assertThat(game.state(T0).mainClock().remainingAt(at(60))).isEqualTo(119_500);
    }

    @Test
    void theTimeAtTheStart_isKept() {
      start();

      assertThat(clock(ClockActionKind.PAUSE, 120_000, null, at(0.5)).raisedWarnings()).isEmpty();
      assertThat(game.state(T0).mainClock().remainingAt(at(60))).isEqualTo(120_000);
    }

    /**
     * Past zero, within the tolerance, the limit counts from where the clock would be: a PAUSE half
     * a second late keeps at most the half second the limit has left, and puts no more time back.
     */
    @ParameterizedTest(name = "{0} ms shown")
    @CsvSource({"500, 500", "600, 0"})
    void justAfterTheClockRanOut_keepsOnlyWhatTheLimitCovers(long shownMs, long keptMs) {
      start();

      Recorded paused = clock(ClockActionKind.PAUSE, shownMs, null, at(120.5));

      assertThat(paused.raisedWarnings().contains(Warning.TIME_SHOWN_OUT_OF_TOLERANCE))
          .isEqualTo(keptMs != shownMs);
      assertThat(game.state(at(130)).mainClock().remainingAt(at(130))).isEqualTo(keptMs);
      assertThat(game.state(at(130)).status()).isEqualTo(GameStatus.FIGHTING);
    }

    /** Later than the tolerance, the clock ran out at zero before the PAUSE: it keeps nothing. */
    @Test
    void laterThanTheTolerancePastZero_findsTheClockRunOut() {
      start();

      assertThat(clock(ClockActionKind.PAUSE, 300, null, at(121.5)).raisedWarnings()).isEmpty();
      assertThat(game.state(at(130)).mainClock().remainingAt(at(130))).isZero();
      assertThat(game.state(at(130)).status()).isEqualTo(GameStatus.TIME_UP);
    }

    /** A screen that shows zero long after the clock ran out agrees with it: no warning. */
    @Test
    void longAfterTheClockRanOut_zeroShown_isKept_withNoWarning() {
      start();

      assertThat(clock(ClockActionKind.PAUSE, 0, null, at(135)).raisedWarnings()).isEmpty();
      assertThat(game.state(T0).mainClock().running()).isFalse();
      assertThat(game.state(T0).mainClock().remainingAt(at(140))).isZero();
    }

    /** A limit as large as configuration admits still bounds a PAUSE by the time at the start. */
    @Test
    void hugeLimit_isBoundedByTheTimeLeftAtTheLastAction() {
      KumiteGame kept = startedWith(withPauseDelayLimit(Long.MAX_VALUE));
      assertThat(pause(kept, 120_000, at(10)).raisedWarnings()).isEmpty();
      assertThat(kept.state(T0).mainClock().remainingAt(at(60))).isEqualTo(120_000);

      KumiteGame capped = startedWith(withPauseDelayLimit(Long.MAX_VALUE));
      assertThat(pause(capped, 120_001, at(10)).raisedWarnings())
          .containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
      assertThat(capped.state(T0).mainClock().remainingAt(at(60))).isEqualTo(110_000);
    }

    @ParameterizedTest(name = "{0} ms shown")
    @CsvSource({"0", "110000", "9223372036854775807"})
    void isNeverRefused_andAlwaysStopsTheClock(long shownMs) {
      start();

      clock(ClockActionKind.PAUSE, shownMs, null, at(10));

      assertThat(game.clockActions()).hasSize(2);
      assertThat(game.state(T0).mainClock().running()).isFalse();
      assertThat(game.state(T0).mainClock().remainingAt(at(60))).isLessThanOrEqualTo(110_000);
    }

    /** A hosted deployment raises the limit: 2.5 s above derived is kept, though past tolerance. */
    @Test
    void raisedLimit_keepsLaterPause_withNoWarning() {
      KumiteGame hosted = startedWith(withPauseDelayLimit(3_000L));

      assertThat(pause(hosted, 112_500, at(10)).raisedWarnings()).isEmpty();
      assertThat(hosted.state(T0).mainClock().remainingAt(at(60))).isEqualTo(112_500);
      assertThat(pause(hosted, 112_500, at(20)).raisedWarnings()).isEmpty();
    }

    @Test
    void limitOfZero_keepsNothingAboveTheDerivedTime() {
      KumiteGame strict = startedWith(withPauseDelayLimit(0L));

      assertThat(pause(strict, 110_001, at(10)).raisedWarnings())
          .containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
      assertThat(strict.state(T0).mainClock().remainingAt(at(60))).isEqualTo(110_000);
    }

    /** A game created before the limit existed keeps the time shown, as it always did. */
    @Test
    void gameWithNoLimit_keepsTheTimeShown_andWarnsOutsideTheTolerance() {
      KumiteGame older = startedWith(withPauseDelayLimit(null));

      assertThat(pause(older, 115_000, at(10)).raisedWarnings())
          .containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
      assertThat(older.state(T0).mainClock().remainingAt(at(60))).isEqualTo(115_000);
    }

    @Test
    void medicalTimer_isBoundTheSameWay() {
      medical(Side.AKA, ClockActionKind.START, 180_000, T0);

      Recorded paused = medical(Side.AKA, ClockActionKind.PAUSE, 175_000, at(10));

      assertThat(paused.raisedWarnings()).containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
      assertThat(game.state(T0).medicalClock(Side.AKA).remainingAt(at(60))).isEqualTo(170_000);
    }

    /**
     * A START on a running clock, such as a double tap, takes the time left when it reached the
     * server, so a PAUSE right after it is bound by that time, late as it is.
     */
    @Test
    void afterStartOfRunningClock_isBoundByTheTimeLeftAtThatStart() {
      start();
      clock(ClockActionKind.START, 115_000, null, at(5.8));

      Recorded paused = clock(ClockActionKind.PAUSE, 114_900, null, at(5.9));

      assertThat(paused.raisedWarnings()).containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
      assertThat(game.state(T0).mainClock().remainingAt(at(60))).isEqualTo(114_100);
    }

    /** Time added to a running clock counts from the ADD_TIME, so a PAUSE may keep all of it. */
    @Test
    void afterTimeAddedToRunningClock_isBoundByTheTimeLeftThen() {
      start();
      clock(ClockActionKind.ADD_TIME, 110_000, 10_000L, at(10));

      assertThat(clock(ClockActionKind.PAUSE, 120_000, null, at(10.5)).raisedWarnings()).isEmpty();
      assertThat(game.state(T0).mainClock().remainingAt(at(60))).isEqualTo(120_000);
      assertThat(clock(ClockActionKind.START, 120_000, null, at(20)).raisedWarnings()).isEmpty();
      assertThat(clock(ClockActionKind.PAUSE, 120_300, null, at(20.5)).raisedWarnings())
          .containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
      assertThat(game.state(T0).mainClock().remainingAt(at(60))).isEqualTo(119_500);
    }

    /** A paused clock takes no time from a PAUSE, so the tolerance alone decides the warning. */
    @Test
    void pauseOfPausedClock_keepsItsTime() {
      start();
      clock(ClockActionKind.PAUSE, 110_000, null, at(10));

      assertThat(clock(ClockActionKind.PAUSE, 110_900, null, at(20)).raisedWarnings()).isEmpty();
      assertThat(clock(ClockActionKind.PAUSE, 115_000, null, at(30)).raisedWarnings())
          .containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
      assertThat(game.state(T0).mainClock().remainingAt(at(60))).isEqualTo(110_000);
    }
  }

  /**
   * A running clock that passes zero reads as time up, at its zero instant, with no TIME_UP sent
   * and nothing written. An entry finds it run out only later than the time-shown tolerance after
   * zero, 1 s here. The clock started with 120 s at T0, so zero is at 120 s.
   */
  @Nested
  class DerivedTimeUp {

    @Test
    void runningClock_readsAsTimeUpAfterZero_withTheSuggestion() {
      start();
      score(Side.AKA, ScoreLevel.WAZA_ARI, null, at(10));

      GameState atZero = game.state(at(120));
      assertThat(atZero.status()).isEqualTo(GameStatus.FIGHTING);
      assertThat(atZero.suggested()).isNull();

      GameState after = game.state(at(120.001));
      assertThat(after.status()).isEqualTo(GameStatus.TIME_UP);
      assertThat(after.timeUpAt()).isEqualTo(at(120));
      assertThat(after.suggested()).isEqualTo(SuggestedResult.win(Side.AKA, ResultReason.POINTS));
      assertThat(after.mainClock().running()).isFalse();
      assertThat(after.mainClock().remainingAt(at(130))).isZero();
      assertThat(game.clockActions()).hasSize(1);
    }

    @Test
    void stoppedClock_neverRunsOut() {
      start();
      clock(ClockActionKind.PAUSE, 110_000, null, at(10));
      medical(Side.AKA, ClockActionKind.START, 180_000, at(11));

      assertThat(game.state(at(500)).status()).isEqualTo(GameStatus.FIGHTING);
      assertThat(game.isPastZero(at(500))).isFalse();
    }

    /** The late-score window counts from the zero itself, whatever reached the server after it. */
    @ParameterizedTest(name = "a score at {0} s")
    @CsvSource({"121.4, false", "121.6, true", "125, true"})
    void lateEntry_findsTheTimeUpBeforeIt_atTheZero(double seconds, boolean late) {
      start();

      Recorded scored = score(Side.AKA, ScoreLevel.YUKO, null, at(seconds));

      assertThat(scored.raisedWarnings().contains(Warning.SCORE_AFTER_LATE_SCORE_WINDOW))
          .isEqualTo(late);
      assertThat(game.scores(Side.AKA).getFirst().meta().raisedWarnings())
          .isEqualTo(scored.raisedWarnings());
      GameState state = game.state(at(seconds));
      assertThat(state.status()).isEqualTo(GameStatus.TIME_UP);
      assertThat(state.timeUpAt()).isEqualTo(at(120));
      assertThat(state.exchange()).isEqualTo(1);
    }

    /**
     * Within the tolerance the clock still runs, so a PAUSE taken on screen just before zero that
     * arrives just after it stops the clock, and the game fights on. At the tolerance exactly too.
     */
    @ParameterizedTest(name = "{1} ms shown at {0} s")
    @CsvSource({"120.5, 300", "121, 0"})
    void pauseWithinTheTolerance_isNotTimeUp(double seconds, long shownMs) {
      start();

      assertThat(clock(ClockActionKind.PAUSE, shownMs, null, at(seconds)).raisedWarnings())
          .isEmpty();

      GameState state = game.state(at(130));
      assertThat(state.status()).isEqualTo(GameStatus.FIGHTING);
      assertThat(state.mainClock().remainingAt(at(130))).isEqualTo(shownMs);
      assertThat(state.timeUpAt()).isNull();
    }

    @Test
    void pauseJustBeyondTheTolerance_findsTheGameTimeUp() {
      start();

      clock(ClockActionKind.PAUSE, 0, null, at(121.001));

      assertThat(game.state(at(130)).status()).isEqualTo(GameStatus.TIME_UP);
    }

    /**
     * A read just after zero shows time up, and a PAUSE then arriving within the tolerance takes
     * the game back to FIGHTING, stopped where the screen stopped it.
     */
    @Test
    void readJustAfterZero_isTimeUp_untilPauseWithinTheTolerance() {
      start();
      assertThat(game.state(at(120.3)).status()).isEqualTo(GameStatus.TIME_UP);

      clock(ClockActionKind.PAUSE, 300, null, at(120.5));

      GameState state = game.state(at(120.6));
      assertThat(state.status()).isEqualTo(GameStatus.FIGHTING);
      assertThat(state.mainClock().remainingAt(at(130))).isEqualTo(300);
    }

    /** A screen's TIME_UP after the derived one is still recorded, and changes nothing. */
    @ParameterizedTest(name = "sent at {0} s")
    @CsvSource({"120.5", "125"})
    void timeUpSentAfterZero_isRecorded_andChangesNothing(double seconds) {
      start();
      score(Side.AKA, ScoreLevel.WAZA_ARI, null, at(10));
      GameState derived = game.state(at(seconds));

      Recorded sent = clock(ClockActionKind.TIME_UP, 0, null, at(seconds));

      GameState after = game.state(at(seconds));
      assertThat(sent.raisedWarnings()).isEmpty();
      assertThat(game.clockActions()).hasSize(2);
      assertThat(after.status()).isEqualTo(derived.status()).isEqualTo(GameStatus.TIME_UP);
      assertThat(after.timeUpAt()).isEqualTo(derived.timeUpAt()).isEqualTo(at(120));
      assertThat(after.suggested()).isEqualTo(derived.suggested());
      assertThat(after.mainClock().remainingAt(at(130))).isZero();
    }

    /** A screen whose clock ran fast sends TIME_UP before the derived zero: its instant stands. */
    @Test
    void timeUpSentBeforeZero_keepsItsOwnInstant() {
      start();

      clock(ClockActionKind.TIME_UP, 0, null, at(119.5));

      assertThat(game.state(at(130)).timeUpAt()).isEqualTo(at(119.5));
    }

    /**
     * While a result stands, the clock moves the status a reopen returns to, as a TIME_UP would.
     */
    @Test
    void whileDecided_reopenAfterZero_returnsToTimeUp() {
      start();
      result(Outcome.WIN, Side.AKA, ResultReason.KIKEN, at(10));

      game.recordStatusChange(
          new NewStatusChange(id(), StatusChangeKind.REOPEN, null),
          ActingRole.SCOREKEEPER,
          SK,
          at(125));

      GameState state = game.state(at(125));
      assertThat(state.status()).isEqualTo(GameStatus.TIME_UP);
      assertThat(state.timeUpAt()).isEqualTo(at(120));
    }

    /** Past zero from the zero on, until an entry holds the time up itself. */
    @Test
    void isPastZero_fromTheZero_untilAnEntryHoldsIt() {
      start();

      assertThat(game.isPastZero(at(120))).isFalse();
      assertThat(game.isPastZero(at(120.001))).isTrue();
      score(Side.AKA, ScoreLevel.YUKO, null, at(125));
      assertThat(game.isPastZero(at(130))).isFalse();
      assertThat(game.state(at(130)).status()).isEqualTo(GameStatus.TIME_UP);
    }
  }

  /** A main clock left running when the application stopped, paused at the restart. */
  @Nested
  class ClockLeftRunning {

    private static final String SYSTEM = "(system)";

    /** The restart, an hour on: long past the zero of any clock left running. */
    private static final Instant RESTART = T0.plusSeconds(3600);

    private Recorded pauseAtRestart() {
      return game.pauseClockLeftRunning(SYSTEM, RESTART);
    }

    @Test
    void runningClock_isPausedAtTheLastEntry_withTheTimeItHad() {
      start();
      score(Side.AKA, ScoreLevel.YUKO, null, at(30));
      assertThat(game.state(RESTART).status()).isEqualTo(GameStatus.TIME_UP);

      Recorded paused = pauseAtRestart();

      assertThat(paused.replayed()).isFalse();
      assertThat(paused.raisedWarnings()).containsExactly(Warning.CLOCK_INTERRUPTED);
      ClockAction pause = game.clockActions().getLast();
      assertThat(pause.id()).isEqualTo("recover-" + T0);
      assertThat(pause.action()).isEqualTo(ClockActionKind.PAUSE);
      assertThat(pause.timer()).isEqualTo(Timer.MAIN);
      assertThat(pause.timeShownMs()).isEqualTo(90_000);
      assertThat(pause.meta().recordedAt()).isEqualTo(at(30));
      assertThat(pause.meta().recordedBy()).isEqualTo(SYSTEM);
      assertThat(pause.meta().raisedWarnings()).containsExactly(Warning.CLOCK_INTERRUPTED);
      assertThat(pause.meta().order())
          .isEqualTo(game.scores(Side.AKA).getFirst().meta().order() + 1);
      GameState state = game.state(RESTART);
      assertThat(state.status()).isEqualTo(GameStatus.FIGHTING);
      assertThat(state.mainClock().running()).isFalse();
      assertThat(state.mainClock().remainingAt(RESTART)).isEqualTo(90_000);
    }

    @Test
    void secondCall_addsNothing() {
      start();
      pauseAtRestart();

      Recorded again = pauseAtRestart();

      assertThat(again.replayed()).isTrue();
      assertThat(again.raisedWarnings()).isEmpty();
      assertThat(game.clockActions()).hasSize(2);
    }

    /** The id names the instant the run began, which an ADD_TIME while running moves. */
    @Test
    void runAnchoredByAddTime_isPausedWithThatInstantInItsId() {
      start();
      clock(ClockActionKind.ADD_TIME, 100_000, 10_000L, at(20));

      pauseAtRestart();

      ClockAction pause = game.clockActions().getLast();
      assertThat(pause.id()).isEqualTo("recover-" + at(20));
      assertThat(pause.timeShownMs()).isEqualTo(110_000);
    }

    /** The clock moves the status a reopen returns to, so a decided game is paused too. */
    @Test
    void whileDecided_isPaused_andWarnsAsAnyClockActionThen() {
      start();
      result(Outcome.WIN, Side.AKA, ResultReason.KIKEN, at(10));

      Recorded paused = pauseAtRestart();

      assertThat(paused.raisedWarnings())
          .containsExactly(Warning.CLOCK_ACTION_AFTER_RESULT, Warning.CLOCK_INTERRUPTED);
      assertThat(game.state(RESTART).status()).isEqualTo(GameStatus.DECIDED);
      assertThat(game.clockActions().getLast().timeShownMs()).isEqualTo(110_000);
    }

    /** A final game stops its clocks, so one decided and approved mid-bout keeps them stopped. */
    @Test
    void approvedWhileTheClockRan_isLeftAsItIs() {
      start();
      result(Outcome.WIN, Side.AKA, ResultReason.KIKEN, at(10));
      game.recordStatusChange(
          new NewStatusChange(id(), StatusChangeKind.APPROVE, null),
          ActingRole.SCOREKEEPER,
          SK,
          at(20));

      assertNothingRecorded();
    }

    @Test
    void notStarted_isLeftAsItIs() {
      assertNothingRecorded();
    }

    @Test
    void pausedClock_isLeftAsItIs() {
      start();
      clock(ClockActionKind.PAUSE, 100_000, null, at(20));

      assertNothingRecorded();
    }

    @ParameterizedTest
    @EnumSource(
        value = GameStatus.class,
        names = {"TIME_UP", "APPROVED", "VOIDED"})
    void stoppedClock_isLeftAsItIs(GameStatus status) {
      bring(status);

      assertNothingRecorded();
    }

    /** At zero within the tolerance, the clock runs with nothing left: its time up stands. */
    @Test
    void clockAtZeroAtTheLastEntry_isLeftToRunOut() {
      start();
      score(Side.AKA, ScoreLevel.YUKO, null, at(120.5));

      assertNothingRecorded();
      assertThat(game.state(RESTART).status()).isEqualTo(GameStatus.TIME_UP);
    }

    /** Past the tolerance, the entry already found the clock run out. */
    @Test
    void clockRunOutBeforeTheLastEntry_isLeftAsItIs() {
      start();
      score(Side.AKA, ScoreLevel.YUKO, null, at(125));

      assertNothingRecorded();
    }

    /** An entry recorded since the application started is live: its clock keeps running. */
    @Test
    void lastEntryAtOrAfterTheStart_isLive() {
      start();

      assertThat(game.pauseClockLeftRunning(SYSTEM, T0).replayed()).isTrue();
      assertThat(game.clockActions()).hasSize(1);
      assertThat(game.pauseClockLeftRunning(SYSTEM, at(0.001)).replayed()).isFalse();
    }

    private void assertNothingRecorded() {
      int before = game.clockActions().size();

      Recorded nothing = pauseAtRestart();

      assertThat(nothing.replayed()).isTrue();
      assertThat(nothing.raisedWarnings()).isEmpty();
      assertThat(game.clockActions()).hasSize(before);
    }
  }

  @Nested
  class Warnings {

    @Test
    void timeShown_outsideTheTolerance_warns() {
      start();

      Recorded far = clock(ClockActionKind.PAUSE, 100_000, null, at(10));

      assertThat(far.raisedWarnings()).containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
      assertThat(game.clockActions().getLast().meta().raisedWarnings())
          .containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
    }

    @Test
    void timeShown_withinTheTolerance_raisesNothing() {
      start();

      assertThat(clock(ClockActionKind.PAUSE, 110_900, null, at(10)).raisedWarnings()).isEmpty();
    }

    @Test
    void clockRemaining_outsideTheTolerance_warns() {
      start();

      assertThat(score(Side.AKA, ScoreLevel.YUKO, 100_000L, at(10)).raisedWarnings())
          .containsExactly(Warning.CLOCK_REMAINING_OUT_OF_TOLERANCE);
      assertThat(score(Side.AKA, ScoreLevel.YUKO, 109_500L, at(10)).raisedWarnings()).isEmpty();
    }

    /** A video review names an earlier exchange, with the time of that exchange: not warned. */
    @Test
    void clockRemaining_ofEarlierExchange_isNotCheckedAgainstTheClockNow() {
      start();
      clock(ClockActionKind.PAUSE, 100_000, null, at(20));
      clock(ClockActionKind.START, 100_000, null, at(30));

      Recorded review =
          game.recordScore(
              new NewScore(
                  id(), Side.AO, ScoreLevel.WAZA_ARI, ScoreSource.VIDEO_REVIEW, 1, 115_000L),
              SK,
              at(40));
      Recorded current =
          game.recordScore(
              new NewScore(id(), Side.AO, ScoreLevel.YUKO, ScoreSource.JUDGES, 2, 115_000L),
              SK,
              at(40));

      assertThat(review.raisedWarnings()).isEmpty();
      assertThat(current.raisedWarnings())
          .containsExactly(Warning.CLOCK_REMAINING_OUT_OF_TOLERANCE);
    }

    @Test
    void scoreAfterTheLateScoreWindow_warns_andOneWithinItDoesNot() {
      start();
      clock(ClockActionKind.TIME_UP, 0, null, at(120));

      assertThat(score(Side.AKA, ScoreLevel.YUKO, null, at(121.4)).raisedWarnings()).isEmpty();
      assertThat(score(Side.AKA, ScoreLevel.YUKO, null, at(121.6)).raisedWarnings())
          .containsExactly(Warning.SCORE_AFTER_LATE_SCORE_WINDOW);
    }

    @Test
    void chuiPastTheLimit_warns_andCancelledOneDoesNotCount() {
      start();
      penalty(Side.AO, PenaltyLevel.CHUI, at(1));
      String cancelled = lastId();
      penalty(Side.AO, PenaltyLevel.CHUI, at(2));
      penalty(Side.AO, PenaltyLevel.CHUI, at(3));
      cancel(cancelled);

      assertThat(penalty(Side.AO, PenaltyLevel.CHUI, at(4)).raisedWarnings()).isEmpty();
      assertThat(penalty(Side.AO, PenaltyLevel.CHUI, at(5)).raisedWarnings())
          .containsExactly(Warning.CHUI_OVER_LIMIT);
      assertThat(game.state(T0).side(Side.AO).chuiCount()).isEqualTo(4);
    }

    @Test
    void hansoku_withNoHansokuChuiBefore_warns() {
      start();

      assertThat(penalty(Side.AKA, PenaltyLevel.HANSOKU, at(1)).raisedWarnings())
          .containsExactly(Warning.HANSOKU_WITHOUT_HANSOKU_CHUI);
      penalty(Side.AO, PenaltyLevel.HANSOKU_CHUI, at(2));
      assertThat(penalty(Side.AO, PenaltyLevel.HANSOKU, at(3)).raisedWarnings()).isEmpty();
    }

    /** The level is recorded as given: a skipped level is never refused. */
    @Test
    void penaltyLevel_isRecordedAsGiven() {
      start();
      penalty(Side.AKA, PenaltyLevel.SHIKKAKU, at(1));

      assertThat(game.penalties(Side.AKA).getFirst().level()).isEqualTo(PenaltyLevel.SHIKKAKU);
    }

    @ParameterizedTest
    @CsvSource({
      "ROUND_ROBIN, true, false, true",
      "ELIMINATION, false, true, true",
      "ELIMINATION, true, false, false",
      "ROUND_ROBIN, false, true, false"
    })
    void formatCombination_thatMakesNoSense_warns(
        GameFormat format, boolean medalGame, boolean extraGame, boolean warns) {
      KumiteGame created =
          KumiteGame.create(
              "game-2",
              TestGames.newGame(format, medalGame, extraGame),
              TestGames.settings(),
              TestGames.ids("created"),
              SK,
              T0,
              TestGames.rules());

      assertThat(created.state(T0).warnings())
          .isEqualTo(
              warns ? List.of(new GameWarning(Warning.FORMAT_COMBINATION, null)) : List.of());
    }
  }

  @Nested
  class Amendments {

    @Test
    void cancelledScore_leavesTheTotals() {
      start();
      score(Side.AKA, ScoreLevel.IPPON, null, at(1));
      String ippon = lastId();
      score(Side.AKA, ScoreLevel.WAZA_ARI, null, at(2));

      cancel(ippon);

      SideState aka = game.state(T0).side(Side.AKA);
      assertThat(aka.total()).isEqualTo(2);
      assertThat(aka.ipponCount()).isZero();
      assertThat(aka.wazaAriCount()).isEqualTo(1);
      assertThat(game.scores(Side.AKA)).hasSize(2);
      assertThat(game.state(T0).isCancelled(ippon)).isTrue();
    }

    @Test
    void cancelledPenalty_leavesTheCounts() {
      start();
      penalty(Side.AO, PenaltyLevel.CHUI, at(1));

      cancel(lastId());

      assertThat(game.state(T0).side(Side.AO).chuiCount()).isZero();
    }

    @Test
    void cancelOfMissingEntry_isRefused() {
      assertThatThrownBy(() -> cancel("nothing")).isInstanceOf(ActionRefusedException.class);
      assertThat(game.amendments()).isEmpty();
    }

    @Test
    void secondCancelOfTheSameTarget_isRefused() {
      start();
      score(Side.AKA, ScoreLevel.YUKO, null, at(1));
      String yuko = lastId();
      cancel(yuko);

      assertThatThrownBy(() -> cancel(yuko)).isInstanceOf(ActionRefusedException.class);
      assertThat(game.amendments()).hasSize(1);
    }

    @Test
    void cancelOfCancel_isRefused() {
      start();
      score(Side.AKA, ScoreLevel.YUKO, null, at(1));
      cancel(lastId());

      assertThatThrownBy(() -> cancel(lastId())).isInstanceOf(ActionRefusedException.class);
    }

    @Test
    void cancelOfWhatCannotBeCancelled_isRefused() {
      assertThatThrownBy(() -> cancel("created-1")).isInstanceOf(ActionRefusedException.class);
    }

    @Test
    void acknowledgeOfMissingEntry_isRefused_andOfAnyOtherEntryApplies() {
      assertThatThrownBy(() ->
              game.recordAmendment(
                  new NewAmendment(id(), AmendmentKind.ACKNOWLEDGE, "nothing", null), SK, T0))
          .isInstanceOf(ActionRefusedException.class);

      assertThat(
              game.recordAmendment(
                      new NewAmendment(id(), AmendmentKind.ACKNOWLEDGE, "created-1", "seen"),
                      SK,
                      T0)
                  .raisedWarnings())
          .isEmpty();
    }

    /** History written before a rule existed must load: the fold skips it, with a warning. */
    @Test
    void historyThatBreaksCurrentRule_stillLoads_withWarning() {
      EntryMeta scoreMeta = new EntryMeta("score-1", 4, T0, SK, List.of());
      KumiteGame stored =
          new KumiteGame(
              "game-3",
              GameFormat.ELIMINATION,
              false,
              false,
              TestGames.settings(),
              Map.of(
                  Side.AKA,
                  List.of(
                      new Score(ScoreLevel.IPPON, ScoreSource.JUDGES, 1, false, null, scoreMeta)),
                  Side.AO,
                  List.of(
                      new Score(
                          ScoreLevel.IPPON,
                          ScoreSource.JUDGES,
                          1,
                          false,
                          null,
                          new EntryMeta("score-1", 8, T0, SK, List.of())))),
              Map.of(),
              TestGames.game().assignments(),
              List.of(),
              List.of(),
              List.of(
                  new Amendment(
                      AmendmentKind.CANCEL,
                      "score-1",
                      null,
                      new EntryMeta("cancel-1", 5, T0, SK, List.of())),
                  new Amendment(
                      AmendmentKind.CANCEL,
                      "score-1",
                      null,
                      new EntryMeta("cancel-2", 6, T0, SK, List.of())),
                  new Amendment(
                      AmendmentKind.CANCEL,
                      "missing",
                      null,
                      new EntryMeta("cancel-3", 7, T0, SK, List.of()))),
              List.of(),
              List.of(),
              TestGames.rules());

      GameState state = stored.state(T0);

      assertThat(state.side(Side.AKA).total()).isZero();
      assertThat(state.side(Side.AO).total()).as("a reused id is skipped, not counted").isZero();
      assertThat(state.warnings())
          .containsExactly(
              new GameWarning(Warning.HISTORY_INCONSISTENT, "cancel-2"),
              new GameWarning(Warning.HISTORY_INCONSISTENT, "cancel-3"),
              new GameWarning(Warning.HISTORY_INCONSISTENT, "score-1"));
      assertThat(state.lastOrder()).isEqualTo(8);
    }
  }

  /**
   * A score, penalty or SENSHU record names the exchange it belongs to: the current one, or an
   * earlier one, as a video review may. One that has not happened yet contradicts the record.
   */
  @Nested
  class Exchanges {

    private Recorded naming(EntryKind kind, int exchange) {
      return switch (kind) {
        case SCORE ->
            game.recordScore(
                new NewScore(
                    id(), Side.AKA, ScoreLevel.YUKO, ScoreSource.VIDEO_REVIEW, exchange, null),
                SK,
                at(40));
        case PENALTY ->
            game.recordPenalty(
                new NewPenalty(id(), Side.AKA, PenaltyLevel.CHUI, null, exchange, null),
                SK,
                at(40));
        case SENSHU_RECORD ->
            game.recordSenshu(
                new NewSenshuRecord(id(), Side.AKA, SenshuRecordKind.AWARDED, null, exchange, null),
                SK,
                at(40));
        default -> throw new IllegalArgumentException(kind + " names no exchange");
      };
    }

    private void twoExchanges() {
      start();
      clock(ClockActionKind.PAUSE, 100_000, null, at(20));
      clock(ClockActionKind.START, 100_000, null, at(30));
    }

    @ParameterizedTest
    @EnumSource(
        value = EntryKind.class,
        names = {"SCORE", "PENALTY", "SENSHU_RECORD"})
    void laterExchangeThanTheCurrent_isRefused(EntryKind kind) {
      twoExchanges();
      int entries = game.entriesInOrder().size();

      assertThatThrownBy(() -> naming(kind, 3))
          .isInstanceOf(ActionRefusedException.class)
          .hasMessageContaining("Exchange 3");
      assertThat(game.entriesInOrder()).hasSize(entries);
    }

    /** The gateway refuses it too, but the game holds its own rule for any caller. */
    @ParameterizedTest
    @EnumSource(
        value = EntryKind.class,
        names = {"SCORE", "PENALTY", "SENSHU_RECORD"})
    void exchangeBelowOne_isRefused(EntryKind kind) {
      twoExchanges();
      int entries = game.entriesInOrder().size();

      assertThatThrownBy(() -> naming(kind, 0))
          .isInstanceOf(ActionRefusedException.class)
          .hasMessageContaining("Exchange 0");
      assertThat(game.entriesInOrder()).hasSize(entries);
    }

    @ParameterizedTest
    @EnumSource(
        value = EntryKind.class,
        names = {"SCORE", "PENALTY", "SENSHU_RECORD"})
    void anyExchange_beforeTheStart_isRefused(EntryKind kind) {
      int entries = game.entriesInOrder().size();

      assertThatThrownBy(() -> naming(kind, 1))
          .isInstanceOf(ActionRefusedException.class)
          .hasMessageContaining("Exchange 1");
      assertThat(game.entriesInOrder()).hasSize(entries);
    }

    @ParameterizedTest
    @EnumSource(
        value = EntryKind.class,
        names = {"SCORE", "PENALTY", "SENSHU_RECORD"})
    void earlierExchange_namedByVideoReview_applies(EntryKind kind) {
      twoExchanges();

      naming(kind, 1);

      Entry stored = game.entriesInOrder().getLast().entry();
      assertThat(stored.id()).isEqualTo(lastId());
      assertThat(stored).extracting("exchange").isEqualTo(1);
    }

    @ParameterizedTest
    @EnumSource(
        value = EntryKind.class,
        names = {"SCORE", "PENALTY", "SENSHU_RECORD"})
    void currentExchange_namedOutright_applies(EntryKind kind) {
      twoExchanges();

      naming(kind, 2);

      assertThat(game.entriesInOrder().getLast().entry()).extracting("exchange").isEqualTo(2);
    }

    /**
     * Only history written before the refusal can hold an entry naming a later exchange. It loads,
     * and counts as written: the fold never throws.
     */
    @Test
    void laterExchange_inStoredHistory_stillLoads() {
      KumiteGame stored =
          new KumiteGame(
              "game-9",
              GameFormat.ELIMINATION,
              false,
              false,
              TestGames.settings(),
              Map.of(
                  Side.AKA,
                  List.of(
                      new Score(
                          ScoreLevel.IPPON,
                          ScoreSource.JUDGES,
                          7,
                          true,
                          null,
                          new EntryMeta("score-1", 5, T0, SK, List.of())))),
              Map.of(
                  Side.AO,
                  List.of(
                      new Penalty(
                          PenaltyLevel.CHUI,
                          null,
                          7,
                          true,
                          null,
                          new EntryMeta("penalty-1", 6, T0, SK, List.of())))),
              TestGames.game().assignments(),
              List.of(
                  new ClockAction(
                      Timer.MAIN,
                      null,
                      ClockActionKind.START,
                      120_000,
                      null,
                      null,
                      new EntryMeta("start-1", 4, T0, SK, List.of()))),
              List.of(
                  new SenshuRecord(
                      Side.AKA,
                      SenshuRecordKind.AWARDED,
                      null,
                      7,
                      true,
                      null,
                      new EntryMeta("senshu-1", 7, T0, SK, List.of()))),
              List.of(),
              List.of(),
              List.of(),
              TestGames.rules());

      GameState state = stored.state(T0);

      assertThat(state.exchange()).isEqualTo(1);
      assertThat(state.side(Side.AKA).total()).isEqualTo(3);
      assertThat(state.side(Side.AO).chuiCount()).isEqualTo(1);
      assertThat(state.senshu().holder()).isEqualTo(Side.AKA);
      assertThat(state.warnings()).isEmpty();
    }
  }

  @Nested
  class Retries {

    private final NewScore yuko =
        new NewScore("score-1", Side.AKA, ScoreLevel.YUKO, ScoreSource.JUDGES, null, 110_000L);

    @Test
    void sameIdAndPayload_appliesOnce_andAnswersTheStoredWarnings() {
      start();
      Recorded first = game.recordScore(yuko, SK, at(1));

      Recorded retry = game.recordScore(yuko, SK, at(2));

      assertThat(first.raisedWarnings()).containsExactly(Warning.CLOCK_REMAINING_OUT_OF_TOLERANCE);
      assertThat(retry.replayed()).isTrue();
      assertThat(retry.raisedWarnings()).isEqualTo(first.raisedWarnings());
      assertThat(game.scores(Side.AKA)).hasSize(1);
      assertThat(game.scores(Side.AKA).getFirst().meta().recordedAt()).isEqualTo(at(1));
    }

    /**
     * The server filled the exchange in, so a retry that leaves it out is the same request, and one
     * that names it is another, after the counter moved too.
     */
    @Test
    void retry_comparesTheExchangeAsSent_afterTheCounterMoved() {
      start();
      game.recordScore(yuko, SK, at(1));
      clock(ClockActionKind.PAUSE, 110_000, null, at(10));
      clock(ClockActionKind.START, 110_000, null, at(11));

      assertThat(game.recordScore(yuko, SK, at(12)).replayed()).isTrue();
      assertThatThrownBy(() ->
              game.recordScore(
                  new NewScore(
                      "score-1", Side.AKA, ScoreLevel.YUKO, ScoreSource.JUDGES, 1, 110_000L),
                  SK,
                  at(12)))
          .isInstanceOf(ActionRefusedException.class);
    }

    @Test
    void sameIdWithAnotherPayload_isRefused() {
      game.recordScore(yuko, SK, T0);

      assertThatThrownBy(() ->
              game.recordScore(
                  new NewScore(
                      "score-1", Side.AO, ScoreLevel.YUKO, ScoreSource.JUDGES, null, 110_000L),
                  SK,
                  T0))
          .isInstanceOf(ActionRefusedException.class);
      assertThatThrownBy(() ->
              game.recordPenalty(
                  new NewPenalty("score-1", Side.AKA, PenaltyLevel.CHUI, null, null, null), SK, T0))
          .isInstanceOf(ActionRefusedException.class);
      assertThat(game.entriesInOrder()).hasSize(4);
    }

    @Test
    void sameIdFromAnotherAccount_isRefused() {
      game.recordScore(yuko, SK, T0);

      assertThatThrownBy(() -> game.recordScore(yuko, "someone-else", T0))
          .isInstanceOf(ActionRefusedException.class);
    }
  }

  @Nested
  class Assignments {

    @Test
    void athleteOnBothSides_isRefused() {
      assertThatThrownBy(() ->
              game.recordAssignment(
                  new NewAssignment(
                      id(), AssignmentKind.ATHLETE, Side.AKA, TestGames.AO_ATHLETE, null, null),
                  SK,
                  T0))
          .isInstanceOf(ActionRefusedException.class);
    }

    @Test
    void anotherAthlete_replacesTheSide_andStaysOnRecord() {
      game.recordAssignment(
          new NewAssignment(id(), AssignmentKind.ATHLETE, Side.AKA, "athlete-3", null, null),
          SK,
          T0);

      assertThat(game.state(T0).side(Side.AKA).athleteId()).isEqualTo("athlete-3");
      assertThat(game.assignments()).hasSize(4);
    }

    private Recorded addJudge(KumiteGame to, String refereeId) {
      return to.recordAssignment(
          new NewAssignment(id(), AssignmentKind.PANEL_ADD, null, null, refereeId, PanelRole.JUDGE),
          SK,
          T0);
    }

    @Test
    void panelAdd_ofRefereeAlreadyOnThePanel_isRefused_andTheRoleStays() {
      assertThatThrownBy(() -> addJudge(game, TestGames.REFEREE))
          .isInstanceOf(ActionRefusedException.class)
          .hasMessageContaining("already on the panel");

      assertThat(game.state(T0).panel())
          .containsExactly(new PanelMember(TestGames.REFEREE, PanelRole.REFEREE));
    }

    @Test
    void panelRole_changesByRemovingAndAddingAgain_andRemovingSomeoneAbsentChangesNothing() {
      game.recordAssignment(
          new NewAssignment(id(), AssignmentKind.PANEL_REMOVE, null, null, "nobody", null), SK, T0);
      game.recordAssignment(
          new NewAssignment(id(), AssignmentKind.PANEL_REMOVE, null, null, TestGames.REFEREE, null),
          SK,
          T0);
      game.recordAssignment(
          new NewAssignment(
              id(), AssignmentKind.PANEL_ADD, null, null, TestGames.REFEREE, PanelRole.KANSA),
          SK,
          T0);

      assertThat(game.state(T0).panel())
          .containsExactly(new PanelMember(TestGames.REFEREE, PanelRole.KANSA));
    }

    /** The game was created with one referee, under the default limit of 10. */
    @Test
    void panelAdd_fillsThePanelToTheLimit_andRefusesOneMore() {
      for (int judge = 2; judge <= 10; judge++) {
        addJudge(game, "judge-" + judge);
      }
      assertThat(game.state(T0).panel()).hasSize(10);

      assertThatThrownBy(() -> addJudge(game, "judge-11"))
          .isInstanceOf(ActionRefusedException.class)
          .hasMessageContaining("already holds 10 referees");
      assertThat(game.state(T0).panel()).hasSize(10);
    }

    @Test
    void panelAdd_readsTheLimitFromTheGamesSettings() {
      KumiteGame limitOfTwo = created(panelOf(1), TestGames.settings(120_000, 2));
      addJudge(limitOfTwo, "judge-2");

      assertThatThrownBy(() -> addJudge(limitOfTwo, "judge-3"))
          .isInstanceOf(ActionRefusedException.class);
      assertThat(limitOfTwo.state(T0).panel()).hasSize(2);
    }

    @Test
    void malformedAssignment_isRefused() {
      assertThatThrownBy(() ->
              game.recordAssignment(
                  new NewAssignment(id(), AssignmentKind.ATHLETE, null, "athlete-3", null, null),
                  SK,
                  T0))
          .isInstanceOf(InvalidGameRequestException.class);
    }

    @Test
    void creation_refusesOneAthleteOnBothSides_andRefereeTwice() {
      assertThatThrownBy(() ->
              KumiteGame.create(
                  "game-4",
                  new NewGame(GameFormat.ELIMINATION, false, false, "a", "a", List.of()),
                  TestGames.settings(),
                  TestGames.ids("x"),
                  SK,
                  T0,
                  TestGames.rules()))
          .isInstanceOf(InvalidGameRequestException.class);
      assertThatThrownBy(() ->
              KumiteGame.create(
                  "game-4",
                  new NewGame(
                      GameFormat.ELIMINATION,
                      false,
                      false,
                      "a",
                      "b",
                      List.of(
                          new PanelMember("r", PanelRole.REFEREE),
                          new PanelMember("r", PanelRole.JUDGE))),
                  TestGames.settings(),
                  TestGames.ids("x"),
                  SK,
                  T0,
                  TestGames.rules()))
          .isInstanceOf(InvalidGameRequestException.class);
    }

    @Test
    void creation_takesPanelUpToTheLimit_andRefusesOneMore() {
      assertThat(created(panelOf(10), TestGames.settings()).state(T0).panel()).hasSize(10);

      assertThatThrownBy(() -> created(panelOf(11), TestGames.settings()))
          .isInstanceOf(InvalidGameRequestException.class)
          .hasMessageContaining("at most 10 referees");
    }

    @Test
    void creation_readsTheLimitFromTheSettings() {
      assertThat(created(panelOf(2), TestGames.settings(120_000, 2)).state(T0).panel()).hasSize(2);

      assertThatThrownBy(() -> created(panelOf(3), TestGames.settings(120_000, 2)))
          .isInstanceOf(InvalidGameRequestException.class);
    }

    @Test
    void creation_recordsTheAthletesAndPanelAsTheFirstEntries() {
      assertThat(game.assignments())
          .extracting(assignment -> assignment.meta().order())
          .containsExactly(1, 2, 3);
      assertThat(game.state(T0).side(Side.AKA).athleteId()).isEqualTo(TestGames.AKA_ATHLETE);
      assertThat(game.state(T0).panel())
          .containsExactly(new PanelMember(TestGames.REFEREE, PanelRole.REFEREE));
    }
  }

  @Nested
  class SettingsAndResults {

    @Test
    void settingsChange_beforeTheStart_keepsWhatConfigurationGave() {
      Recorded changed = game.changeSettings(newSettings(90_000), T0);

      assertThat(changed.raisedWarnings()).as("only the creation entries").isEmpty();
      assertThat(game.settings().durationMs()).isEqualTo(90_000);
      assertThat(game.settings().rulebookVersion()).isEqualTo("WKF 2026.01");
      assertThat(game.settings().panelLimit()).isEqualTo(10);
      assertThat(game.settings().pauseDelayLimitMs()).isEqualTo(1_000L);
      assertThat(game.state(T0).mainClock().remainingMs()).isEqualTo(90_000);
    }

    /**
     * Entries recorded before the start are folded with the new values, and the warnings stored on
     * them were raised under the old ones: the change is applied, and says so.
     */
    @ParameterizedTest
    @EnumSource(
        value = EntryKind.class,
        names = {"SCORE", "PENALTY", "CLOCK_ACTION", "SENSHU_RECORD", "AMENDMENT"})
    void settingsChange_afterAnEntry_isApplied_withWarning(EntryKind kind) {
      act(kind, GameStatus.NOT_STARTED);

      Recorded changed = game.changeSettings(newSettings(90_000), T0);

      assertThat(changed.raisedWarnings()).containsExactly(Warning.SETTINGS_CHANGE_AFTER_ENTRIES);
      assertThat(game.settings().durationMs()).isEqualTo(90_000);
    }

    /** What the issue is about: the score is priced anew, while its stored warnings stay. */
    @Test
    void settingsChange_afterScore_repricesIt_andLeavesItsWarnings() {
      score(Side.AKA, ScoreLevel.YUKO, null, T0);
      Settings defaults = TestGames.settings();

      Recorded changed =
          game.changeSettings(
              new NewSettings(
                  defaults.durationMs(),
                  defaults.durationsOfferedMs(),
                  Map.of(ScoreLevel.IPPON, 3, ScoreLevel.WAZA_ARI, 2, ScoreLevel.YUKO, 2),
                  defaults.leadToWin(),
                  defaults.finalWindowMs(),
                  defaults.lateScoreWindowMs(),
                  defaults.chuiLimit(),
                  defaults.roundRobinForfeitPoints(),
                  defaults.addTimeStepsMs(),
                  defaults.medicalTimeMs(),
                  defaults.timeShownToleranceMs()),
              T0);

      assertThat(changed.raisedWarnings()).containsExactly(Warning.SETTINGS_CHANGE_AFTER_ENTRIES);
      assertThat(game.state(T0).side(Side.AKA).total()).isEqualTo(2);
      assertThat(game.scores(Side.AKA).getFirst().meta().raisedWarnings())
          .containsExactly(Warning.SCORE_BEFORE_START);
    }

    /** Every game is created with assignments, and the settings never read one. */
    @Test
    void settingsChange_withOnlyAssignments_raisesNothing() {
      act(EntryKind.ASSIGNMENT, GameStatus.NOT_STARTED);

      Recorded changed = game.changeSettings(newSettings(90_000), T0);

      assertThat(changed.raisedWarnings()).isEmpty();
      assertThat(game.settings().durationMs()).isEqualTo(90_000);
    }

    @ParameterizedTest
    @CsvSource({"0", "-1"})
    void durationOfZeroOrLess_isRefused(long durationMs) {
      assertThatThrownBy(() -> game.changeSettings(newSettings(durationMs), T0))
          .isInstanceOf(InvalidGameRequestException.class);
      assertThat(game.settings().durationMs()).isEqualTo(120_000);
    }

    @Test
    void scoreTotals_comeFromTheSettings() {
      game.changeSettings(
          new NewSettings(
              120_000,
              List.of(120_000L),
              Map.of(ScoreLevel.IPPON, 5, ScoreLevel.WAZA_ARI, 3, ScoreLevel.YUKO, 1),
              8,
              15_000,
              1_500,
              3,
              4,
              List.of(10_000L),
              180_000,
              1_000),
          T0);
      start();
      score(Side.AO, ScoreLevel.IPPON, null, at(1));

      assertThat(game.state(T0).side(Side.AO).total()).isEqualTo(5);
    }

    @Test
    void winWithoutWinner_orDrawWithOne_isRefused() {
      assertThatThrownBy(() -> result(Outcome.WIN, null, ResultReason.POINTS, T0))
          .isInstanceOf(InvalidGameRequestException.class);
      assertThatThrownBy(() -> result(Outcome.DRAW, Side.AKA, ResultReason.HIKIWAKE, T0))
          .isInstanceOf(InvalidGameRequestException.class);
    }

    @Test
    void laterResult_supersedes_andTheEarlierStaysOnRecord() {
      start();
      result(Outcome.WIN, Side.AKA, ResultReason.POINTS, at(1));
      result(Outcome.WIN, Side.AO, ResultReason.HANTEI, at(2));

      assertThat(game.results()).hasSize(2);
      Result current = Objects.requireNonNull(game.state(T0).currentResult());
      assertThat(current.winner()).isEqualTo(Side.AO);
    }
  }

  /** The status table of the planning record: approve, reopen and void, and who may. */
  @Nested
  class StatusChanges {

    private Result decided() {
      start();
      result(Outcome.WIN, Side.AKA, ResultReason.POINTS, at(1));
      return Objects.requireNonNull(game.state(T0).currentResult());
    }

    @Test
    void approve_signsOffTheResult() {
      Result result = decided();

      change(StatusChangeKind.APPROVE, null, ActingRole.SCOREKEEPER);

      assertThat(game.state(T0).status()).isEqualTo(GameStatus.APPROVED);
      assertThat(game.state(T0).currentResult()).isEqualTo(result);
    }

    /** Before the start, while fighting, or after the time ran out: back to where it was. */
    @ParameterizedTest
    @EnumSource(
        value = GameStatus.class,
        names = {"NOT_STARTED", "FIGHTING", "TIME_UP"})
    void reopen_returnsToTheStatusBeforeTheResult_andKeepsTheResultOnRecord(GameStatus before) {
      bring(before);
      Instant at = before == GameStatus.TIME_UP ? at(121) : at(1);
      result(Outcome.WIN, Side.AKA, ResultReason.KIKEN, at);

      change(StatusChangeKind.REOPEN, null, ActingRole.SCOREKEEPER);

      GameState state = game.state(T0);
      assertThat(state.status()).isEqualTo(before);
      assertThat(state.currentResult()).as("superseded by the reopen").isNull();
      assertThat(game.results()).hasSize(1);
      assertThat(game.statusChanges()).singleElement().extracting(StatusChange::reason).isNull();
    }

    /**
     * A clock action while DECIDED is recorded with a warning, and moves what a reopen returns to.
     */
    @Test
    void reopen_returnsToTheStatusTheClockLeft() {
      result(Outcome.WIN, Side.AKA, ResultReason.KIKEN, T0);
      start();

      change(StatusChangeKind.REOPEN, null, ActingRole.SCOREKEEPER);

      assertThat(game.state(T0).status()).isEqualTo(GameStatus.FIGHTING);
      assertThatThrownBy(() -> game.changeSettings(newSettings(100_000), T0))
          .as("a started game keeps its rules")
          .isInstanceOf(ActionRefusedException.class);
    }

    @Test
    void reopen_afterSupersedingResult_returnsToTheStatusBeforeTheFirst() {
      decided();
      result(Outcome.WIN, Side.AO, ResultReason.HANTEI, at(2));
      clock(ClockActionKind.TIME_UP, 0, null, at(120));

      change(StatusChangeKind.REOPEN, null, ActingRole.SCOREKEEPER);

      assertThat(game.state(T0).status()).isEqualTo(GameStatus.TIME_UP);
      assertThat(game.state(T0).timeUpAt()).isEqualTo(at(120));
      assertThat(game.results()).hasSize(2);
    }

    @Test
    void reopenedGame_takesNewResult_withNoWarning() {
      decided();
      change(StatusChangeKind.REOPEN, null, ActingRole.SCOREKEEPER);

      Recorded recorded = result(Outcome.WIN, Side.AO, ResultReason.KIKEN, at(30));

      assertThat(recorded.raisedWarnings()).isEmpty();
      assertThat(game.state(T0).status()).isEqualTo(GameStatus.DECIDED);
      assertThat(Objects.requireNonNull(game.state(T0).currentResult()).winner())
          .isEqualTo(Side.AO);
    }

    @Test
    void adminReopenOfApproved_returnsToDecided_withTheResultStanding() {
      final Result result = decided();
      change(StatusChangeKind.APPROVE, null, ActingRole.SCOREKEEPER);

      change(StatusChangeKind.REOPEN, "SHIKKAKU after the game", ActingRole.ADMIN);

      assertThat(game.state(T0).status()).isEqualTo(GameStatus.DECIDED);
      assertThat(game.state(T0).currentResult()).isEqualTo(result);

      change(StatusChangeKind.REOPEN, null, ActingRole.SCOREKEEPER);
      assertThat(game.state(T0).status())
          .as("a further reopen goes back to before the result")
          .isEqualTo(GameStatus.FIGHTING);
    }

    /** An Admin may do everything a Scorekeeper may, and needs no reason for it either. */
    @Test
    void admin_mayApproveAndReopenDecided_withoutReason() {
      decided();
      change(StatusChangeKind.REOPEN, null, ActingRole.ADMIN);
      result(Outcome.WIN, Side.AKA, ResultReason.POINTS, at(2));

      change(StatusChangeKind.APPROVE, null, ActingRole.ADMIN);

      assertThat(game.state(T0).status()).isEqualTo(GameStatus.APPROVED);
    }

    @Test
    void scorekeeper_cannotReopenApproved() {
      decided();
      change(StatusChangeKind.APPROVE, null, ActingRole.SCOREKEEPER);
      int entries = game.entriesInOrder().size();

      assertThatThrownBy(() -> change(StatusChangeKind.REOPEN, "protest", ActingRole.SCOREKEEPER))
          .isInstanceOf(ActionForbiddenException.class);
      assertThat(game.entriesInOrder()).hasSize(entries);
      assertThat(game.state(T0).status()).isEqualTo(GameStatus.APPROVED);
    }

    @ParameterizedTest
    @EnumSource(
        value = GameStatus.class,
        names = {"NOT_STARTED", "FIGHTING", "TIME_UP", "DECIDED", "APPROVED"})
    void scorekeeper_cannotVoid(GameStatus status) {
      bring(status);
      int entries = game.entriesInOrder().size();

      assertThatThrownBy(() -> change(StatusChangeKind.VOID, "protest", ActingRole.SCOREKEEPER))
          .isInstanceOf(ActionForbiddenException.class);
      assertThat(game.entriesInOrder()).hasSize(entries);
    }

    @ParameterizedTest
    @CsvSource(
        value = {"REOPEN, NONE", "REOPEN, '  '", "VOID, NONE", "VOID, '  '"},
        nullValues = "NONE")
    void adminMove_withoutReason_isRefused(StatusChangeKind kind, @Nullable String reason) {
      bring(GameStatus.APPROVED);
      int entries = game.entriesInOrder().size();

      assertThatThrownBy(() -> change(kind, reason, ActingRole.ADMIN))
          .isInstanceOf(InvalidGameRequestException.class);
      assertThat(game.entriesInOrder()).hasSize(entries);
    }

    @ParameterizedTest
    @EnumSource(
        value = GameStatus.class,
        names = {"NOT_STARTED", "FIGHTING", "TIME_UP", "DECIDED", "APPROVED"})
    void void_fromAnyStatusButVoided_annulsTheGame_andTheRecordStays(GameStatus status) {
      bring(status);
      final int entries = game.entriesInOrder().size();
      final int results = game.results().size();

      change(StatusChangeKind.VOID, "never fought", ActingRole.ADMIN);

      assertThat(game.state(T0).status()).isEqualTo(GameStatus.VOIDED);
      assertThat(game.state(T0).currentResult()).isNull();
      assertThat(game.results()).hasSize(results);
      assertThat(game.entriesInOrder()).hasSize(entries + 1);
      assertThat(game.statusChanges().getLast().reason()).isEqualTo("never fought");
    }

    /** The status decides first: a move it refuses is refused whatever the role or reason. */
    @ParameterizedTest
    @EnumSource(ActingRole.class)
    void voidOfVoided_isRefused_whateverTheRoleOrReason(ActingRole role) {
      bring(GameStatus.VOIDED);

      assertThatThrownBy(() -> change(StatusChangeKind.VOID, null, role))
          .isInstanceOf(ActionRefusedException.class);
    }

    /** A final game takes no clock action, so a clock left running would count down for ever. */
    @ParameterizedTest
    @EnumSource(
        value = StatusChangeKind.class,
        names = {"APPROVE", "VOID"})
    void finalGame_stopsItsClocks_atTheMove(StatusChangeKind kind) {
      start();
      medical(Side.AO, ClockActionKind.START, 180_000, at(5));
      result(Outcome.WIN, Side.AKA, ResultReason.POINTS, at(10));

      game.recordStatusChange(new NewStatusChange(id(), kind, "x"), ActingRole.ADMIN, SK, at(20));

      GameState state = game.state(T0);
      assertThat(state.mainClock().running()).isFalse();
      assertThat(state.mainClock().remainingAt(at(60))).isEqualTo(100_000);
      assertThat(state.medicalClock(Side.AO).running()).isFalse();
      assertThat(state.medicalClock(Side.AO).remainingAt(at(60))).isEqualTo(165_000);
    }

    /** The final status refuses first, so the caller is not sent to fix what stays refused. */
    @Test
    void finalGame_refusesBeforeAnyOtherCheck() {
      bring(GameStatus.VOIDED);

      assertThatThrownBy(() ->
              game.recordResult(
                  new NewResult(id(), Outcome.WIN, null, ResultReason.POINTS, null, false), SK, T0))
          .isInstanceOf(ActionRefusedException.class);
      assertThatThrownBy(() ->
              game.recordAmendment(
                  new NewAmendment(id(), AmendmentKind.CANCEL, "missing", null), SK, T0))
          .isInstanceOf(ActionRefusedException.class)
          .hasMessageContaining("VOIDED");
      assertThatThrownBy(() ->
              game.recordClockAction(
                  new NewClockAction(
                      id(), Timer.MAIN, null, ClockActionKind.SET_TIME, 0, null, null),
                  SK,
                  T0))
          .isInstanceOf(ActionRefusedException.class);
      assertThatThrownBy(() ->
              game.recordAssignment(
                  new NewAssignment(id(), AssignmentKind.ATHLETE, null, null, null, null), SK, T0))
          .isInstanceOf(ActionRefusedException.class);
      assertThatThrownBy(() -> game.changeSettings(newSettings(0), T0))
          .isInstanceOf(ActionRefusedException.class);
      assertThatThrownBy(() ->
              game.recordScore(
                  new NewScore(id(), Side.AKA, ScoreLevel.YUKO, ScoreSource.JUDGES, 9, null),
                  SK,
                  T0))
          .hasMessageContaining("VOIDED");
      assertThatThrownBy(() ->
              game.recordPenalty(
                  new NewPenalty(id(), Side.AKA, PenaltyLevel.CHUI, null, 9, null), SK, T0))
          .hasMessageContaining("VOIDED");
      assertThatThrownBy(() ->
              game.recordSenshu(
                  new NewSenshuRecord(id(), Side.AKA, SenshuRecordKind.AWARDED, null, 9, null),
                  SK,
                  T0))
          .hasMessageContaining("VOIDED");
    }

    /** Append refuses these, so only history written under other rules can hold them. */
    @Test
    void entriesAfterFinalStatus_inStoredHistory_areSkippedWithWarning() {
      KumiteGame stored =
          new KumiteGame(
              "game-8",
              GameFormat.ELIMINATION,
              false,
              false,
              TestGames.settings(),
              Map.of(
                  Side.AKA,
                  List.of(
                      new Score(
                          ScoreLevel.IPPON,
                          ScoreSource.JUDGES,
                          null,
                          false,
                          null,
                          new EntryMeta("late", 6, T0, SK, List.of())))),
              Map.of(),
              TestGames.game().assignments(),
              List.of(),
              List.of(),
              List.of(),
              List.of(
                  new Result(
                      Outcome.WIN,
                      Side.AO,
                      ResultReason.KIKEN,
                      null,
                      false,
                      null,
                      new EntryMeta("r1", 4, T0, SK, List.of()))),
              List.of(
                  new StatusChange(
                      StatusChangeKind.APPROVE, null, new EntryMeta("ok", 5, T0, SK, List.of())),
                  new StatusChange(
                      StatusChangeKind.APPROVE,
                      null,
                      new EntryMeta("again", 7, T0, SK, List.of()))),
              TestGames.rules());

      GameState state = stored.state(T0);

      assertThat(state.status()).isEqualTo(GameStatus.APPROVED);
      assertThat(state.side(Side.AKA).total()).isZero();
      assertThat(state.warnings())
          .extracting(GameWarning::entryId)
          .containsExactly("late", "again");
    }
  }
}
