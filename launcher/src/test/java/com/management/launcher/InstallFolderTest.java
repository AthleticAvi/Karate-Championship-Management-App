package com.management.launcher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InstallFolderTest {

  @TempDir private Path root;

  @Test
  void missingFile_whenOneIsGone_namesIt() throws IOException {
    InstallFolder install = new InstallFolder(root, root);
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

  /** Without an administrator nothing can be written to the program's folder. */
  @Test
  void createFolders_onlyAddsDataAndLogs_outsideTheProgram() throws IOException {
    Path program = Files.createDirectory(root.resolve("program"));
    Path written = root.resolve("written");

    new InstallFolder(program, written).createFolders();

    try (var children = Files.list(written)) {
      assertThat(children.map(Path::getFileName).map(Path::toString))
          .containsExactlyInAnyOrder("data", "logs");
    }
    assertThat(program).isEmptyDirectory();
  }

  /** The installer creates and deletes this very folder. */
  @Test
  void written_withNothingSet_isTheMachinesSharedDataFolder() {
    assertThat(InstallFolder.written(new Properties(), Map.of("ProgramData", root.toString())))
        .isEqualTo(root.resolve("KarateScore"));
  }

  @Test
  void written_withTheSettingSet_isThatFolder() {
    Properties settings = new Properties();
    settings.setProperty("launcher.data-folder", root.resolve("chosen").toString());

    assertThat(InstallFolder.written(settings, Map.of("ProgramData", root.toString())))
        .isEqualTo(root.resolve("chosen"));
  }

  @Test
  void written_withoutSharedDataFolder_saysSo() {
    assertThatIllegalStateException()
        .isThrownBy(() -> InstallFolder.written(new Properties(), Map.of()))
        .withMessageContaining("shared data");
  }

  private static void touch(Path file) throws IOException {
    Files.createDirectories(file.getParent());
    Files.createFile(file);
  }
}
