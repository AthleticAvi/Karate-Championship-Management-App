package com.management.config;

import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.web.WebProperties;
import org.springframework.core.io.DefaultResourceLoader;

/** What the startup log says about the UI folder, for each state it can be in. */
class UiFolderCheckTest {

  private final Logger log = (Logger) LoggerFactory.getLogger(UiFolderCheck.class);
  private final ListAppender<ILoggingEvent> lines = new ListAppender<>();

  @TempDir private Path temp;

  @BeforeEach
  void setUp() {
    lines.start();
    log.addAppender(lines);
  }

  @AfterEach
  void tearDown() {
    log.detachAppender(lines);
  }

  private static void check(String... locations) {
    WebProperties web = new WebProperties();
    web.getResources().setStaticLocations(locations);
    new UiFolderCheck(web, new DefaultResourceLoader()).warnWhenTheUiIsMissing();
  }

  private static String location(Path folder) {
    return folder.toUri().toString();
  }

  private static Path withIndex(Path folder) throws IOException {
    Files.createDirectories(folder);
    Files.writeString(folder.resolve("index.html"), "<!doctype html>");
    return folder;
  }

  @Test
  void missingFolder_logsOneWarningNamingIt() {
    Path missing = temp.resolve("ui");

    check(location(missing));

    assertThat(lines.list)
        .singleElement()
        .satisfies(line -> {
          assertThat(line.getLevel()).isEqualTo(Level.WARN);
          assertThat(line.getFormattedMessage())
              .contains(missing.toString())
              .contains("does not exist")
              .contains("UI_LOCATION")
              .contains("spring.web.resources.static-locations");
        });
  }

  @Test
  void folderWithoutIndex_logsOneWarningNamingIt() throws IOException {
    Path empty = Files.createDirectories(temp.resolve("ui"));
    Files.writeString(empty.resolve("favicon.svg"), "<svg/>");

    check(location(empty));

    assertThat(lines.list)
        .singleElement()
        .satisfies(line -> {
          assertThat(line.getLevel()).isEqualTo(Level.WARN);
          assertThat(line.getFormattedMessage())
              .contains(empty.toString())
              .contains("holds no readable index.html");
        });
  }

  @Test
  void folderWithIndex_logsNothing() throws IOException {
    check(location(withIndex(temp.resolve("ui"))));

    assertThat(lines.list).isEmpty();
  }

  /** Not the setting's text: the folder the working directory makes of it. */
  @Test
  void relativeFolder_isNamedAsTheWorkingDirectoryResolvesIt() {
    String relative = "ui-folder-check-" + temp.getFileName();

    check("file:" + relative + "/");

    assertThat(lines.list)
        .singleElement()
        .satisfies(line ->
            assertThat(line.getFormattedMessage())
                .contains(Path.of(relative).toAbsolutePath().toString()));
  }

  /**
   * A character the file system refuses, as {@code |} is on Windows, still gets the warning: the
   * check never stops startup.
   */
  @Test
  void folderWithCharacterTheFileSystemRefuses_logsOneWarningNamingIt() {
    check("file:bad|name-" + temp.getFileName() + "/");

    assertThat(lines.list)
        .singleElement()
        .satisfies(line -> assertThat(line.getFormattedMessage()).contains("bad|name"));
  }

  /** The framework serves {@code index.html} from the first folder that holds it. */
  @Test
  void severalFolders_oneWithIndex_logsNothing() throws IOException {
    check(location(temp.resolve("missing")), location(withIndex(temp.resolve("ui"))));

    assertThat(lines.list).isEmpty();
  }

  @Test
  void severalFolders_noneWithIndex_warnsOnceForEach() throws IOException {
    Path missing = temp.resolve("missing");
    Path empty = Files.createDirectories(temp.resolve("empty"));

    check(location(missing), location(empty));

    assertThat(lines.list)
        .extracting(ILoggingEvent::getFormattedMessage)
        .satisfiesExactly(
            first -> assertThat(first).contains(missing.toString()).contains("does not exist"),
            second ->
                assertThat(second)
                    .contains(empty.toString())
                    .contains("holds no readable index.html"));
  }
}
