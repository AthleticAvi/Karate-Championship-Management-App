package com.management.athlete.web;

import com.management.config.AthleteProperties;
import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import org.hibernate.validator.constraintvalidation.HibernateConstraintValidatorContext;
import org.jspecify.annotations.Nullable;

/** Holds {@link WithinWeightLimit}. The framework builds it, with the limit from configuration. */
class WeightLimitValidator implements ConstraintValidator<WithinWeightLimit, Double> {

  private final AthleteProperties properties;

  WeightLimitValidator(AthleteProperties properties) {
    this.properties = properties;
  }

  @Override
  public boolean isValid(@Nullable Double weightKg, ConstraintValidatorContext context) {
    context
        .unwrap(HibernateConstraintValidatorContext.class)
        .addMessageParameter("limit", properties.weightLimitKg().toPlainString());
    return weightKg == null
        || weightKg.isNaN()
        || weightKg <= properties.weightLimitKg().doubleValue();
  }
}
