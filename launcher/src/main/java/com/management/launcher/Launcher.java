package com.management.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The entry point: {@code javaw -jar launcher.jar} starts the program, or opens the control screen
 * of the one already running, and {@code javaw -jar launcher.jar --stop} closes it and waits.
 */
public final class Launcher {

  private static final Logger log = Logger.getLogger(Launcher.class.getName());

  private static final String STOP = "--stop";
  private static final int SUCCEEDED = 0;
  private static final int FAILED = 1;
  private static final int WRONG_USAGE = 2;

  private final InstallFolder install;
  private final LauncherSettings settings;
  private final Commands commands;
  private final OperatorScreen screen;
  private final RunningLauncher running;

  Launcher(
      InstallFolder install, LauncherSettings settings, Commands commands, OperatorScreen screen) {
    this.install = install;
    this.settings = settings;
    this.commands = commands;
    this.screen = screen;
    this.running = new RunningLauncher(install);
  }

  /** Exits on its own, because the windows' thread would keep the process alive. */
  public static void main(String[] args) {
    InstallFolder install = InstallFolder.ofThisJar();
    Commands commands = new Commands();
    OperatorScreen screen = new SwingScreen(install, commands);
    int exitCode;
    try {
      LauncherSettings settings = LauncherSettings.load(System.getProperties());
      exitCode = new Launcher(install, settings, commands, screen).execute(List.of(args));
    } catch (Exception | LinkageError e) {
      log.log(Level.SEVERE, "The launcher failed", e);
      screen.tell(Message.UNEXPECTED, install.logs().toString());
      exitCode = FAILED;
    }
    System.exit(exitCode);
  }

  /** Runs one command and returns the exit code. */
  int execute(List<String> args) {
    LauncherLog.quietenDriver();
    if (args.equals(List.of(STOP))) {
      return stopQuietly();
    }
    try {
      if (!args.isEmpty()) {
        return WRONG_USAGE;
      }
      return startOrOpen();
    } catch (IOException e) {
      log.log(Level.SEVERE, "The install folder cannot be used", e);
      screen.tell(Message.FOLDER_NOT_WRITABLE, install.root().toString());
      return FAILED;
    }
  }

  private int startOrOpen() throws IOException {
    Files.createDirectories(install.data());
    if (!running.claim()) {
      LauncherLog.writeTo(install.logs(), "launcher-second");
      running.send(RunningLauncher.Request.OPEN);
      boolean reacted =
          Waiting.until(
              () -> running.tryClaim() || !running.isWaiting(RunningLauncher.Request.OPEN),
              settings.request(),
              () -> false);
      if (!running.isClaimed()) {
        if (reacted) {
          return SUCCEEDED;
        }
        screen.tell(Message.NOT_ANSWERING, "");
        return FAILED;
      }
    }
    return runSession();
  }

  private int runSession() throws IOException {
    LauncherLog.writeTo(install.logs(), "launcher");
    LauncherLog.capturePrinting(install.logs().resolve("console.log"));
    Session session = new Session(install, settings, commands, screen);
    Runtime.getRuntime().addShutdownHook(new Thread(() -> stopOnExit(session), "stop-on-exit"));
    Thread.ofPlatform().daemon().name("launcher-requests").start(() -> takeRequests(session));
    try {
      return session.run() ? SUCCEEDED : FAILED;
    } finally {
      screen.close();
    }
  }

  /** Windows signing the user out, or any other end that skips the usual way out. */
  private void stopOnExit(Session session) {
    commands.requestStop();
    session.stop();
  }

  /**
   * A session that has ended has nothing to open. Its last message is closed instead, so this
   * process exits and the one that asked can start the program again.
   */
  private void takeRequests(Session session) {
    while (true) {
      if (session.hasEnded()) {
        if (running.isWaiting(RunningLauncher.Request.OPEN)) {
          screen.dismiss();
        }
      } else if (running.take(RunningLauncher.Request.OPEN)) {
        commands.requestOpen();
      }
      if (running.take(RunningLauncher.Request.STOP)) {
        log.info("Another process asked to stop");
        commands.requestStop();
        screen.dismiss();
      }
      Waiting.pause();
    }
  }

  /** Shows nothing, whatever happens: an installer waits for this, and reads the exit code. */
  private int stopQuietly() {
    try {
      return stopRunning();
    } catch (IOException | RuntimeException | LinkageError e) {
      log.log(Level.SEVERE, "Stopping failed", e);
      return FAILED;
    }
  }

  /** Closes a running launcher, its MongoDB, and any leftover. */
  private int stopRunning() throws IOException {
    if (!Files.isDirectory(install.data())) {
      return SUCCEEDED;
    }
    LauncherLog.writeTo(install.logs(), "launcher-stop");
    if (!running.claim() && !running.takeOver(settings.stop())) {
      log.severe("The running launcher did not stop in time");
      return FAILED;
    }
    MongoServer.stopLeftovers(install, settings);
    return SUCCEEDED;
  }
}
