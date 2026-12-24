package com.management.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Only which process counts as the launcher's own. {@link LauncherIT} covers the rest. */
class MongoServerTest {

  @TempDir private Path folder;

  @Test
  void runs_theProgramOfTheProcess_isTrue() {
    ProcessHandle self = ProcessHandle.current();

    assertThat(MongoServer.runs(self, Path.of(self.info().command().orElseThrow()))).isTrue();
  }

  /** The same name in another folder is another program, and is never stopped. */
  @Test
  void runs_sameNameInAnotherFolder_isFalse() throws IOException {
    ProcessHandle self = ProcessHandle.current();
    Path name = Path.of(self.info().command().orElseThrow()).getFileName();
    Path namesake = Files.createFile(folder.resolve(name));

    assertThat(MongoServer.runs(self, namesake)).isFalse();
  }
}
