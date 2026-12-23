package com.management.launcher;

import static com.management.launcher.RunningLauncher.Request.OPEN;
import static com.management.launcher.RunningLauncher.Request.STOP;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RunningLauncherTest {

  @TempDir private Path root;

  private RunningLauncher first;
  private RunningLauncher second;

  @BeforeEach
  void setUp() throws IOException {
    InstallFolder install = new InstallFolder(root);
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

  /** A stop meant for a launcher that is gone must not stop the next one. */
  @Test
  void claim_dropsRequestsFromBefore() throws IOException {
    second.send(STOP);

    assertThat(first.claim()).isTrue();

    assertThat(first.take(STOP)).isFalse();
  }
}
