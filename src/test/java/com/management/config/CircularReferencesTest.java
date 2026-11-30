package com.management.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.support.AbstractAutowireCapableBeanFactory;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Spring's refusal of a cycle between beans stays on under every profile: {@code
 * spring.main.allow-circular-references} is never true. The rules against {@code @Lazy} and a bean
 * looked up later rest on it.
 *
 * <p>Each profile is started as Spring Boot starts it, with no beans, so its files, imports and
 * groups all count, and the flag is read from the bean factory Spring refuses the cycle with. The
 * environment variables are dropped, so a developer's machine cannot change the result. Logging is
 * left alone, or the rest of the suite would log as the last profile started does.
 */
class CircularReferencesTest {

  /** Every profile with a file of its own, such as {@code application-prod.properties}. */
  static List<String> profiles() throws IOException {
    Resource[] files =
        new PathMatchingResourcePatternResolver().getResources("classpath*:application-*.*");
    return Arrays.stream(files)
        .map(Resource::getFilename)
        .filter(Objects::nonNull)
        .map(name -> name.substring("application-".length(), name.lastIndexOf('.')))
        .distinct()
        .toList();
  }

  @Test
  void profiles_findsEveryProfileFile() throws IOException {
    assertThat(profiles()).contains("dev", "prod");
  }

  @ParameterizedTest
  @MethodSource("profiles")
  void circularReferences_areRefusedUnderEveryProfile(String profile) {
    StandardEnvironment environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);

    System.setProperty(LoggingSystem.SYSTEM_PROPERTY, LoggingSystem.NONE);
    try (ConfigurableApplicationContext context =
        new SpringApplicationBuilder(NoBeans.class)
            .environment(environment)
            .web(WebApplicationType.NONE)
            .profiles(profile)
            .run()) {
      assertThat(context.getBeanFactory())
          .isInstanceOfSatisfying(
              AbstractAutowireCapableBeanFactory.class,
              factory -> assertThat(factory.isAllowCircularReferences()).isFalse());
    } finally {
      System.clearProperty(LoggingSystem.SYSTEM_PROPERTY);
    }
  }

  @Configuration(proxyBeanMethods = false)
  static class NoBeans {}
}
