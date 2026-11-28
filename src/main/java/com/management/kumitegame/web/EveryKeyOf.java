package com.management.kumitegame.web;

import jakarta.validation.Constraint;
import jakarta.validation.Payload;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * A map holds a key for every constant of an enum. A missing one is a field error at its key, such
 * as {@code pointValues[WAZA_ARI]}, the way a missing field is named. A null map is left to
 * {@code @NotNull}.
 *
 * <p>The API description states the keys as the map's {@code required}: see {@code
 * com.management.web.RecordSchemaConverter}.
 */
@Target({ElementType.FIELD, ElementType.PARAMETER, ElementType.TYPE_USE})
@Retention(RetentionPolicy.RUNTIME)
@Constraint(validatedBy = EveryKeyValidator.class)
public @interface EveryKeyOf {

  /** The enum whose every constant is a key. */
  Class<? extends Enum<?>> value();

  String message() default "must have a value";

  Class<?>[] groups() default {};

  Class<? extends Payload>[] payload() default {};
}
