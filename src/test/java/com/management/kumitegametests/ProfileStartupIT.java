package com.management.kumitegametests;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assumptions.assumeThat;

import com.management.KumiteGameStarter;
import com.management.config.StartupSettingsCheck;
import com.management.testsupport.IntegrationTestBase;
import com.mongodb.ConnectionString;
import java.io.IOException;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.file.Path;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.mongodb.autoconfigure.MongoConnectionDetails;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.core.env.StandardEnvironment;
import org.w3c.dom.NodeList;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Which profile the application starts under decides whether it starts at all.
 *
 * <p>Starts the application by hand: a failed start is the expected result here. The environment
 * variables are dropped, so a {@code MONGO_URI} on a developer's machine cannot change the result.
 * The one test of {@code main} cannot drop them, so it does not run with a profile already set.
 *
 * <p>Each application started through the builder is asked, as one built on {@code
 * IntegrationTestBase} is, whether its bean factory refuses a cycle between beans, and fails the
 * test if not. The test of {@code main} expects no start, so it has nothing to ask.
 */
@ExtendWith(OutputCaptureExtension.class)
class ProfileStartupIT {

  private static final String ADMIN_NAME = "--ADMIN_USERNAME=" + IntegrationTestBase.ADMIN;
  private static final String ADMIN_PASSWORD = "--ADMIN_PASSWORD=" + IntegrationTestBase.PASSWORD;

  @Test
  void main_withNoProfile_refusesAndSaysWhatToSet() {
    assumeThat(System.getenv("SPRING_PROFILES_ACTIVE")).isNull();

    assertThatThrownBy(() -> KumiteGameStarter.main(new String[] {"--server.port=0"}))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("No profile is set")
        .hasMessageContaining("SPRING_PROFILES_ACTIVE");
  }

  @Test
  void startup_underProdWithoutMongoUri_failsNamingIt() {
    assertThatThrownBy(() -> start("prod", "--server.port=0"))
        .hasMessageContaining("Could not resolve placeholder 'MONGO_URI'");
  }

  @Test
  void startup_underProfileWithNoFile_refuses() {
    assertThatThrownBy(() -> start("prd", "--server.port=0"))
        .hasMessageContaining("prd")
        .hasMessageContaining("no datastore address");
  }

  @ParameterizedTest
  @ValueSource(strings = {"dev", "local", "prod"})
  void startup_withEmptyMongoUri_failsNamingIt(String profile) {
    assertThatThrownBy(() -> start(profile, "--server.port=0", "--MONGO_URI="))
        .hasMessageContaining("MONGO_URI is empty");
  }

  @Test
  void startup_underProdWithMongoUri_usesIt() {
    String uri = IntegrationTestBase.replicaSetUri();

    try (ConfigurableApplicationContext context =
        start("prod", "--server.port=0", "--MONGO_URI=" + uri, ADMIN_NAME, ADMIN_PASSWORD)) {
      assertThat(context.getBean(MongoConnectionDetails.class).getConnectionString())
          .hasToString(uri);
    }
  }

  /** The line a log service would read: the ID, and the fields, as JSON. */
  @Test
  void prod_writesTheRequestLineAsJsonCarryingItsId(CapturedOutput output) throws Exception {
    String uri = IntegrationTestBase.replicaSetUri();

    try (ConfigurableApplicationContext context =
        start("prod", "--server.port=0", "--MONGO_URI=" + uri, ADMIN_NAME, ADMIN_PASSWORD)) {
      String port = context.getEnvironment().getProperty("local.server.port");
      HttpRequest request =
          HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/athletes/none"))
              .header("X-Correlation-ID", "prod-log-check")
              .build();
      try (HttpClient client = HttpClient.newHttpClient()) {
        client.send(request, BodyHandlers.discarding());
      }
    }

    JsonNode line =
        output
            .getOut()
            .lines()
            .filter(text -> text.contains("prod-log-check"))
            .map(JsonMapper.shared()::readTree)
            .findFirst()
            .orElseThrow();
    assertThat(line.get("message").asString()).isEqualTo("Request completed");
    assertThat(line.get("correlationId").asString()).isEqualTo("prod-log-check");
    assertThat(line.get("route").asString()).isEqualTo("/api/v1/athletes/{athleteId}");
    assertThat(line.get("status").asInt()).isEqualTo(404);
  }

  /** The first Admin needs the datastore, so the refusal comes from a real one. */
  @ParameterizedTest
  @ValueSource(strings = {"local", "prod"})
  void startup_withNoAdminAndNoValues_failsNamingThem(String profile) {
    String uri = IntegrationTestBase.replicaSetUri();

    assertThatThrownBy(() ->
            start(profile, "--server.port=0", "--MONGO_URI=" + uri, "--MONGO_DB=profile-no-admin"))
        .hasStackTraceContaining("ADMIN_USERNAME")
        .hasStackTraceContaining("ADMIN_PASSWORD");
  }

  /**
   * On the laptop the application answers this machine alone. Every other address of this machine
   * is refused, which is what another machine on the venue network would reach.
   */
  @Test
  void local_answersOnLoopbackOnly_atTheConfiguredPort() throws Exception {
    List<InetAddress> otherAddresses = addressesOtherThanLoopback();
    assumeThat(otherAddresses).as("a network address other than loopback").isNotEmpty();
    int port = freePort();
    String uri = IntegrationTestBase.replicaSetUri();

    try (ConfigurableApplicationContext context =
        start("local", "--server.port=" + port, "--MONGO_URI=" + uri, ADMIN_NAME, ADMIN_PASSWORD)) {
      HttpRequest readiness =
          HttpRequest.newBuilder(
                  URI.create("http://127.0.0.1:" + port + "/actuator/health/readiness"))
              .build();
      try (HttpClient client = HttpClient.newHttpClient()) {
        assertThat(client.send(readiness, BodyHandlers.discarding()).statusCode()).isEqualTo(200);
      }
      for (InetAddress address : otherAddresses) {
        assertThatThrownBy(() -> connect(address, port))
            .as("connecting through %s", address)
            .isInstanceOf(ConnectException.class);
      }
    }
  }

  /** No beans, so nothing connects: the bundled MongoDB need not be running. */
  @Test
  void local_withNothingSet_usesLoopbackAndTheBundledReplicaSet() {
    try (ConfigurableApplicationContext context =
        IntegrationTestBase.refusingCircularReferences(
            application(NoBeans.class, "local").web(WebApplicationType.NONE).run())) {
      Environment environment = context.getEnvironment();
      ConnectionString connection =
          new ConnectionString(environment.getRequiredProperty("spring.mongodb.uri"));

      assertThat(connection.getHosts()).containsExactly("127.0.0.1:27027");
      assertThat(connection.getRequiredReplicaSetName()).isEqualTo("rs0");
      assertThat(environment.getProperty("server.address")).isEqualTo("127.0.0.1");
      assertThat(environment.getProperty("server.port")).isEqualTo("8787");
    }
  }

  /** No beans, so nothing connects: a database on this machine cannot change the result. */
  @Test
  void dev_withNothingSet_targetsTheLocalReplicaSet() {
    try (ConfigurableApplicationContext context =
        IntegrationTestBase.refusingCircularReferences(
            application(NoBeans.class, "dev").web(WebApplicationType.NONE).run())) {
      ConnectionString connection =
          new ConnectionString(context.getEnvironment().getRequiredProperty("spring.mongodb.uri"));

      assertThat(connection.getHosts()).containsExactly("localhost:27017");
      assertThat(connection.getRequiredReplicaSetName()).isEqualTo("rs0");
    }
  }

  @Test
  void mavenRun_startsUnderDev() throws Exception {
    NodeList profile =
        DocumentBuilderFactory.newInstance()
            .newDocumentBuilder()
            .parse(Path.of("pom.xml").toFile())
            .getElementsByTagName("spring-boot.run.profiles");

    assertThat(profile.getLength()).isEqualTo(1);
    assertThat(profile.item(0).getTextContent()).isEqualTo("dev");
  }

  private static ConfigurableApplicationContext start(String profile, String... args) {
    return IntegrationTestBase.refusingCircularReferences(
        application(KumiteGameStarter.class, profile).run(args));
  }

  private static SpringApplicationBuilder application(Class<?> source, String profile) {
    StandardEnvironment environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
    return new SpringApplicationBuilder(source)
        .environment(environment)
        .initializers(new StartupSettingsCheck())
        .profiles(profile);
  }

  /** A port nothing listens on now, so the test names the port the way the launcher would. */
  private static int freePort() throws IOException {
    try (ServerSocket socket = new ServerSocket(0)) {
      return socket.getLocalPort();
    }
  }

  /** Every address of this machine's working interfaces that another machine could reach. */
  private static List<InetAddress> addressesOtherThanLoopback() throws SocketException {
    return NetworkInterface.networkInterfaces()
        .filter(ProfileStartupIT::isUp)
        .flatMap(NetworkInterface::inetAddresses)
        .filter(address -> !address.isLoopbackAddress() && !address.isLinkLocalAddress())
        .toList();
  }

  /** An interface whose state cannot be read is left out, as one that is down. */
  private static boolean isUp(NetworkInterface network) {
    try {
      return network.isUp();
    } catch (SocketException unreadable) {
      return false;
    }
  }

  private static void connect(InetAddress address, int port) throws IOException {
    try (Socket socket = new Socket()) {
      socket.connect(new InetSocketAddress(address, port), 5_000);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class NoBeans {}
}
