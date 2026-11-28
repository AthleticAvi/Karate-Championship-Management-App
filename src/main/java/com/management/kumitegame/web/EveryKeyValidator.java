package com.management.kumitegame.web;

import jakarta.validation.ConstraintValidator;
import jakarta.validation.ConstraintValidatorContext;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;

/** Holds {@link EveryKeyOf}, naming each missing key. */
class EveryKeyValidator implements ConstraintValidator<EveryKeyOf, Map<?, ?>> {

  private List<? extends Enum<?>> keys = List.of();

  @Override
  public void initialize(EveryKeyOf everyKey) {
    keys = List.of(everyKey.value().getEnumConstants());
  }

  @Override
  public boolean isValid(@Nullable Map<?, ?> map, ConstraintValidatorContext context) {
    if (map == null) {
      return true;
    }
    List<? extends Enum<?>> missing = keys.stream().filter(key -> !map.containsKey(key)).toList();
    if (missing.isEmpty()) {
      return true;
    }
    context.disableDefaultConstraintViolation();
    missing.forEach(key ->
        context
            .buildConstraintViolationWithTemplate(context.getDefaultConstraintMessageTemplate())
            .addBeanNode()
            .inIterable()
            .atKey(key)
            .addConstraintViolation());
    return false;
  }
}
