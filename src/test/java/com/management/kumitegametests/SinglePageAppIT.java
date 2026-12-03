package com.management.kumitegametests;

import static org.assertj.core.api.Assertions.assertThat;

import com.management.testsupport.IntegrationTestBase;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * The UI's static build, served beside the API from the folder the configuration names.
 *
 * <p>The folder is a placeholder build that {@code IntegrationTestBase} names in the setting, so
 * what answers here comes from configuration. The paths are written out on purpose, as the role
 * table is in {@code SecurityRulesSliceTest}: reading them from the code would prove the code
 * agrees with itself.
 *
 * <p>Over real HTTP, because a page forwards to {@code index.html}, and only a real server follows
 * the forward and puts it through the security chain again.
 */
@ExtendWith(OutputCaptureExtension.class)
class SinglePageAppIT extends IntegrationTestBase {

  /** What a browser sends for a page. */
  private static final String BROWSER_ACCEPT = "text/html,application/xhtml+xml,*/*;q=0.8";

  private static final String PAGE = "index.html";

  @LocalServerPort private int port;

  private HttpRequest.Builder to(String path) {
    return HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
        .header("Accept", BROWSER_ACCEPT);
  }

  private static String placeholder(String file) throws IOException {
    try (InputStream content =
        SinglePageAppIT.class.getResourceAsStream("/ui-placeholder/" + file)) {
      assertThat(content).as(file).isNotNull();
      return new String(content.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  @ParameterizedTest
  @ValueSource(strings = {"/", "/index.html", "/control", "/display", "/display?game=x"})
  void page_answersTheUiToAnyone(String path) throws Exception {
    HttpResponse<String> response = send(to(path));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.headers().firstValue("Content-Type"))
        .hasValueSatisfying(type -> assertThat(type).startsWith("text/html"));
    assertThat(response.body()).isEqualTo(placeholder(PAGE));
  }

  @ParameterizedTest
  @ValueSource(strings = {"assets/app.js", "favicon.svg", "fonts/placeholder.woff2"})
  void file_answersItselfToAnyone(String file) throws Exception {
    HttpResponse<String> response = send(to("/" + file));

    assertThat(response.statusCode()).isEqualTo(200);
    assertThat(response.body()).isEqualTo(placeholder(file));
  }

  /** Permitted, so the caller learns only that the file is not there. */
  @ParameterizedTest
  @ValueSource(strings = {"/favicon.ico", "/assets/missing.js", "/fonts/missing.woff2"})
  void listedFileNotInTheFolder_isNotFound(String path) throws Exception {
    HttpResponse<String> response = send(to(path));

    assertThat(response.statusCode()).isEqualTo(404);
    assertThat(response.body()).isNotEqualTo(placeholder(PAGE));
  }

  /**
   * Denied as any unlisted path always was, to anyone, and never the page. The first is a file in
   * the folder, so only the list decides what is served.
   */
  @ParameterizedTest
  @ValueSource(
      strings = {
        "/unlisted.txt",
        "/other",
        "/control/nested",
        "/display/",
        "/api/v1/unknown",
        "/api/v1/control",
        "/actuator/env"
      })
  void unlistedPath_isDeniedAsBefore(String path) throws Exception {
    HttpResponse<String> anonymous = send(to(path));
    HttpResponse<String> admin = send(to(path).header("Authorization", adminCredentials()));

    assertThat(anonymous.statusCode()).isEqualTo(401);
    assertThat(admin.statusCode()).isEqualTo(403);
    assertThat(anonymous.headers().firstValue("WWW-Authenticate")).isEmpty();
    assertThat(anonymous.body()).isNotEqualTo(placeholder(PAGE));
    assertThat(admin.body()).isNotEqualTo(placeholder(PAGE));
  }

  /**
   * A folder with no page at startup is named in a warning, and a build copied in after startup is
   * served at once, at {@code /} too, with no restart. Started by hand, because the folder must be
   * empty when the application starts. The output, because logging restarts with the application,
   * and only the folder's own name, because an earlier test under {@code prod} leaves it JSON.
   */
  @Test
  void folderFilledAfterStartup_isServedWithNoRestart(@TempDir Path folder, CapturedOutput output)
      throws Exception {
    try (ConfigurableApplicationContext application =
        startApplication(
            replicaSetUri(),
            Map.of("spring.web.resources.static-locations", folder.toUri().toString()))) {
      assertThat(output.getAll().lines().filter(line -> line.contains("UiFolderCheck")))
          .singleElement()
          .satisfies(line ->
              assertThat(line)
                  .contains("WARN")
                  .contains(folder.getFileName().toString())
                  .contains("holds no readable index.html"));

      Files.writeString(folder.resolve(PAGE), placeholder(PAGE));

      for (String page : new String[] {"/", "/control"}) {
        HttpResponse<String> response =
            send(request(application, page).header("Accept", BROWSER_ACCEPT));

        assertThat(response.statusCode()).as(page).isEqualTo(200);
        assertThat(response.body()).as(page).isEqualTo(placeholder(PAGE));
      }
    }
  }

  /** A public read answers {@code GET} only, as on the API. */
  @ParameterizedTest
  @CsvSource({"POST, /", "POST, /control", "PUT, /index.html", "DELETE, /assets/app.js", "HEAD, /"})
  void otherMethod_isDenied(String method, String path) throws Exception {
    HttpResponse<String> response = send(to(path).method(method, BodyPublishers.noBody()));

    assertThat(response.statusCode()).isEqualTo(401);
  }
}
