package com.management.kumitegametests;

import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.management.account.web.CallerController;
import com.management.testsupport.WebSliceTestBase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.json.JsonCompareMode;
import org.springframework.test.web.servlet.MockMvc;

/** Who the caller is, as the chain found them, for each role an account can hold. */
class CallerControllerSliceTest extends WebSliceTestBase {

  private static final String ME = "/api/v1/me";

  @Autowired private MockMvc mockMvc;

  /** The whole body, so a field added to the answer, such as a hash, fails here. */
  @ParameterizedTest
  @ValueSource(strings = {"SCOREKEEPER", "ADMIN"})
  void caller_learnsTheirUsernameAndRoleOnly(String role) throws Exception {
    mockMvc
        .perform(get(ME).with(user("mat.1_a-b").password("not-a-real-one").roles(role)))
        .andExpect(status().isOk())
        .andExpect(
            content()
                .json(
                    "{\"username\":\"mat.1_a-b\",\"role\":\"%s\"}".formatted(role),
                    JsonCompareMode.STRICT));

    verifyNoInteractions(accountService());
  }

  /** The chain admits no other role, so this is a guard: a role it cannot name is never guessed. */
  @Test
  void callerWithNoAccountRole_isNeverGivenOne() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addUserRole("SPECTATOR");

    assertThatIllegalStateException()
        .isThrownBy(() -> new CallerController().getCaller(() -> "someone", request));
  }
}
