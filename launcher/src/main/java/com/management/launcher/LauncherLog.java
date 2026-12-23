package com.management.launcher;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.FileHandler;
import java.util.logging.Handler;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;

/**
 * Where the launcher writes what it does. There is no console, so everything goes to files.
 *
 * <p>The launcher keeps a file of its own, apart from the application's logging, which starts later
 * and ends sooner.
 */
final class LauncherLog {

  /** The package's logger, which every logger here hands its lines to. */
  private static final Logger log = Logger.getLogger(LauncherLog.class.getPackageName());

  private static final String FORMAT_KEY = "java.util.logging.SimpleFormatter.format";
  private static final String FORMAT = "%1$tF %1$tT %4$s %5$s%6$s%n";
  private static final String DRIVER_LOGGING_KEY = "logback.configurationFile";
  private static final int LARGEST_BYTES = 1_000_000;
  private static final int FILES = 3;

  private LauncherLog() {
    throw new AssertionError("No instances");
  }

  /** Starts a log file in {@code folder}: {@code name.0.log} is the newest. */
  static void writeTo(Path folder, String name) throws IOException {
    Files.createDirectories(folder);
    System.setProperty(FORMAT_KEY, FORMAT);
    Handler file =
        new FileHandler(folder.resolve(name + ".%g.log").toString(), LARGEST_BYTES, FILES, true);
    file.setEncoding(StandardCharsets.UTF_8.name());
    file.setFormatter(new SimpleFormatter());
    log.setUseParentHandlers(false);
    log.addHandler(file);
  }

  /**
   * Keeps the MongoDB driver to its errors, until the application sets up its own logging. Without
   * this, the logging library prints every debug line.
   */
  static void quietenDriver() {
    System.setProperty(DRIVER_LOGGING_KEY, "launcher-logback.xml");
  }

  /** Leaves logging to the application, which warns about this property. */
  static void handOver() {
    System.clearProperty(DRIVER_LOGGING_KEY);
  }

  /** Sends whatever a library prints to a file, rewritten on each start. */
  static void capturePrinting(Path file) throws IOException {
    PrintStream stream = new PrintStream(Files.newOutputStream(file), true, StandardCharsets.UTF_8);
    System.setOut(stream);
    System.setErr(stream);
  }
}
