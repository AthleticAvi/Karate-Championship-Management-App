package com.management.launcher;

import java.net.URI;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** What the operator sees of the launcher. Tests answer in the operator's place. */
interface OperatorScreen {

  /** Shows that work is under way. */
  void showProgress(Message message);

  /**
   * Asks for the first Admin, and returns empty when the operator closes the question.
   *
   * @param refusal why the last answer was not taken, or null when this is the first time
   */
  Optional<FirstAdmin> askFirstAdmin(@Nullable Message refusal);

  /** Shows that everything is up, with a way to open the control screen and to stop. */
  void showRunning();

  /** Opens the control screen. */
  void openControl(URI address);

  /** Tells the operator something, and returns once they have read it. */
  void tell(Message message, String detail);

  /** Closes every open question or message, because the program is stopping. */
  void dismiss();

  /** Takes everything off the screen. */
  void close();
}
