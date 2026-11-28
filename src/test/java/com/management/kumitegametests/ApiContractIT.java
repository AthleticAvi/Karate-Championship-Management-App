package com.management.kumitegametests;

import static com.management.testsupport.IntegrationTestBase.request;
import static com.management.testsupport.IntegrationTestBase.send;
import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.management.testsupport.IntegrationTestBase;
import io.swagger.v3.core.util.Yaml;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.context.ConfigurableApplicationContext;

/**
 * The committed API contract, {@code api/openapi.yaml}, is the description the code generates.
 *
 * <p>A client builds against the file, so a change to the API shows in a pull request as a change
 * to it. The file is never edited by hand: {@link #REGENERATE} writes it.
 *
 * <p>The parsed content is compared, not the text, so the order of keys never fails it. Read and
 * written with the generator's own YAML mapper, Jackson 2, which is why Jackson 2 appears here.
 */
class ApiContractIT {

  /** The one command that writes the generated description to the contract. */
  static final String REGENERATE = "mvn verify -Dit.test=ApiContractIT -Dapi-contract.write=true";

  /** Relative to the project root, where the build runs the tests. */
  private static final String CONTRACT = "api/openapi.yaml";

  private static final String WRITE = "api-contract.write";

  private static ConfigurableApplicationContext dev;

  @BeforeAll
  static void start() {
    dev =
        IntegrationTestBase.startApplication("dev", IntegrationTestBase.replicaSetUri(), Map.of());
  }

  @AfterAll
  static void stop() {
    dev.close();
  }

  @Test
  void contract_isTheDescriptionTheCodeGenerates() throws Exception {
    JsonNode generated = generated();
    if (Boolean.getBoolean(WRITE)) {
      Files.createDirectories(Path.of(CONTRACT).getParent());
      Files.writeString(Path.of(CONTRACT), Yaml.pretty().writeValueAsString(generated));
    }

    assertThat(Files.exists(Path.of(CONTRACT)))
        .withFailMessage("%s is missing. Write it with: %s", CONTRACT, REGENERATE)
        .isTrue();
    assertThat(Yaml.mapper().readTree(Files.readString(Path.of(CONTRACT))))
        .withFailMessage(
            "%s is not the description the code generates. Regenerate it with %s, and commit it.",
            CONTRACT, REGENERATE)
        .isEqualTo(generated);
  }

  /**
   * The description as served, without its {@code servers}: the generator names the address it was
   * asked at, a random port here. With none, a client resolves the paths against the address it
   * read the description from.
   */
  private static JsonNode generated() throws Exception {
    HttpResponse<String> response = send(request(dev, "/v3/api-docs.yaml").GET());
    assertThat(response.statusCode()).isEqualTo(200);
    ObjectNode description = (ObjectNode) Yaml.mapper().readTree(response.body());
    description.remove("servers");
    return description;
  }
}
