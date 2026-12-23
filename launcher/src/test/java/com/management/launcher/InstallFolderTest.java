package com.management.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InstallFolderTest {

  @TempDir private Path root;

  @Test
  void missingFile_whenOneIsGone_namesIt() throws IOException {
    InstallFolder install = new InstallFolder(root);
    final Path mongod = root.resolve("mongodb/bin/mongod.exe");
    final Path app = root.resolve("app.jar");
    final Path libraries = root.resolve("lib");
    final Path page = root.resolve("ui/index.html");

    assertThat(install.missingFile()).contains(mongod);
    touch(mongod);
    assertThat(install.missingFile()).contains(app);
    touch(app);
    assertThat(install.missingFile()).contains(libraries);
    Files.createDirectory(libraries);
    assertThat(install.missingFile()).contains(page);
    touch(page);
    assertThat(install.missingFile()).isEmpty();
  }

  /** An upgrade replaces everything but the data, so nothing written may land elsewhere. */
  @Test
  void createFolders_onlyAddsDataAndLogs() throws IOException {
    new InstallFolder(root).createFolders();

    try (var children = Files.list(root)) {
      assertThat(children.map(Path::getFileName).map(Path::toString))
          .containsExactlyInAnyOrder("data", "logs");
    }
  }

  private static void touch(Path file) throws IOException {
    Files.createDirectories(file.getParent());
    Files.createFile(file);
  }
}
