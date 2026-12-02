package com.management.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.support.AbstractAutowireCapableBeanFactory;
import org.springframework.boot.Banner;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;

/**
 * Spring's refusal of a cycle between beans stays on under every profile the application ships:
 * {@code spring.main.allow-circular-references} is never true. The rules against {@code @Lazy} and
 * a bean looked up later rest on it.
 *
 * <p>Each profile is started as Spring Boot starts it, with no beans, so its files, imports and
 * groups all count, and the flag is read from the bean factory Spring refuses the cycle with. The
 * environment variables are dropped, so a variable on a developer's machine cannot change the
 * result. Logging is left alone, or the rest of the suite would log as the last profile started
 * does.
 */
class CircularReferencesTest {

  private static final Pattern PROFILE_FILE =
      Pattern.compile("application-(.+)\\.(properties|ya?ml)");

  /** Every profile with a file of its own, such as {@code application-prod.properties}. */
  static List<String> profiles() throws IOException {
    try (Stream<Path> files = Files.list(Path.of("src/main/resources"))) {
      return files
          .map(file -> PROFILE_FILE.matcher(file.getFileName().toString()))
          .filter(Matcher::matches)
          .map(match -> match.group(1))
          .distinct()
          .toList();
    }
  }

  @Test
  void profiles_findsEveryProfileFile() throws IOException {
    assertThat(profiles()).contains("dev", "local", "prod");
  }

  @ParameterizedTest
  @MethodSource("profiles")
  void circularReferences_areRefusedUnderEveryProfile(String profile) {
    StandardEnvironment environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);

    String loggingSystem = System.setProperty(LoggingSystem.SYSTEM_PROPERTY, LoggingSystem.NONE);
    try (ConfigurableApplicationContext context =
        new SpringApplicationBuilder(NoBeans.class)
            .environment(environment)
            .web(WebApplicationType.NONE)
            .bannerMode(Banner.Mode.OFF)
            .logStartupInfo(false)
            .profiles(profile)
            .run()) {
      assertThat(context.getBeanFactory())
          .isInstanceOfSatisfying(
              AbstractAutowireCapableBeanFactory.class,
              factory -> assertThat(factory.isAllowCircularReferences()).isFalse());
    } finally {
      if (loggingSystem == null) {
        System.clearProperty(LoggingSystem.SYSTEM_PROPERTY);
      } else {
        System.setProperty(LoggingSystem.SYSTEM_PROPERTY, loggingSystem);
      }
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class NoBeans {}
}
