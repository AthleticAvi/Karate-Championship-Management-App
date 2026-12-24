package com.management.launcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BooleanSupplier;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * The bundled {@code mongod}: started with no window, stopped cleanly, never left behind.
 *
 * <p>Names no driver type, so it loads in an install whose application files are gone, where {@code
 * --stop} still has to work.
 */
final class MongoServer {

  private static final Logger log = Logger.getLogger(MongoServer.class.getName());

  private final Process process;
  private final MongoCommands commands;
  private final Duration stopLimit;

  private MongoServer(Process process, MongoCommands commands, Duration stopLimit) {
    this.process = process;
    this.commands = commands;
    this.stopLimit = stopLimit;
  }

  /** Starts it in {@code job}, so it ends with this process whatever happens. */
  static MongoServer start(InstallFolder install, LauncherSettings settings, KillOnCloseJob job) {
    Process process;
    try {
      process =
          new ProcessBuilder(command(install, settings.mongoPort()))
              .directory(install.root().toFile())
              .redirectErrorStream(true)
              .redirectOutput(install.logs().resolve("mongod-output.log").toFile())
              .start();
    } catch (IOException e) {
      throw new LauncherException(Message.FILES_DAMAGED, install.mongod().toString(), e);
    }
    try {
      job.add(process.toHandle());
    } catch (IllegalStateException e) {
      process.destroyForcibly();
      throw e;
    }
    log.info("Started MongoDB as process " + process.pid());
    return new MongoServer(process, new MongoCommands(settings.mongoPort()), settings.mongoStop());
  }

  private static List<String> command(InstallFolder install, int port) {
    return List.of(
        install.mongod().toString(),
        "--dbpath",
        install.database().toString(),
        "--port",
        Integer.toString(port),
        "--bind_ip",
        "127.0.0.1",
        "--replSet",
        MongoCommands.REPLICA_SET,
        "--logpath",
        install.logs().resolve("mongod.log").toString(),
        "--logappend");
  }

  /** Whether it became a writable replica set in time, initiating it on the first start. */
  boolean isUsableWithin(Duration limit, BooleanSupplier abandoned) {
    BooleanSupplier givenUp = () -> abandoned.getAsBoolean() || !isRunning();
    if (!Waiting.until(() -> commands.processId().isPresent(), limit, givenUp)) {
      return false;
    }
    commands.initiateOnce();
    return Waiting.until(commands::isWritable, limit, givenUp);
  }

  boolean isRunning() {
    return process.isAlive();
  }

  boolean hasAdmin(String database) {
    return commands.hasAdmin(database);
  }

  /**
   * Shuts it down and waits until it has exited. Killing it is the last resort, for a server that
   * no longer obeys: its journal then repairs the data on the next start.
   */
  void stop() {
    try (commands) {
      shutDown(process.toHandle(), commands, stopLimit);
    }
  }

  /**
   * Stops every leftover of this install's own {@code mongod.exe}, and nothing else. A server from
   * any other file is another program, whatever port it uses.
   */
  static void stopLeftovers(InstallFolder install, LauncherSettings settings) {
    if (!Files.exists(install.mongod())) {
      return;
    }
    List<ProcessHandle> leftovers =
        ProcessHandle.allProcesses().filter(process -> runs(process, install.mongod())).toList();
    for (ProcessHandle leftover : leftovers) {
      log.warning("Stopping a leftover MongoDB, process " + leftover.pid());
      try (MongoCommands commands = new MongoCommands(settings.mongoPort())) {
        if (commands.processId().orElse(-1) == leftover.pid()) {
          shutDown(leftover, commands, settings.mongoStop());
        } else {
          kill(leftover, settings.mongoStop());
        }
      } catch (LinkageError noDriver) {
        log.log(Level.WARNING, "No MongoDB driver to stop it cleanly with", noDriver);
        kill(leftover, settings.mongoStop());
      }
    }
  }

  static boolean runs(ProcessHandle process, Path program) {
    return process
        .info()
        .command()
        .filter(command -> isSameFile(Path.of(command), program))
        .isPresent();
  }

  private static boolean isSameFile(Path one, Path other) {
    try {
      return Files.isSameFile(one, other);
    } catch (IOException unreadable) {
      log.log(Level.FINE, "Not this install's MongoDB: " + one, unreadable);
      return false;
    }
  }

  private static void shutDown(ProcessHandle process, MongoCommands commands, Duration limit) {
    if (process.isAlive()) {
      commands.shutdown();
    }
    if (!hasExited(process, limit)) {
      kill(process, limit);
    }
    log.info("MongoDB has exited, process " + process.pid());
  }

  private static void kill(ProcessHandle process, Duration limit) {
    log.warning("Ending MongoDB by force, process " + process.pid());
    process.destroyForcibly();
    if (!hasExited(process, limit)) {
      throw new IllegalStateException("MongoDB did not end, process " + process.pid());
    }
  }

  static boolean hasExited(ProcessHandle process, Duration limit) {
    try {
      process.onExit().get(limit.toMillis(), TimeUnit.MILLISECONDS);
      return true;
    } catch (TimeoutException e) {
      return false;
    } catch (ExecutionException e) {
      throw new IllegalStateException("Waiting for process " + process.pid() + " failed", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while waiting for a process", e);
    }
  }
}
