package com.management.athlete.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.management.config.AthleteProperties;
import jakarta.validation.Configuration;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorFactory;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The weight limit is the one configured, whatever it is: a limit other than the shipped one moves
 * the bound with it. The real validator runs, with this limit given as the framework gives it.
 */
class WeightLimitValidatorTest {

  private static final AthleteProperties LIMIT_OF_100 =
      new AthleteProperties(new BigDecimal("100"));

  private static Set<ConstraintViolation<AthleteRequest>> violations(@Nullable Double weightKg) {
    Configuration<?> configuration = Validation.byDefaultProvider().configure();
    ConstraintValidatorFactory defaults = configuration.getDefaultConstraintValidatorFactory();
    try (ValidatorFactory factory =
        configuration
            .constraintValidatorFactory(
                new ConstraintValidatorFactory() {
                  @Override
                  public <T extends ConstraintValidator<?, ?>> T getInstance(Class<T> key) {
                    return key == WeightLimitValidator.class
                        ? key.cast(new WeightLimitValidator(LIMIT_OF_100))
                        : defaults.getInstance(key);
                  }

                  @Override
                  public void releaseInstance(ConstraintValidator<?, ?> instance) {
                    defaults.releaseInstance(instance);
                  }
                })
            .buildValidatorFactory()) {
      Validator validator = factory.getValidator();
      return validator.validate(new AthleteRequest("Kenji", weightKg));
    }
  }

  @ParameterizedTest
  @ValueSource(doubles = {0.1, 61.5, 100})
  void weightUpToTheConfiguredLimit_isTaken(double weightKg) {
    assertThat(violations(weightKg)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(doubles = {100.000_001, 101, 250, Double.POSITIVE_INFINITY})
  void weightAboveTheConfiguredLimit_isRefused_namingTheLimit(double weightKg) {
    assertThat(violations(weightKg))
        .singleElement()
        .satisfies(violation -> {
          assertThat(violation.getPropertyPath()).hasToString("weightKg");
          assertThat(violation.getMessage()).isEqualTo("must be at most 100 kg");
        });
  }

  /** No weight is allowed, and NaN is refused by the rule that a weight is above zero alone. */
  @Test
  void noWeight_isTaken_andNaN_isLeftToTheOtherConstraint() {
    assertThat(violations(null)).isEmpty();
    assertThat(violations(Double.NaN))
        .singleElement()
        .satisfies(
            violation -> assertThat(violation.getMessage()).isNotEqualTo("must be at most 100 kg"));
  }
}
