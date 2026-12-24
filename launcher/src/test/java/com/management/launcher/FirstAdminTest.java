package com.management.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FirstAdminTest {

  private static final String GOOD = "long enough 7";

  @Test
  void problemWith_whatTheApplicationTakes_isEmpty() {
    assertThat(FirstAdmin.problemWith("table.admin-1", GOOD, GOOD)).isEmpty();
    assertThat(FirstAdmin.problemWith("admin", "كلمة سر $ { }", "كلمة سر $ { }")).isEmpty();
  }

  @Test
  void problemWith_refusedUsername_saysSo() {
    for (String username : new String[] {"", "two words", "a:b", "مدير", "a".repeat(65)}) {
      assertThat(FirstAdmin.problemWith(username, GOOD, GOOD)).contains(Message.USERNAME_INVALID);
    }
  }

  @Test
  void problemWith_blankPassword_saysSo() {
    assertThat(FirstAdmin.problemWith("admin", "  ", "  ")).contains(Message.PASSWORD_MISSING);
  }

  /** The limit is in bytes, and an Arabic letter takes two. */
  @Test
  void problemWith_passwordPastTheHashLimit_saysSo() {
    String fits = "س".repeat(36);
    String tooLong = fits + "x";

    assertThat(FirstAdmin.problemWith("admin", fits, fits)).isEmpty();
    assertThat(FirstAdmin.problemWith("admin", tooLong, tooLong))
        .contains(Message.PASSWORD_TOO_LONG);
  }

  @Test
  void problemWith_placeholderInPassword_saysSo() {
    assertThat(FirstAdmin.problemWith("admin", "a${b:c}", "a${b:c}"))
        .contains(Message.PASSWORD_INVALID);
  }

  @Test
  void problemWith_twoDifferentPasswords_saysSo() {
    assertThat(FirstAdmin.problemWith("admin", GOOD, GOOD + "x"))
        .contains(Message.PASSWORDS_DIFFER);
  }

  @Test
  void toString_leavesThePasswordOut() {
    assertThat(new FirstAdmin("admin", GOOD)).asString().contains("admin").doesNotContain(GOOD);
  }
}
