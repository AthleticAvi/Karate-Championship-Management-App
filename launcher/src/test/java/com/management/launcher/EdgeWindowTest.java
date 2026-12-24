package com.management.launcher;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EdgeWindowTest {

  @TempDir private Path folder;

  @Test
  void find_whenEdgeIsInOneOfItsPlaces_returnsIt() throws IOException {
    Path edge = folder.resolve("Microsoft/Edge/Application/msedge.exe");
    Files.createDirectories(edge.getParent());
    Files.createFile(edge);

    assertThat(EdgeWindow.find(Map.of("LOCALAPPDATA", folder.toString()))).contains(edge);
  }

  @Test
  void find_whenEdgeIsNowhere_isEmpty() {
    assertThat(EdgeWindow.find(Map.of("ProgramFiles", folder.toString()))).isEmpty();
    assertThat(EdgeWindow.find(Map.of())).isEmpty();
  }

  @Test
  void command_opensAnAppWindowThatKeepsToItsOwnProfileAndSignsNobodyIn() {
    assertThat(
            EdgeWindow.command(
                Path.of("msedge.exe"), URI.create("http://127.0.0.1:8787/control"), folder))
        .containsExactly(
            "msedge.exe",
            "--app=http://127.0.0.1:8787/control",
            "--user-data-dir=" + folder,
            "--no-first-run",
            "--disable-sync");
  }
}
