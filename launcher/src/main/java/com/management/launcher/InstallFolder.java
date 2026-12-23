package com.management.launcher;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * The one folder everything lives in, and the path of each thing in it.
 *
 * <p>Found from the launcher's own jar, never from the working directory or the user profile: a
 * shortcut can start anywhere, and an Arabic user name in a profile path can break file handling.
 *
 * @param root the folder the launcher jar is in
 */
record InstallFolder(Path root) {

  /** The folder holding the jar this class was loaded from. */
  static InstallFolder ofThisJar() {
    try {
      return new InstallFolder(
          Path.of(InstallFolder.class.getProtectionDomain().getCodeSource().getLocation().toURI())
              .resolveSibling("")
              .toAbsolutePath());
    } catch (URISyntaxException e) {
      throw new IllegalStateException("The launcher jar has no readable location", e);
    }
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
    return root.resolve("data");
  }

  Path logs() {
    return root.resolve("logs");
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
