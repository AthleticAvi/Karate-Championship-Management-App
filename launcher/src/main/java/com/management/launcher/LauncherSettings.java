package com.management.launcher;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.Duration;
import java.util.Properties;

/**
 * The launcher's settings, from {@code launcher.properties}, where a system property of the same
 * name wins.
 *
 * @param appPort the port the application answers on
 * @param mongoPort the port the bundled MongoDB listens on
 * @param database the database the application uses
 * @param mongoStart how long to wait for MongoDB to answer
 * @param appReady how long to wait for the application to say it is ready
 * @param mongoStop how long to wait for MongoDB to exit once told to
 * @param stop how long {@code --stop} waits for a running launcher
 * @param request how long a second click waits for the running launcher to react
 */
record LauncherSettings(
    int appPort,
    int mongoPort,
    String database,
    Duration mongoStart,
    Duration appReady,
    Duration mongoStop,
    Duration stop,
    Duration request) {

  private static final String FILE = "/launcher.properties";
  private static final String PREFIX = "launcher.";

  static LauncherSettings load(Properties overrides) {
    Properties values = new Properties();
    try (InputStream file = LauncherSettings.class.getResourceAsStream(FILE)) {
      if (file == null) {
        throw new IllegalStateException(FILE + " is not in the launcher jar");
      }
      values.load(file);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    values.putAll(overrides);
    return new LauncherSettings(
        port(values, "app-port"),
        port(values, "mongo-port"),
        text(values, "database"),
        seconds(values, "mongo-start-seconds"),
        seconds(values, "app-ready-seconds"),
        seconds(values, "mongo-stop-seconds"),
        seconds(values, "stop-seconds"),
        seconds(values, "request-seconds"));
  }

  private static String text(Properties values, String name) {
    String value = values.getProperty(PREFIX + name);
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(PREFIX + name + " is not set");
    }
    return value.strip();
  }

  private static int port(Properties values, String name) {
    int port = positive(values, name);
    if (port > 65535) {
      throw new IllegalArgumentException(PREFIX + name + " is not a port: " + port);
    }
    return port;
  }

  private static Duration seconds(Properties values, String name) {
    return Duration.ofSeconds(positive(values, name));
  }

  private static int positive(Properties values, String name) {
    String value = text(values, name);
    int number;
    try {
      number = Integer.parseInt(value);
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException(PREFIX + name + " is not a number: " + value, e);
    }
    if (number < 1) {
      throw new IllegalArgumentException(PREFIX + name + " must be above zero: " + value);
    }
    return number;
  }
}
