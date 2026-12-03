package com.management.kumitegame.domain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Folds a game's entries, in order, into its {@link GameState}.
 *
 * <p><strong>Never throws.</strong> Validity is checked when an entry is appended, never here, so
 * stored history always loads whatever it holds. An entry this build cannot fold as written, such
 * as a CANCEL of something missing or a second use of an id, is skipped with a warning. A rule
 * tightened later must not make an old game unreadable, and a result rule that fails leaves the
 * game with no suggestion, with a warning.
 *
 * <p><strong>The clock runs out on its own.</strong> The server never ticks, so a running main
 * clock that has passed zero is placed in TIME_UP at its zero instant, as a TIME_UP sent then would
 * be: before an entry recorded more than the time-shown tolerance after zero, and at the end of the
 * fold for a read at {@code now}. Derived from stored instants alone, so nothing is written.
 */
final class GameFold {

  private static final Logger log = LoggerFactory.getLogger(GameFold.class);

  private final KumiteGame game;
  private final Settings settings;
  private GameStatus status = GameStatus.NOT_STARTED;
  private GameStatus statusBeforeResult = GameStatus.NOT_STARTED;
  private ClockState mainClock;
  private final Map<Side, ClockState> medicalClocks = new EnumMap<>(Side.class);
  private int exchange;
  private final Map<Side, Tally> tallies = new EnumMap<>(Side.class);
  private final Map<String, PanelRole> panel = new LinkedHashMap<>();
  private @Nullable Result currentResult;
  private @Nullable Instant timeUpAt;
  private final Map<String, SidedEntry> seen = new HashMap<>();
  private final Set<String> cancelled = new HashSet<>();
  private final List<SenshuRecord> senshuRecords = new ArrayList<>();
  private final Set<String> senshuInFinalWindow = new HashSet<>();
  private final List<GameWarning> warnings = new ArrayList<>();
  private int lastOrder;

  private GameFold(KumiteGame game) {
    this.game = game;
    this.settings = game.settings();
    this.mainClock = ClockState.stopped(settings.durationMs());
    for (Side side : Side.values()) {
      medicalClocks.put(side, ClockState.stopped(settings.medicalTimeMs()));
      tallies.put(side, new Tally());
    }
  }

  /** The game as read at {@code now}: a running clock past zero reads as time up. */
  static GameState read(KumiteGame game, Instant now) {
    GameFold fold = replayed(game);
    fold.runOut(now, 0);
    return fold.state();
  }

  /**
   * The game as an entry recorded at {@code now} finds it: a running clock past zero by more than
   * the tolerance has run out, exactly as the fold will place it before that entry once it is
   * stored. Within the tolerance it still runs, so a PAUSE taken on screen just before zero that
   * arrives just after it stops the clock rather than finding it run out.
   */
  static GameState beforeEntryAt(KumiteGame game, Instant now) {
    GameFold fold = replayed(game);
    fold.runOut(now, fold.settings.timeShownToleranceMs());
    return fold.state();
  }

  /**
   * Whether a read at {@code now} finds a time up the entries alone do not: the running clock has
   * passed zero since its last entry. The same replay as a read, without SENSHU and the result
   * rules: at the same entries, those come out the same at any instant.
   */
  static boolean isPastZero(KumiteGame game, Instant now) {
    return replayed(game).runOut(now, 0);
  }

  private static GameFold replayed(KumiteGame game) {
    GameFold fold = new GameFold(game);
    if (FormatCombination.isOdd(game.format(), game.isMedalGame(), game.isExtraGame())) {
      fold.warnings.add(new GameWarning(Warning.FORMAT_COMBINATION, null));
    }
    game.entriesInOrder().forEach(fold::apply);
    return fold;
  }

  private void apply(SidedEntry placed) {
    Entry entry = placed.entry();
    runOut(entry.meta().recordedAt(), settings.timeShownToleranceMs());
    lastOrder = Math.max(lastOrder, entry.meta().order());
    if (seen.putIfAbsent(entry.id(), placed) != null) {
      skip(entry);
      return;
    }
    if (status.isFinal() && !(entry instanceof StatusChange)) {
      skip(entry);
      return;
    }
    Side side = placed.side();
    switch (entry) {
      case Score score when side != null -> tally(side).addScore(score, settings);
      case Penalty penalty when side != null -> tally(side).addPenalty(penalty);
      case Score score -> skip(score);
      case Penalty penalty -> skip(penalty);
      case Assignment assignment -> assign(assignment);
      case ClockAction action -> clock(action);
      case SenshuRecord record -> senshu(record);
      case Amendment amendment -> amend(amendment);
      case Result result -> decide(result);
      case StatusChange change -> changeStatus(change);
    }
  }

  /**
   * A result while DECIDED supersedes the current one, and keeps the status it was reached from.
   */
  private void decide(Result result) {
    if (status != GameStatus.DECIDED) {
      statusBeforeResult = status;
    }
    currentResult = result;
    status = GameStatus.DECIDED;
  }

  /**
   * Where each move lands. Whether it may be taken at all is the status matrix's, so a move the
   * matrix refuses where it lands is skipped.
   *
   * <p>A reopen of a DECIDED game returns to the status before the result, as the clock has moved
   * it since; a reopen of an APPROVED one returns to DECIDED. Only DECIDED and APPROVED hold a
   * current result, so a reopen to before the result, or a void, supersedes it, and it stays on
   * record. A final game takes no clock action, so its clocks stop when it becomes final.
   */
  private void changeStatus(StatusChange change) {
    if (EntryKind.of(change.kind()).admission(status).refused()) {
      skip(change);
      return;
    }
    status =
        switch (change.kind()) {
          case APPROVE -> GameStatus.APPROVED;
          case REOPEN -> status == GameStatus.APPROVED ? GameStatus.DECIDED : statusBeforeResult;
          case VOID -> GameStatus.VOIDED;
        };
    if (status != GameStatus.DECIDED && status != GameStatus.APPROVED) {
      currentResult = null;
    }
    if (status.isFinal()) {
      Instant at = change.meta().recordedAt();
      mainClock = mainClock.stoppedAt(at);
      medicalClocks.replaceAll((side, clock) -> clock.stoppedAt(at));
    }
  }

  /** Every side has a tally from construction on. */
  private Tally tally(Side side) {
    return Objects.requireNonNull(tallies.get(side));
  }

  private void assign(Assignment assignment) {
    String athleteId = assignment.athleteId();
    String refereeId = assignment.refereeId();
    Side side = assignment.side();
    PanelRole role = assignment.role();
    AssignmentKind kind = assignment.kind();
    if (kind == AssignmentKind.ATHLETE && side != null && athleteId != null) {
      tally(side).athleteId = athleteId;
    } else if (kind == AssignmentKind.PANEL_ADD && refereeId != null && role != null) {
      panel.put(refereeId, role);
    } else if (kind == AssignmentKind.PANEL_REMOVE && refereeId != null) {
      panel.remove(refereeId);
    } else {
      skip(assignment);
    }
  }

  private void clock(ClockAction action) {
    Long amount = action.amountMs();
    if (action.action().hasAmount() && amount == null) {
      skip(action);
      return;
    }
    long amountMs = amount == null ? 0 : amount;
    Instant at = action.meta().recordedAt();
    if (action.timer() == Timer.MEDICAL) {
      Side side = action.side();
      if (side == null) {
        skip(action);
        return;
      }
      ClockState medical = Objects.requireNonNull(medicalClocks.get(side));
      medicalClocks.put(
          side,
          medical.after(
              action.action(),
              at,
              ClockTolerance.timeShownKept(
                  medical, action.action(), action.timeShownMs(), at, settings),
              amountMs,
              settings.medicalTimeMs()));
      return;
    }
    if (action.action().isStartAfterTimeUp(status)) {
      return;
    }
    boolean wasRunning = mainClock.running();
    Instant reachedZero = mainClock.zeroBefore(at, 0);
    mainClock =
        mainClock.after(
            action.action(),
            at,
            ClockTolerance.timeShownKept(
                mainClock, action.action(), action.timeShownMs(), at, settings),
            amountMs,
            settings.durationMs());
    if (action.action() == ClockActionKind.START && !wasRunning) {
      exchange++;
    }
    moveStatus(
        action.action(),
        action.action() == ClockActionKind.TIME_UP && reachedZero != null ? reachedZero : at);
  }

  /**
   * The running main clock that passed zero more than {@code graceMs} before {@code at} takes the
   * TIME_UP path at its zero instant, while the clock moves the game in FIGHTING. In any other
   * status a TIME_UP would change nothing, so nothing is placed.
   *
   * @return whether it ran out here
   */
  private boolean runOut(Instant at, long graceMs) {
    Instant zero = mainClock.zeroBefore(at, graceMs);
    if (zero == null || clockStatus() != GameStatus.FIGHTING) {
      return false;
    }
    mainClock = mainClock.after(ClockActionKind.TIME_UP, zero, 0, 0, settings.durationMs());
    moveStatus(ClockActionKind.TIME_UP, zero);
    return true;
  }

  /** The status the main clock moves: the game's, or while a result stands, the one before it. */
  private GameStatus clockStatus() {
    return status.isMovedByTheClock() ? status : statusBeforeResult;
  }

  /**
   * The main clock moves the status between NOT_STARTED, FIGHTING and TIME_UP, and never ends a
   * game: only a result, a reopen and a void leave those. Time put back after zero returns to
   * FIGHTING only if the clock then has time left, so SET_TIME to 0 stays TIME_UP. A TIME_UP takes
   * the instant the clock reached zero, the zero instant of a running clock that already passed it,
   * so a late score is measured from the zero itself.
   *
   * <p>While DECIDED, the clock moves the status a reopen returns to instead, so a reopened game's
   * status agrees with its clock. A final game takes no clock action.
   */
  private void moveStatus(ClockActionKind action, Instant at) {
    boolean decided = status == GameStatus.DECIDED;
    GameStatus from = decided ? statusBeforeResult : status;
    GameStatus to = from;
    if (from == GameStatus.NOT_STARTED && action == ClockActionKind.START) {
      to = GameStatus.FIGHTING;
    } else if (from == GameStatus.FIGHTING && action == ClockActionKind.TIME_UP) {
      to = GameStatus.TIME_UP;
      timeUpAt = at;
    } else if (from == GameStatus.TIME_UP
        && action.isPuttingTimeBack()
        && mainClock.remainingAt(at) > 0) {
      to = GameStatus.FIGHTING;
      timeUpAt = null;
    }
    if (decided) {
      statusBeforeResult = to;
    } else {
      status = to;
    }
  }

  /**
   * Kept for the end of the fold, where SENSHU is replayed from the records still standing. Whether
   * it came in the final window is decided here, where the main clock at its order is known.
   */
  private void senshu(SenshuRecord record) {
    senshuRecords.add(record);
    if (SenshuFold.inFinalWindow(
        record.exchange(),
        record.clockRemainingMs(),
        exchange == 0 ? null : exchange,
        mainClock,
        record.meta().recordedAt(),
        settings)) {
      senshuInFinalWindow.add(record.id());
    }
  }

  private void amend(Amendment amendment) {
    SidedEntry target = seen.get(amendment.targetId());
    if (target == null) {
      skip(amendment);
      return;
    }
    if (amendment.kind() == AmendmentKind.ACKNOWLEDGE) {
      return;
    }
    if (cancelled.contains(amendment.targetId())) {
      skip(amendment);
      return;
    }
    Side targetSide = target.side();
    switch (target.entry()) {
      case Score score when targetSide != null -> tally(targetSide).removeScore(score, settings);
      case Penalty penalty when targetSide != null -> tally(targetSide).removePenalty(penalty);
      case SenshuRecord _ -> {
        // SENSHU is replayed from the standing records when the fold ends.
      }
      default -> {
        skip(amendment);
        return;
      }
    }
    cancelled.add(amendment.targetId());
  }

  private void skip(Entry entry) {
    warnings.add(new GameWarning(Warning.HISTORY_INCONSISTENT, entry.id()));
  }

  private GameState state() {
    SenshuFold.Replayed senshu =
        SenshuFold.replay(
            senshuRecords,
            cancelled::contains,
            record -> senshuInFinalWindow.contains(record.id()));
    senshu
        .conflicting()
        .forEach(id -> warnings.add(new GameWarning(Warning.HISTORY_INCONSISTENT, id)));
    Map<Side, SideState> sides = new EnumMap<>(Side.class);
    tallies.forEach((side, tally) -> sides.put(side, tally.state()));
    List<PanelMember> members = new ArrayList<>();
    panel.forEach((refereeId, role) -> members.add(new PanelMember(refereeId, role)));
    Standing standing =
        new Standing(
            game.format(),
            game.isMedalGame(),
            game.isExtraGame(),
            settings,
            clockStatus() == GameStatus.TIME_UP,
            sides,
            senshu.state().holder());
    return new GameState(
        status,
        mainClock,
        medicalClocks,
        exchange,
        sides,
        members,
        currentResult,
        status == GameStatus.TIME_UP ? timeUpAt : null,
        senshu.state(),
        status == GameStatus.VOIDED ? null : suggest(standing),
        EffectiveScores.of(game.format(), sides, currentResult, settings),
        cancelled,
        warnings,
        lastOrder);
  }

  /**
   * What the result rules point to, or none when they fail: one failing rule must not make every
   * game unreadable. The game then shows why it has no suggestion.
   */
  private @Nullable SuggestedResult suggest(Standing standing) {
    try {
      return game.rules().suggest(standing).orElse(null);
    } catch (RuntimeException failed) {
      log.warn(
          "Game {} has no suggestion: the result rules {} failed",
          game.id(),
          game.rules().getClass().getName(),
          failed);
      warnings.add(new GameWarning(Warning.SUGGESTION_UNAVAILABLE, null));
      return null;
    }
  }

  /** One side's running counts. Cancelling takes back exactly what adding gave. */
  private static final class Tally {

    private @Nullable String athleteId;
    private int total;
    private int ippon;
    private int wazaAri;
    private final Map<PenaltyLevel, Integer> penalties = new EnumMap<>(PenaltyLevel.class);

    void addScore(Score score, Settings settings) {
      countScore(score, settings, 1);
    }

    void removeScore(Score score, Settings settings) {
      countScore(score, settings, -1);
    }

    void addPenalty(Penalty penalty) {
      countPenalty(penalty, 1);
    }

    void removePenalty(Penalty penalty) {
      countPenalty(penalty, -1);
    }

    private void countScore(Score score, Settings settings, int sign) {
      total += sign * settings.pointsFor(score.level());
      if (score.level() == ScoreLevel.IPPON) {
        ippon += sign;
      } else if (score.level() == ScoreLevel.WAZA_ARI) {
        wazaAri += sign;
      }
    }

    private void countPenalty(Penalty penalty, int sign) {
      penalties.merge(penalty.level(), sign, Integer::sum);
    }

    private int count(PenaltyLevel level) {
      return penalties.getOrDefault(level, 0);
    }

    SideState state() {
      return new SideState(
          athleteId,
          total,
          ippon,
          wazaAri,
          count(PenaltyLevel.CHUI),
          count(PenaltyLevel.HANSOKU_CHUI),
          count(PenaltyLevel.HANSOKU),
          count(PenaltyLevel.SHIKKAKU));
    }
  }
}
