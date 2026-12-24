package com.management.launcher;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/**
 * Answers in the operator's place, and writes down what they would have seen, one line each.
 *
 * <p>{@link #main} is the launcher with this screen, run by {@link LauncherIT} as a process of its
 * own: {@code <install folder> <file for the lines> <file of username=password lines>}. A file,
 * because a command line loses letters outside the machine's code page. With no answers left, it
 * closes the question.
 */
final class ScriptedScreen implements OperatorScreen {

  /** Set to true, {@link #tell} waits as a message does that nobody closes. */
  static final String HOLD_MESSAGES = "scripted.hold-messages";

  private final Path seen;
  private volatile boolean dismissed;
  private final Deque<FirstAdmin> answers = new ArrayDeque<>();

  private ScriptedScreen(Path seen, List<String> answers) {
    this.seen = seen;
    for (String answer : answers) {
      int split = answer.indexOf('=');
      this.answers.add(new FirstAdmin(answer.substring(0, split), answer.substring(split + 1)));
    }
  }

  public static void main(String[] args) throws IOException {
    List<String> values = List.of(args);
    OperatorScreen screen =
        new ScriptedScreen(Path.of(values.get(1)), Files.readAllLines(Path.of(values.get(2))));
    System.exit(
        new Launcher(
                new InstallFolder(Path.of(values.getFirst())),
                LauncherSettings.load(System.getProperties()),
                new Commands(),
                screen)
            .execute(List.of()));
  }

  private void write(String line) {
    try {
      Files.writeString(seen, line + "\n", StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  @Override
  public void showProgress(Message message) {
    write("progress " + message);
  }

  @Override
  public Optional<FirstAdmin> askFirstAdmin(@Nullable Message refusal) {
    write(refusal == null ? "asked" : "asked again " + refusal);
    return Optional.ofNullable(answers.poll());
  }

  @Override
  public void showRunning() {
    write("running");
  }

  @Override
  public void openControl(URI address) {
    write("opened " + address);
  }

  @Override
  public void tell(Message message, String detail) {
    write("told " + message);
    while (Boolean.getBoolean(HOLD_MESSAGES) && !dismissed) {
      Waiting.pause();
    }
  }

  @Override
  public void dismiss() {
    dismissed = true;
  }

  @Override
  public void close() {
    write("closed");
  }
}
