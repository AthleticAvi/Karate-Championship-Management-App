package com.management.kumitegame.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.management.testsupport.TestClock;
import com.management.testsupport.TestGames;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

/**
 * Ending a game in one command: a TIME_UP while FIGHTING, the result, then APPROVE, each step with
 * the rules it has when sent alone. That nothing is written when a step is refused is the writer's,
 * and is proven in the service and integration tests.
 */
class EndingTest {

  private static final Instant T0 = TestClock.NOW;
  private static final String SK = TestGames.SCOREKEEPER;

  private final KumiteGame game = TestGames.game();

  private static Instant at(double seconds) {
    return T0.plusMillis(Math.round(seconds * 1000));
  }

  private void clock(String id, ClockActionKind action, long shownMs, Instant at) {
    game.recordClockAction(
        new NewClockAction(id, Timer.MAIN, null, action, shownMs, null, null), SK, at);
  }

  private void start() {
    clock("c1", ClockActionKind.START, 120_000, T0);
  }

  private static NewEnding ending(
      long shownMs, Outcome outcome, @Nullable Side winner, ResultReason reason) {
    return new NewEnding(
        "t1", shownMs, new NewResult("r1", outcome, winner, reason, null, false), "a1");
  }

  private static NewEnding kiken(long shownMs) {
    return ending(shownMs, Outcome.WIN, Side.AKA, ResultReason.KIKEN);
  }

  private Recorded end(NewEnding ending, Instant at) {
    return game.recordEnding(ending, ActingRole.SCOREKEEPER, SK, at);
  }

  private long timeUps() {
    return game.clockActions().stream()
        .filter(action -> action.action() == ClockActionKind.TIME_UP)
        .count();
  }

  @Test
  void fightingGame_endsApproved_withTimeUpResultAndApproval_inThatOrder() {
    start();

    Recorded ended = end(kiken(60_000), at(60));

    GameState state = game.state(at(60));
    assertThat(state.status()).isEqualTo(GameStatus.APPROVED);
    assertThat(ended.replayed()).isFalse();
    assertThat(ended.raisedWarnings()).isEmpty();
    assertThat(game.clockActions().getLast().id()).isEqualTo("t1");
    assertThat(game.clockActions().getLast().action()).isEqualTo(ClockActionKind.TIME_UP);
    assertThat(game.results()).singleElement().extracting(Result::id).isEqualTo("r1");
    assertThat(game.statusChanges())
        .singleElement()
        .satisfies(approval -> {
          assertThat(approval.id()).isEqualTo("a1");
          assertThat(approval.kind()).isEqualTo(StatusChangeKind.APPROVE);
        });
    assertThat(game.lastEntry().orElseThrow().id()).isEqualTo("a1");
    assertThat(game.clockActions().getLast().meta().order())
        .isEqualTo(game.results().getFirst().meta().order() - 1)
        .isEqualTo(game.statusChanges().getFirst().meta().order() - 2);
    assertThat(state.mainClock().running()).isFalse();
    assertThat(state.mainClock().remainingMs()).isZero();
  }

  /** The result is checked against the game at its time up, so the suggestion is the one it had. */
  @Test
  void result_isCheckedAgainstTheGameAtItsTimeUp() {
    start();
    game.recordScore(
        new NewScore("s1", Side.AKA, ScoreLevel.YUKO, ScoreSource.JUDGES, null, null), SK, at(10));

    Recorded ended = end(ending(60_000, Outcome.WIN, Side.AKA, ResultReason.POINTS), at(60));

    assertThat(ended.raisedWarnings()).isEmpty();
    assertThat(game.results().getFirst().suggested()).isNotNull();
  }

  @Test
  void gameAlreadyTimeUp_bySentTimeUp_getsNoSecondTimeUp() {
    start();
    clock("c2", ClockActionKind.TIME_UP, 0, at(120));

    end(kiken(0), at(130));

    assertThat(timeUps()).isEqualTo(1);
    assertThat(game.clockActions()).extracting(ClockAction::id).doesNotContain("t1");
    assertThat(game.state(at(130)).status()).isEqualTo(GameStatus.APPROVED);
  }

  /** Past the tolerance after zero, the clock ran out on its own: no TIME_UP is written. */
  @Test
  void gameAlreadyTimeUp_byTheClockRunningOut_getsNoTimeUp() {
    start();

    end(kiken(0), at(125));

    assertThat(timeUps()).isZero();
    assertThat(game.state(at(125)).status()).isEqualTo(GameStatus.APPROVED);
  }

  /** Within the tolerance after zero, an entry still finds the game FIGHTING, as a PAUSE does. */
  @Test
  void clockAtZero_withinTheTolerance_getsTheTimeUp() {
    start();

    end(kiken(0), at(120.5));

    assertThat(timeUps()).isEqualTo(1);
    assertThat(game.state(at(121)).status()).isEqualTo(GameStatus.APPROVED);
  }

  /** A TIME_UP moves no status before the start, so a walkover ends with none. */
  @Test
  void gameNotStarted_getsNoTimeUp() {
    Recorded ended = end(kiken(120_000), T0);

    assertThat(timeUps()).isZero();
    assertThat(ended.raisedWarnings()).isEmpty();
    assertThat(game.state(T0).status()).isEqualTo(GameStatus.APPROVED);
  }

  /** A result already stands: the ending's supersedes it, as a second result sent alone does. */
  @Test
  void decidedGame_getsNoTimeUp_andTheNewResultSupersedes() {
    start();
    game.recordResult(
        new NewResult("r0", Outcome.WIN, Side.AO, ResultReason.KIKEN, null, false), SK, at(30));

    Recorded ended = end(kiken(90_000), at(40));

    assertThat(timeUps()).isZero();
    assertThat(ended.raisedWarnings()).containsExactly(Warning.RESULT_WHILE_DECIDED);
    GameState state = game.state(at(40));
    assertThat(state.status()).isEqualTo(GameStatus.APPROVED);
    assertThat(state.currentResult()).extracting(Result::id).isEqualTo("r1");
  }

  /** Each step's warnings, in the order of the steps, each stored on its own entry. */
  @Test
  void warnings_ofEveryStep_answerInTheirOrder() {
    start();

    Recorded ended = end(ending(0, Outcome.WIN, Side.AO, ResultReason.POINTS), at(60));

    assertThat(ended.raisedWarnings())
        .containsExactly(
            Warning.TIME_SHOWN_OUT_OF_TOLERANCE, Warning.RESULT_DIFFERS_FROM_SUGGESTION);
    assertThat(game.clockActions().getLast().meta().raisedWarnings())
        .containsExactly(Warning.TIME_SHOWN_OUT_OF_TOLERANCE);
    assertThat(game.results().getFirst().meta().raisedWarnings())
        .containsExactly(Warning.RESULT_DIFFERS_FROM_SUGGESTION);
  }

  @Test
  void retry_replaysEveryStep_withTheStoredWarnings() {
    start();
    Recorded first = end(ending(0, Outcome.WIN, Side.AO, ResultReason.POINTS), at(60));

    Recorded retry = end(ending(0, Outcome.WIN, Side.AO, ResultReason.POINTS), at(70));

    assertThat(retry.replayed()).isTrue();
    assertThat(retry.raisedWarnings()).isEqualTo(first.raisedWarnings());
    assertThat(game.clockActions()).hasSize(2);
    assertThat(game.results()).hasSize(1);
    assertThat(game.statusChanges()).hasSize(1);
  }

  /** The TIME_UP skipped the first time is skipped again, so the retry still writes nothing. */
  @Test
  void retry_ofAnEndingWithNoTimeUp_replays() {
    start();
    clock("c2", ClockActionKind.TIME_UP, 0, at(120));
    end(kiken(0), at(130));

    Recorded retry = end(kiken(0), at(140));

    assertThat(retry.replayed()).isTrue();
    assertThat(timeUps()).isEqualTo(1);
  }

  @Test
  void retry_withAnotherResult_isRefused() {
    start();
    end(kiken(60_000), at(60));

    assertThatThrownBy(() -> end(ending(60_000, Outcome.DRAW, null, ResultReason.HIKIWAKE), at(70)))
        .isInstanceOf(ActionRefusedException.class)
        .hasMessageContaining("r1");
  }

  @Test
  void winWithNoWinner_isRefused() {
    start();

    assertThatThrownBy(() -> end(ending(60_000, Outcome.WIN, null, ResultReason.POINTS), at(60)))
        .isInstanceOf(InvalidGameRequestException.class);
  }

  @Test
  void approvedGame_isRefused() {
    end(kiken(120_000), T0);

    assertThatThrownBy(() ->
            end(
                new NewEnding(
                    "t2",
                    120_000,
                    new NewResult("r2", Outcome.WIN, Side.AO, ResultReason.KIKEN, null, false),
                    "a2"),
                at(1)))
        .isInstanceOf(ActionRefusedException.class)
        .hasMessageContaining("APPROVED");
  }

  /** No retry could tell two steps under one id apart. */
  @Test
  void stepsSharingAnId_areRefused() {
    start();

    assertThatThrownBy(() ->
            end(
                new NewEnding(
                    "t1",
                    60_000,
                    new NewResult("r1", Outcome.WIN, Side.AKA, ResultReason.KIKEN, null, false),
                    "r1"),
                at(60)))
        .isInstanceOf(InvalidGameRequestException.class)
        .hasMessageContaining("id of its own");
  }

  /** The approval is the last step, refused after the TIME_UP and the result were applied. */
  @Test
  void approvalWithAnEarlierEntrysId_isRefused() {
    start();

    assertThatThrownBy(() ->
            end(
                new NewEnding(
                    "t1",
                    60_000,
                    new NewResult("r1", Outcome.WIN, Side.AKA, ResultReason.KIKEN, null, false),
                    "c1"),
                at(60)))
        .isInstanceOf(ActionRefusedException.class)
        .hasMessageContaining("c1");
  }

  /**
   * After an Admin reopens an ended game, an ending with a new result under the old approval's id
   * would leave the result unapproved: refused.
   */
  @Test
  void newResult_underAnApprovalOnRecord_isRefused() {
    start();
    end(kiken(60_000), at(60));
    game.recordStatusChange(
        new NewStatusChange("o1", StatusChangeKind.REOPEN, "protest accepted"),
        ActingRole.ADMIN,
        "admin",
        at(70));

    assertThatThrownBy(() ->
            end(
                new NewEnding(
                    "t1",
                    60_000,
                    new NewResult("r2", Outcome.WIN, Side.AO, ResultReason.KIKEN, null, false),
                    "a1"),
                at(80)))
        .isInstanceOf(ActionRefusedException.class)
        .hasMessageContaining("a1");
  }
}
