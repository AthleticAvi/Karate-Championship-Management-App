package com.management.launcher;

import java.io.IOException;
import java.util.Optional;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jspecify.annotations.Nullable;

/**
 * One run of the program: start MongoDB and the application, watch them, and stop both in order.
 */
final class Session {

  private static final Logger log = Logger.getLogger(Session.class.getName());

  private final InstallFolder install;
  private final LauncherSettings settings;
  private final Commands commands;
  private final OperatorScreen screen;
  private final Application application;
  private @Nullable MongoServer mongo;
  private volatile boolean ended;

  Session(
      InstallFolder install, LauncherSettings settings, Commands commands, OperatorScreen screen) {
    this.install = install;
    this.settings = settings;
    this.commands = commands;
    this.screen = screen;
    this.application = new Application(install, settings);
  }

  /** Runs until the operator stops it or something fails. Never throws: a failure is shown. */
  boolean run() {
    try {
      screen.showProgress(Message.STARTING);
      boolean cancelled = !start();
      if (!cancelled) {
        watch();
      }
      screen.showProgress(Message.STOPPING);
      stop();
      ended = true;
      if (cancelled && !commands.isStopRequested()) {
        screen.tell(Message.ADMIN_NEEDED, "");
      }
      return true;
    } catch (LauncherException e) {
      return fail(e.operatorMessage(), e.detail(), e);
    } catch (LinkageError e) {
      return fail(Message.FILES_DAMAGED, install.root().toString(), e);
    } catch (Throwable e) {
      return fail(Message.UNEXPECTED, install.logs().toString(), e);
    }
  }

  /** Whether everything is stopped, and at most a last message is still on the screen. */
  boolean hasEnded() {
    return ended;
  }

  private boolean fail(Message message, String detail, Throwable cause) {
    log.log(Level.SEVERE, "The program failed", cause);
    try {
      stop();
    } catch (RuntimeException | LinkageError e) {
      log.log(Level.SEVERE, "Stopping after the failure failed too", e);
    }
    ended = true;
    if (!commands.isStopRequested()) {
      screen.tell(message, detail);
    }
    return false;
  }

  /** Whether everything is up: false when the operator changed their mind on the way. */
  private boolean start() {
    checkFiles();
    MongoServer.stopLeftovers(install, settings);
    requireFree(settings.mongoPort());
    requireFree(settings.appPort());
    if (commands.isStopRequested()) {
      return false;
    }
    MongoServer server = startMongo();
    if (commands.isStopRequested() || !startApplication(server)) {
      return false;
    }
    if (!application.isReadyWithin(settings.appReady(), commands::isStopRequested)
        && !commands.isStopRequested()) {
      throw new LauncherException(Message.APP_FAILED, install.logs().toString());
    }
    return !commands.isStopRequested();
  }

  private void checkFiles() {
    Optional<String> missing = install.missingFile().map(Object::toString);
    if (missing.isPresent()) {
      throw new LauncherException(Message.FILE_MISSING, missing.get());
    }
    try {
      install.createFolders();
    } catch (IOException e) {
      throw new LauncherException(Message.FOLDER_NOT_WRITABLE, install.written().toString(), e);
    }
  }

  private static void requireFree(int port) {
    if (!LocalPort.isFree(port)) {
      throw new LauncherException(Message.PORT_TAKEN, "127.0.0.1:" + port);
    }
  }

  private MongoServer startMongo() {
    MongoServer server = MongoServer.start(install, settings, new KillOnCloseJob());
    synchronized (this) {
      mongo = server;
    }
    if (!server.isUsableWithin(settings.mongoStart(), commands::isStopRequested)
        && !commands.isStopRequested()) {
      throw new LauncherException(Message.DATABASE_FAILED, install.logs().toString());
    }
    return server;
  }

  /** Whether it started: false when the operator closed the question about the first Admin. */
  private boolean startApplication(MongoServer server) {
    if (server.hasAdmin(settings.database())) {
      application.start(null);
      return true;
    }
    Message refusal = null;
    while (true) {
      Optional<FirstAdmin> answer = screen.askFirstAdmin(refusal);
      if (answer.isEmpty() || commands.isStopRequested()) {
        return false;
      }
      screen.showProgress(Message.STARTING);
      if (application.start(answer.get()) == Application.Start.STARTED) {
        return true;
      }
      refusal = Message.ADMIN_REFUSED;
    }
  }

  private void watch() {
    log.info("Everything is up");
    commands.takeOpen();
    screen.showRunning();
    screen.openControl(application.controlPage());
    while (!commands.isStopRequested()) {
      if (!isHealthy()) {
        throw new LauncherException(Message.STOPPED_BY_ITSELF, install.logs().toString());
      }
      if (commands.takeOpen()) {
        screen.openControl(application.controlPage());
      }
      Waiting.pause();
    }
  }

  private synchronized boolean isHealthy() {
    return mongo != null && mongo.isRunning() && application.isRunning();
  }

  /** The application first, because it still writes as it closes. Does nothing the second time. */
  synchronized void stop() {
    application.stop();
    if (mongo != null) {
      mongo.stop();
      mongo = null;
    }
  }
}
