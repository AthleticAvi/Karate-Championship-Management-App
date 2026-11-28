package com.management.kumitegame.domain;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/**
 * The one test of what a double disqualification is, every reason with the flag and without, and of
 * which WIN disqualifies its loser.
 */
class ResultReasonTest {

  @ParameterizedTest
  @EnumSource(ResultReason.class)
  void isDoubleDisqualification_withTheFlag_whateverTheReason(ResultReason reason) {
    assertThat(reason.isDoubleDisqualification(true)).isTrue();
  }

  @ParameterizedTest
  @EnumSource(ResultReason.class)
  void isDoubleDisqualification_withoutTheFlag_onlyForDoubleDisqualification(ResultReason reason) {
    assertThat(reason.isDoubleDisqualification(false))
        .isEqualTo(reason == ResultReason.DOUBLE_DISQUALIFICATION);
  }

  @ParameterizedTest
  @EnumSource(ResultReason.class)
  void isDisqualification_onlyForHansokuShikkakuAndKiken(ResultReason reason) {
    assertThat(reason.isDisqualification())
        .isEqualTo(
            Set.of(ResultReason.HANSOKU, ResultReason.SHIKKAKU, ResultReason.KIKEN)
                .contains(reason));
  }
}
