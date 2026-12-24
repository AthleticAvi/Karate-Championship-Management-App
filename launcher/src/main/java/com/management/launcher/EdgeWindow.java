package com.management.launcher;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Opens a page in Microsoft Edge as a window of its own, with a profile kept in the data folder.
 */
final class EdgeWindow {

  private static final Path PROGRAM = Path.of("Microsoft", "Edge", "Application", "msedge.exe");

  private EdgeWindow() {
    throw new AssertionError("No instances");
  }

  static void open(URI page, Path profile) throws IOException {
    Path edge =
        find(System.getenv()).orElseThrow(() -> new IOException("Microsoft Edge was not found"));
    new ProcessBuilder(command(edge, page, profile))
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .redirectError(ProcessBuilder.Redirect.DISCARD)
        .start();
  }

  /** Edge installs for the whole machine, or for one user in their local folder. */
  static Optional<Path> find(Map<String, String> environment) {
    return Stream.of("ProgramFiles(x86)", "ProgramFiles", "LOCALAPPDATA")
        .map(environment::get)
        .filter(Objects::nonNull)
        .map(folder -> Path.of(folder).resolve(PROGRAM))
        .filter(Files::exists)
        .findFirst();
  }

  /** Without {@code --disable-sync}, Edge signs itself in with the Windows account. */
  static List<String> command(Path edge, URI page, Path profile) {
    return List.of(
        edge.toString(),
        "--app=" + page,
        "--user-data-dir=" + profile,
        "--no-first-run",
        "--disable-sync");
  }
}
