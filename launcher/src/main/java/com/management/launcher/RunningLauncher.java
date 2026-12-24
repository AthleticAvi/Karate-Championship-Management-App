package com.management.launcher;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.logging.Level;
import java.util.logging.Logger;
import org.jspecify.annotations.Nullable;

/**
 * The one launcher allowed per install folder, and how another process reaches it.
 *
 * <p>The lock is on a file in the data folder, and the operating system lets go of it when the
 * process ends, however it ends. A request is an empty file beside it, which the running launcher
 * deletes as it takes it. Files rather than a socket: no port, and nobody who cannot already write
 * to the folder can stop the program.
 */
final class RunningLauncher {

  /** What one launcher can ask of the running one. */
  enum Request {
    OPEN,
    STOP;

    private Path file(InstallFolder install) {
      return install.data().resolve("launcher." + name().toLowerCase(Locale.ROOT));
    }
  }

  private static final Logger log = Logger.getLogger(RunningLauncher.class.getName());

  /** Past the content: Windows stops others from reading what is locked. */
  private static final long LOCKED_BYTE = Long.MAX_VALUE - 1;

  private final InstallFolder install;

  /**
   * Kept while this is the running launcher: a channel nobody refers to is closed, lock and all.
   */
  private @Nullable FileChannel claimed;

  RunningLauncher(InstallFolder install) {
    this.install = install;
  }

  /** Whether this process is now the running launcher. It stays so until it exits. */
  boolean claim() throws IOException {
    if (claimed != null) {
      return true;
    }
    FileChannel channel =
        FileChannel.open(lockFile(), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
    FileLock lock;
    try {
      lock = channel.tryLock(LOCKED_BYTE, 1, false);
    } catch (OverlappingFileLockException e) {
      lock = null;
    }
    if (lock == null) {
      channel.close();
      return false;
    }
    claimed = channel;
    channel.truncate(0);
    channel.write(
        ByteBuffer.wrap(
            Long.toString(ProcessHandle.current().pid()).getBytes(StandardCharsets.US_ASCII)));
    channel.force(true);
    for (Request request : Request.values()) {
      Files.deleteIfExists(request.file(install));
    }
    return true;
  }

  /** Whether {@link #claim} has succeeded here. */
  boolean isClaimed() {
    return claimed != null;
  }

  /** {@link #claim}, for asking again and again: a failure to ask counts as not yet. */
  boolean tryClaim() {
    try {
      return claim();
    } catch (IOException e) {
      log.log(Level.WARNING, "The folder could not be claimed yet", e);
      return false;
    }
  }

  /**
   * Asks the running launcher to stop, and claims the folder once its process has ended. Asks again
   * until then, because a launcher that is only starting drops the requests it finds.
   *
   * @return false when it did not end within {@code limit}
   */
  boolean takeOver(Duration limit) {
    AtomicReference<@Nullable ProcessHandle> holder = new AtomicReference<>();
    boolean taken =
        Waiting.until(
            () -> {
              holder.set(process().orElse(null));
              if (tryClaim()) {
                return true;
              }
              askToStop();
              return false;
            },
            limit,
            () -> false);
    ProcessHandle launcher = holder.get();
    return taken && (launcher == null || MongoServer.hasExited(launcher, limit));
  }

  /** The process that last claimed the folder, when it is still there. */
  Optional<ProcessHandle> process() {
    try {
      return ProcessHandle.of(Long.parseLong(Files.readString(lockFile()).strip()));
    } catch (IOException | NumberFormatException e) {
      log.log(Level.INFO, "The running launcher left no process id", e);
      return Optional.empty();
    }
  }

  private void askToStop() {
    try {
      send(Request.STOP);
    } catch (IOException e) {
      log.log(Level.WARNING, "The stop request could not be written yet", e);
    }
  }

  void send(Request request) throws IOException {
    Files.write(request.file(install), new byte[0]);
  }

  /** Whether the running launcher has not taken the request yet. */
  boolean isWaiting(Request request) {
    return Files.exists(request.file(install));
  }

  /** Takes the request, if one is waiting. */
  boolean take(Request request) {
    try {
      return Files.deleteIfExists(request.file(install));
    } catch (IOException e) {
      log.log(Level.WARNING, "A request could not be taken yet: " + request, e);
      return false;
    }
  }

  private Path lockFile() {
    return install.data().resolve("launcher.lock");
  }
}
