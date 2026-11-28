package com.management.kumitegame.domain;

/** Why a game ended as it did, recorded as the officials decided it (Article 12). */
public enum ResultReason {
  LEAD,
  POINTS,
  SENSHU,
  IPPON,
  WAZA_ARI,
  HANTEI,
  HIKIWAKE,
  HANSOKU,
  SHIKKAKU,
  KIKEN,
  DOUBLE_DISQUALIFICATION;

  /**
   * Whether a result for this reason disqualifies both sides: DOUBLE_DISQUALIFICATION does, flag or
   * not, and any reason does with the flag, as in a medal game decided on points (WKF Kumite
   * Competition Rules 2026.01, Article 12.2.11). The one place this is decided.
   *
   * @param bothDisqualified the flag the result or suggestion carries
   */
  public boolean isDoubleDisqualification(boolean bothDisqualified) {
    return bothDisqualified || this == DOUBLE_DISQUALIFICATION;
  }

  /**
   * Whether a WIN for this reason disqualifies the side that lost it: HANSOKU, SHIKKAKU or KIKEN
   * (WKF Kumite Competition Rules 2026.01, Articles 6.4, 10.4, 12.2.11). The loser of such a WIN
   * also scores nothing in round robin (Articles 6.2, 10.7.1, 12.3.2).
   */
  public boolean isDisqualification() {
    return this == HANSOKU || this == SHIKKAKU || this == KIKEN;
  }

  /** May end a game that never started: an athlete absent or disqualified before it. */
  public boolean isBeforeTheStart() {
    return this == KIKEN || this == SHIKKAKU;
  }
}
