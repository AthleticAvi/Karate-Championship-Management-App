package com.management.launcher;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The launcher as a process of its own, in a folder laid out like an install, with the real
 * application and a real {@code mongod.exe}. Only the screen is scripted.
 *
 * <p>Skipped where those are not given, and failed instead when {@code launcher.it.required} is
 * true, as CI sets it: see {@code [tests]} in {@code launcher/README.md}.
 */
class LauncherIT {

  // Not the installed ports, which a running copy of the program may hold.
  private static final int APP_PORT = 8887;
  private static final int MONGO_PORT = 27127;
  private static final Duration START = Duration.ofMinutes(2);
  private static final Duration EXIT = Duration.ofSeconds(90);
  private static final String ADMIN = "table-admin";
  private static final String PASSWORD = "p@ss word\\ 7 $ سر";
  private static final String ANSWER = ADMIN + "=" + PASSWORD;

  @TempDir private Path folder;

  private final List<Process> started = new ArrayList<>();
  private final HttpClient client = HttpClient.newHttpClient();
  private Path root;
  private Path written;
  private Path seen;
  private List<String> installed;

  @BeforeEach
  void layOutAnInstall() throws IOException {
    final Path app = given("launcher.it.app");
    final Path mongod = given("launcher.it.mongod");

    // A space, because nothing may depend on the path having none.
    root = folder.resolve("Karate Score");
    written = folder.resolve("Shared data");
    seen = folder.resolve("seen.txt");
    copy(app, root);
    Files.copy(Path.of(System.getProperty("launcher.it.jar")), root.resolve("launcher.jar"));
    Files.createDirectories(root.resolve("mongodb/bin"));
    Files.copy(mongod, root.resolve("mongodb/bin/mongod.exe"));
    Files.createDirectories(root.resolve("ui"));
    Files.writeString(root.resolve("ui/index.html"), "<title>control</title>");
    try (Stream<Path> files = Files.walk(root)) {
      installed = files.map(root::relativize).map(Path::toString).toList();
    }
  }

  private static Path given(String property) {
    String value = System.getProperty(property, "");
    boolean required = Boolean.getBoolean("launcher.it.required");
    if (value.isEmpty() && required) {
      throw new IllegalStateException(property + " is required here and not set");
    }
    assumeTrue(!value.isEmpty(), "SKIPPED: set -D" + property + " to run the real launcher");
    return Path.of(value);
  }

  @AfterEach
  void endWhatThisTestStarted() {
    started.forEach(Process::destroyForcibly);
    for (Process process : started) {
      assertThat(MongoServer.hasExited(process.toHandle(), EXIT)).isTrue();
    }
    if (root != null) {
      assertThat(Waiting.until(() -> mongods().isEmpty(), EXIT, () -> false)).isTrue();
    }
  }

  @Test
  void start_stopAndStartAgain_keepsTheDataAndAsksOnce() throws Exception {
    final Process first = launch(ANSWER);
    awaitSeen("opened http://127.0.0.1:8887/control");

    assertThat(status("/actuator/health/readiness", "")).isEqualTo(200);
    assertThat(status("/control", "")).isEqualTo(200);
    assertThat(status("/api/v1/me", PASSWORD)).isEqualTo(200);
    assertThat(status("/api/v1/me", PASSWORD + "x")).isEqualTo(401);
    assertThat(mongods()).hasSize(1);

    Process second = launch();
    assertThat(second.waitFor(EXIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
    assertThat(second.exitValue()).isZero();
    assertThat(
            Waiting.until(
                () -> seen().stream().filter(line -> line.startsWith("opened")).count() == 2,
                Duration.ofSeconds(10),
                () -> false))
        .as("a second click opens the control screen again")
        .isTrue();
    assertThat(mongods()).hasSize(1);

    assertThat(askToStop()).isZero();
    assertThat(first.isAlive()).isFalse();
    assertThat(first.exitValue()).isZero();
    assertThat(mongods()).isEmpty();
    assertThat(read("mongod.log")).contains("Shutting down");
    assertThat(read("launcher.0.log")).contains("MongoDB has exited").doesNotContain("by force");

    Files.delete(seen);
    launch();
    awaitSeen("opened");
    assertThat(seen()).doesNotContain("asked");
    assertThat(status("/api/v1/me", PASSWORD)).isEqualTo(200);
    assertThat(read("mongod.log")).doesNotContain("Unclean shutdown");
    assertThat(askToStop()).isZero();
    assertThat(askToStop()).as("with nothing running").isZero();
    assertThat(root).as("an administrator's folder, never written to").satisfies(this::isUnchanged);

    try (Stream<Path> logs = Files.list(written.resolve("logs"))) {
      for (Path log : logs.toList()) {
        assertThat(Files.readString(log)).as(log.toString()).doesNotContain(PASSWORD);
      }
    }
  }

  @Test
  void start_afterCancelledOrRefusedAdmin_asksAgain() throws Exception {
    Process cancelled = launch();
    assertThat(cancelled.waitFor(EXIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
    assertThat(cancelled.exitValue()).isZero();
    assertThat(seen()).contains("asked", "told ADMIN_NEEDED").doesNotContain("running");
    assertThat(mongods()).isEmpty();

    Files.delete(seen);
    // The prompt itself would not let this through, so only the application can refuse it.
    launch(ADMIN + "=" + "x".repeat(80), ANSWER);
    awaitSeen("opened");
    assertThat(seen()).containsSubsequence("asked", "asked again ADMIN_REFUSED", "running");
    assertThat(status("/api/v1/me", PASSWORD)).isEqualTo(200);
  }

  @Test
  void kill_leavesNoMongod_andTheNextStartWorks() throws Exception {
    Process killed = launch(ANSWER);
    awaitSeen("opened");
    ProcessHandle mongod = mongods().getFirst();

    killed.destroyForcibly();

    assertThat(MongoServer.hasExited(mongod, Duration.ofSeconds(10))).isTrue();

    Files.delete(seen);
    final Process next = launch();
    awaitSeen("opened");
    assertThat(seen()).doesNotContain("asked");

    mongods().getFirst().destroyForcibly();
    assertThat(next.waitFor(EXIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
    assertThat(next.exitValue()).isEqualTo(1);
    assertThat(seen()).contains("told STOPPED_BY_ITSELF");
  }

  /** The message says to open the program again, so doing that must work without closing it. */
  @Test
  void start_whileTheLastFailureIsStillOnScreen_startsAgain() throws Exception {
    final Process failed = launchHoldingMessages(ANSWER);
    awaitSeen("opened");
    mongods().getFirst().destroyForcibly();
    awaitSeen("told STOPPED_BY_ITSELF");
    assertThat(failed.isAlive()).isTrue();

    Files.delete(seen);
    launch();
    awaitSeen("opened");

    assertThat(failed.waitFor(EXIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
    assertThat(mongods()).hasSize(1);
  }

  @Test
  void stop_withLeftoverAndNoApplication_stopsItWithoutTheDriver() throws Exception {
    Files.createDirectories(written.resolve("data"));
    final Process leftover = mongod(root.resolve("mongodb/bin/mongod.exe"));
    Files.delete(root.resolve("app.jar"));

    assertThat(askToStop()).isZero();

    assertThat(leftover.isAlive()).isFalse();
  }

  @Test
  void start_withLeftoverOfItsOwn_stopsItFirst() throws Exception {
    Process leftover = mongod(root.resolve("mongodb/bin/mongod.exe"));

    launch(ANSWER);
    awaitSeen("opened");

    assertThat(leftover.isAlive()).isFalse();
    assertThat(mongods()).hasSize(1);
  }

  @Test
  void start_whileAnotherMongodHoldsThePort_saysSoAndLeavesItAlone() throws Exception {
    Process foreign = mongod(given("launcher.it.mongod"));

    Process launcher = launch(ANSWER);

    assertThat(launcher.waitFor(EXIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
    assertThat(launcher.exitValue()).isEqualTo(1);
    assertThat(seen()).contains("told PORT_TAKEN").doesNotContain("asked");
    assertThat(foreign.isAlive()).isTrue();
    assertThat(LocalPort.isFree(MONGO_PORT)).isFalse();
    assertThat(askToStop()).isZero();
    assertThat(foreign.isAlive()).as("a stop leaves it alone too").isTrue();
  }

  /**
   * Without it the launcher has no MongoDB driver either, so this also proves it needs none yet.
   */
  @Test
  void start_withoutTheApplication_namesTheMissingFile() throws Exception {
    Files.delete(root.resolve("app.jar"));

    Process launcher = launch(ANSWER);

    assertThat(launcher.waitFor(EXIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
    assertThat(launcher.exitValue()).isEqualTo(1);
    assertThat(seen()).contains("told FILE_MISSING");
    assertThat(askToStop()).as("a broken install can still be stopped and replaced").isZero();
    assertThat(mongods()).isEmpty();
  }

  @Test
  void start_withDamagedFile_saysSo() throws Exception {
    Files.writeString(root.resolve("mongodb/bin/mongod.exe"), "not a program");

    Process launcher = launch(ANSWER);

    assertThat(launcher.waitFor(EXIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
    assertThat(launcher.exitValue()).isEqualTo(1);
    assertThat(seen()).contains("told FILES_DAMAGED");
  }

  /**
   * The launcher with the scripted screen. Its working directory is not the install, on purpose.
   */
  private Process launch(String... answers) throws IOException {
    return launchWith(java(), answers);
  }

  private Process launchHoldingMessages(String... answers) throws IOException {
    List<String> command = java();
    command.add("-D" + ScriptedScreen.HOLD_MESSAGES + "=true");
    return launchWith(command, answers);
  }

  private Process launchWith(List<String> command, String... answers) throws IOException {
    command.add("--enable-native-access=ALL-UNNAMED");
    command.add("-cp");
    command.add(root.resolve("launcher.jar") + File.pathSeparator + testClasses());
    command.add(ScriptedScreen.class.getName());
    command.add(root.toString());
    command.add(seen.toString());
    command.add(Files.write(folder.resolve("answers.txt"), List.of(answers)).toString());
    return run(command);
  }

  /** The start command an installer runs, screen and all: it shows nothing when it succeeds. */
  private int askToStop() throws Exception {
    List<String> command = java();
    command.addAll(List.of("-jar", root.resolve("launcher.jar").toString(), "--stop"));
    Process stop = run(command);
    assertThat(stop.waitFor(EXIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
    return stop.exitValue();
  }

  private List<String> java() {
    return new ArrayList<>(
        List.of(
            Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
            "-Dlauncher.app-port=" + APP_PORT,
            "-Dlauncher.mongo-port=" + MONGO_PORT,
            "-D" + InstallFolder.WRITTEN + "=" + written));
  }

  private Process mongod(Path program) throws IOException {
    Path data = Files.createDirectories(folder.resolve("other data"));
    Process process =
        run(
            List.of(
                program.toString(),
                "--dbpath",
                data.toString(),
                "--port",
                Integer.toString(MONGO_PORT),
                "--bind_ip",
                "127.0.0.1"));
    assertThat(Waiting.until(() -> !LocalPort.isFree(MONGO_PORT), START, () -> false)).isTrue();
    return process;
  }

  private Process run(List<String> command) throws IOException {
    Process process =
        new ProcessBuilder(command)
            .directory(folder.toFile())
            .redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.appendTo(folder.resolve("output.txt").toFile()))
            .start();
    started.add(process);
    return process;
  }

  private void awaitSeen(String start) throws IOException {
    boolean came =
        Waiting.until(
            () -> seen().stream().anyMatch(line -> line.startsWith(start)),
            START,
            () -> started.stream().noneMatch(Process::isAlive));
    assertThat(came)
        .as(() -> "the operator sees '%s', and saw %s".formatted(start, seen()))
        .isTrue();
  }

  private List<String> seen() {
    try {
      return Files.exists(seen) ? Files.readAllLines(seen) : List.of();
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private void isUnchanged(Path program) throws IOException {
    try (Stream<Path> files = Files.walk(program)) {
      assertThat(files.map(program::relativize).map(Path::toString)).isEqualTo(installed);
    }
  }

  private String read(String log) throws IOException {
    return Files.readString(written.resolve("logs").resolve(log));
  }

  private List<ProcessHandle> mongods() {
    return ProcessHandle.allProcesses()
        .filter(process -> MongoServer.runs(process, root.resolve("mongodb/bin/mongod.exe")))
        .toList();
  }

  private int status(String path, String password) throws Exception {
    HttpRequest.Builder request =
        HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + APP_PORT + path));
    if (!password.isEmpty()) {
      String credentials = ADMIN + ":" + password;
      request.header(
          "Authorization",
          "Basic " + Base64.getEncoder().encodeToString(credentials.getBytes(UTF_8)));
    }
    return client.send(request.build(), HttpResponse.BodyHandlers.discarding()).statusCode();
  }

  private static String testClasses() {
    return Path.of("target", "test-classes").toAbsolutePath().toString();
  }

  private static void copy(Path from, Path to) throws IOException {
    try (Stream<Path> files = Files.walk(from)) {
      for (Path file : files.toList()) {
        Files.copy(file, to.resolve(from.relativize(file).toString()));
      }
    }
  }
}
