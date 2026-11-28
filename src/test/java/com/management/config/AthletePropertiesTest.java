package com.management.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.PropertiesLoaderUtils;

/** The weight limit binds from the real {@code application.properties}, and a bad one stops it. */
class AthletePropertiesTest {

  private static final String KEY = "athletes.weight-limit-kg";

  @EnableConfigurationProperties(AthleteProperties.class)
  static class Binding {}

  private static ApplicationContextRunner runner() {
    return new ApplicationContextRunner().withUserConfiguration(Binding.class);
  }

  @Test
  void shippedLimit_is250Kilograms() throws IOException {
    String shipped =
        PropertiesLoaderUtils.loadProperties(new ClassPathResource("application.properties"))
            .getProperty(KEY);

    runner()
        .withPropertyValues(KEY + "=" + shipped)
        .run(context ->
            assertThat(context.getBean(AthleteProperties.class).weightLimitKg())
                .isEqualByComparingTo(new BigDecimal("250")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"0", "-1", "", "heavy"})
  void badLimit_stopsTheApplication(String bad) {
    runner().withPropertyValues(KEY + "=" + bad).run(context -> assertThat(context).hasFailed());
  }

  @Test
  void missingLimit_stopsTheApplication() {
    runner().run(context -> assertThat(context).hasFailed());
  }
}
