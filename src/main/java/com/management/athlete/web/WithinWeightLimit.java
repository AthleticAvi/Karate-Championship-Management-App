package com.management.athlete.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A weight at most the configured limit, {@code athletes.weight-limit-kg}. Infinity is above it, so
 * {@code "Infinity"} and {@code 1e400}, which Jackson reads as infinity, are refused. Null and NaN
 * are left to the other constraints.
 *
 * <p>The limit comes from configuration, so no standard constraint can hold it, and the API
 * description states it as the field's {@code maximum}: see {@code
 * com.management.web.RecordSchemaConverter}.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = WeightLimitValidator.class)
public @interface WithinWeightLimit {

  String message() default "must be at most {limit} kg";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}
