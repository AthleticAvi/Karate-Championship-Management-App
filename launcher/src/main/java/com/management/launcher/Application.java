package com.management.launcher;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.reflect.InvocationTargetException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipException;
import javax.management.InstanceNotFoundException;
import javax.management.JMException;
import javax.management.MBeanServer;
import javax.management.MalformedObjectNameException;
import javax.management.ObjectName;
import org.jspecify.annotations.Nullable;

/**
 * The application, run inside this process under its {@code local} profile.
 *
 * <p>Its settings are system properties, which the framework reads before environment variables, so
 * nothing on the machine can change them. The framework's own admin bean closes it, and its
 * shutdown hook is off: MongoDB must outlive it, and two hooks run in no order.
 */
final class Application {

  /** How a start ended, when nothing is broken. */
  enum Start {
    STARTED,
    ADMIN_REFUSED
  }

  private static final Logger log = Logger.getLogger(Application.class.getName());

  private static final String MAIN_CLASS = "com.management.KumiteGameStarter";
  private static final String ADMIN_USERNAME = "ADMIN_USERNAME";
  private static final String ADMIN_PASSWORD = "ADMIN_PASSWORD";
  private static final String ADMIN_SETTINGS = "accounts.first-admin";
  private static final Duration PROBE_LIMIT = Duration.ofSeconds(5);
  private static final int OK = 200;

  private final InstallFolder install;
  private final LauncherSettings settings;
  private final MBeanServer beans = ManagementFactory.getPlatformMBeanServer();
  private final ObjectName admin;

  Application(InstallFolder install, LauncherSettings settings) {
    this.install = install;
    this.settings = settings;
    try {
      this.admin = new ObjectName("org.springframework.boot:type=Admin,name=SpringApplication");
    } catch (MalformedObjectNameException e) {
      throw new IllegalStateException(e);
    }
  }

  /**
   * Starts it and returns once it is up.
   *
   * @param firstAdmin the Admin to create, or null when one exists
   */
  Start start(@Nullable FirstAdmin firstAdmin) {
    LauncherLog.handOver();
    properties().forEach(System::setProperty);
    if (firstAdmin != null) {
      System.setProperty(ADMIN_USERNAME, firstAdmin.username());
      System.setProperty(ADMIN_PASSWORD, firstAdmin.password());
    }
    try {
      Class.forName(MAIN_CLASS)
          .getMethod("main", String[].class)
          .invoke(null, (Object) new String[0]);
      return Start.STARTED;
    } catch (InvocationTargetException e) {
      if (firstAdmin != null && isAboutTheAdmin(e)) {
        log.log(Level.WARNING, "The application refused the first Admin", e);
        return Start.ADMIN_REFUSED;
      }
      throw new LauncherException(
          isDamage(e) ? Message.FILES_DAMAGED : Message.APP_FAILED, install.logs().toString(), e);
    } catch (ReflectiveOperationException | LinkageError e) {
      throw new LauncherException(Message.FILES_DAMAGED, install.root().toString(), e);
    } finally {
      System.clearProperty(ADMIN_USERNAME);
      System.clearProperty(ADMIN_PASSWORD);
    }
  }

  private Map<String, String> properties() {
    return Map.ofEntries(
        Map.entry("spring.profiles.active", "local"),
        Map.entry("spring.config.location", "classpath:/"),
        Map.entry("server.address", "127.0.0.1"),
        Map.entry("server.port", Integer.toString(settings.appPort())),
        Map.entry("server.tomcat.basedir", install.serverWork().toString()),
        Map.entry(
            "MONGO_URI",
            "mongodb://127.0.0.1:"
                + settings.mongoPort()
                + "/?replicaSet="
                + MongoCommands.REPLICA_SET),
        Map.entry("MONGO_DB", settings.database()),
        Map.entry("UI_LOCATION", install.ui().toUri().toString()),
        Map.entry("logging.file.name", install.logs().resolve("app.log").toString()),
        Map.entry("logging.console.enabled", "false"),
        Map.entry("spring.application.admin.enabled", "true"),
        Map.entry("spring.main.register-shutdown-hook", "false"));
  }

  private static boolean isAboutTheAdmin(Throwable failure) {
    return hasCause(
        failure,
        cause -> {
          String message = String.valueOf(cause.getMessage());
          return message.contains(ADMIN_USERNAME)
              || message.contains(ADMIN_PASSWORD)
              || message.contains(ADMIN_SETTINGS);
        });
  }

  private static boolean isDamage(Throwable failure) {
    return hasCause(
        failure,
        cause ->
            cause instanceof LinkageError
                || cause instanceof ClassNotFoundException
                || cause instanceof ZipException);
  }

  private static boolean hasCause(Throwable failure, Predicate<Throwable> matches) {
    for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
      if (matches.test(cause)) {
        return true;
      }
    }
    return false;
  }

  /** Whether it said it is ready to work, its database included, within {@code limit}. */
  boolean isReadyWithin(Duration limit, BooleanSupplier abandoned) {
    try (HttpClient client =
        HttpClient.newBuilder()
            .proxy(HttpClient.Builder.NO_PROXY)
            .connectTimeout(PROBE_LIMIT)
            .build()) {
      HttpRequest probe =
          HttpRequest.newBuilder(address("/actuator/health/readiness"))
              .timeout(PROBE_LIMIT)
              .build();
      return Waiting.until(() -> isUp(client, probe), limit, abandoned);
    }
  }

  private static boolean isUp(HttpClient client, HttpRequest probe) {
    try {
      return client.send(probe, HttpResponse.BodyHandlers.discarding()).statusCode() == OK;
    } catch (IOException notYet) {
      log.log(Level.FINE, "The application does not answer yet", notYet);
      return false;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while waiting for the application", e);
    }
  }

  URI controlPage() {
    return address("/control");
  }

  private URI address(String path) {
    return URI.create("http://127.0.0.1:" + settings.appPort() + path);
  }

  /** Whether it has started and nothing has closed it. */
  boolean isRunning() {
    return beans.isRegistered(admin);
  }

  /** Closes it, letting requests in progress finish. Returns when it is closed. */
  void stop() {
    if (!isRunning()) {
      return;
    }
    try {
      beans.invoke(admin, "shutdown", null, null);
      log.info("The application has closed");
    } catch (InstanceNotFoundException closedMeanwhile) {
      log.log(Level.FINE, "The application was already closed", closedMeanwhile);
    } catch (JMException e) {
      log.log(Level.WARNING, "The application did not close cleanly", e);
    }
  }
}
