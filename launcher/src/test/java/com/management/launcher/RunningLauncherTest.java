package com.management.launcher;

import static com.management.launcher.RunningLauncher.Request.OPEN;
import static com.management.launcher.RunningLauncher.Request.STOP;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunningLauncherTest {

  private static final Duration LIMIT = Duration.ofSeconds(20);

  @TempDir private Path root;

  private RunningLauncher first;
  private RunningLauncher second;

  @BeforeEach
  void setUp() throws IOException {
    InstallFolder install = new InstallFolder(root, root);
    Files.createDirectories(install.data());
    first = new RunningLauncher(install);
    second = new RunningLauncher(install);
  }

  @Test
  void claim_whileAnotherHoldsTheFolder_isRefusedAndNamesTheHolder() throws IOException {
    assertThat(first.claim()).isTrue();

    assertThat(second.claim()).isFalse();
    assertThat(second.process()).contains(ProcessHandle.current());
  }

  @Test
  void take_sameRequest_onlyOnce() throws IOException {
    second.send(OPEN);

    assertThat(second.isWaiting(OPEN)).isTrue();
    assertThat(first.take(STOP)).isFalse();
    assertThat(first.take(OPEN)).isTrue();
    assertThat(second.isWaiting(OPEN)).isFalse();
    assertThat(first.take(OPEN)).isFalse();
  }

  /** A launcher that is only starting holds the lock, and then drops the requests it finds. */
  @Test
  void takeOver_whenTheRequestWasDropped_asksAgainUntilTheHolderIsGone() throws Exception {
    CompletableFuture<Boolean> taken;
    try (FileChannel holder =
        FileChannel.open(
            new InstallFolder(root, root).data().resolve("launcher.lock"),
            StandardOpenOption.CREATE,
            StandardOpenOption.WRITE)) {
      holder.lock();
      taken = CompletableFuture.supplyAsync(() -> second.takeOver(LIMIT));

      assertThat(Waiting.until(() -> first.take(STOP), LIMIT, () -> false)).isTrue();
      assertThat(Waiting.until(() -> first.take(STOP), LIMIT, () -> false)).isTrue();
      assertThat(taken).isNotDone();
    }

    assertThat(taken.get()).isTrue();
    assertThat(second.isClaimed()).isTrue();
  }

  @Test
  void takeOver_whenTheHolderStays_givesUp() throws IOException {
    assertThat(first.claim()).isTrue();

    assertThat(second.takeOver(Duration.ofMillis(300))).isFalse();
    assertThat(second.isClaimed()).isFalse();
  }

  /** A stop meant for a launcher that is gone must not stop the next one. */
  @Test
  void claim_dropsRequestsFromBefore() throws IOException {
    second.send(STOP);

    assertThat(first.claim()).isTrue();

    assertThat(first.take(STOP)).isFalse();
  }
}
