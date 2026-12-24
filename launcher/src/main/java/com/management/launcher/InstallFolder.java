package com.management.launcher;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * The two folders an install has, and the path of each thing in them.
 *
 * <p>The program's folder is found from the launcher's own jar, and what it writes goes to the
 * folder Windows has for the data of all users. Never the working directory or the user profile: a
 * shortcut can start anywhere, and an Arabic user name in a profile path can break file handling.
 *
 * @param root the folder the launcher jar is in, which only an administrator can write to
 * @param written the folder for everything the program writes
 */
record InstallFolder(Path root, Path written) {

  /** The system property that puts what is written somewhere else, for a test. */
  static final String WRITTEN = "launcher.data-folder";

  /** The installer creates and removes the same folder. */
  private static final String NAME = "KarateScore";

  /** The folder holding the jar this class was loaded from. */
  static InstallFolder ofThisJar() {
    try {
      return at(
          Path.of(InstallFolder.class.getProtectionDomain().getCodeSource().getLocation().toURI())
              .resolveSibling("")
              .toAbsolutePath());
    } catch (URISyntaxException e) {
      throw new IllegalStateException("The launcher jar has no readable location", e);
    }
  }

  /** The program in {@code root}, with the folder this machine keeps its data in. */
  static InstallFolder at(Path root) {
    return new InstallFolder(root, written(System.getProperties(), System.getenv()));
  }

  static Path written(Properties settings, Map<String, String> environment) {
    String chosen = settings.getProperty(WRITTEN, "");
    if (!chosen.isBlank()) {
      return Path.of(chosen).toAbsolutePath();
    }
    String shared = environment.get("ProgramData");
    if (shared == null || shared.isBlank()) {
      throw new IllegalStateException("Windows names no folder for shared data");
    }
    return Path.of(shared).resolve(NAME);
  }

  Path mongod() {
    return root.resolve("mongodb").resolve("bin").resolve("mongod.exe");
  }

  Path ui() {
    return root.resolve("ui");
  }

  Path database() {
    return data().resolve("db");
  }

  Path browserProfile() {
    return data().resolve("edge");
  }

  Path serverWork() {
    return data().resolve("tomcat");
  }

  Path data() {
    return written.resolve("data");
  }

  Path logs() {
    return written.resolve("logs");
  }

  /** The first program file that is not there, as an incomplete install leaves it. */
  Optional<Path> missingFile() {
    return Stream.of(
            mongod(), root.resolve("app.jar"), root.resolve("lib"), ui().resolve("index.html"))
        .filter(path -> !Files.exists(path))
        .findFirst();
  }

  void createFolders() throws IOException {
    for (Path folder : new Path[] {database(), browserProfile(), serverWork(), logs()}) {
      Files.createDirectories(folder);
    }
  }
}
