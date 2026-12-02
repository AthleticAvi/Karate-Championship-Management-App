package com.management.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Duration;
import java.util.Properties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

/** A stream's settings bind from the real {@code application.properties}, and bad ones stop it. */
class GameStreamPropertiesTest {

  private static final String TIMEOUT = "game-stream.timeout";
  private static final String HEARTBEAT = "game-stream.heartbeat";

  @EnableConfigurationProperties(GameStreamProperties.class)
  static class Binding {}

  private static ApplicationContextRunner runner() {
    return new ApplicationContextRunner().withUserConfiguration(Binding.class);
  }

  @Test
  void shippedSettings_areThirtyMinutesAndTwentySeconds() throws IOException {
    Properties shipped =
        PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"));

    runner()
        .withPropertyValues(
            TIMEOUT + "=" + shipped.getProperty(TIMEOUT),
            HEARTBEAT + "=" + shipped.getProperty(HEARTBEAT))
        .run(context -> {
          GameStreamProperties bound = context.getBean(GameStreamProperties.class);
          assertThat(bound.timeout()).isEqualTo(Duration.ofMinutes(30));
          assertThat(bound.heartbeat()).isEqualTo(Duration.ofSeconds(20));
        });
  }

  /** Each a positive duration, and the heartbeat comes before the stream times out. */
  @ParameterizedTest
  @CsvSource({"0s, 1s", "30m, 0s", "10s, 10s", "10s, 20s", "-1s, 1s", "soon, 1s"})
  void badSettings_stopTheApplication(String timeout, String heartbeat) {
    runner()
        .withPropertyValues(TIMEOUT + "=" + timeout, HEARTBEAT + "=" + heartbeat)
        .run(context -> assertThat(context).hasFailed());
  }

  @Test
  void missingSettings_stopTheApplication() {
    runner().run(context -> assertThat(context).hasFailed());
  }
}
