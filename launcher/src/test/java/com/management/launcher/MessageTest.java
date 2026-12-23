package com.management.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

class MessageTest {

  /** A swapped or missing language would leave the operator with text they cannot read. */
  @ParameterizedTest
  @EnumSource
  void everyMessage_isInBothLanguages(Message message) {
    assertThat(message.arabic()).containsPattern("\\p{IsArabic}{2}");
    assertThat(message.english())
        .containsPattern("[a-z]{2}")
        .doesNotContainPattern("\\p{IsArabic}");
  }
}
