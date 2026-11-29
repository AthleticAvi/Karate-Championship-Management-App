package com.management.athlete.web;

import com.management.config.AthleteProperties;
import com.management.web.RecordSchemaConverter;
import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.oas.models.media.Schema;
import java.math.BigDecimal;
import java.util.Iterator;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * States {@link WithinWeightLimit} on a record's schema as the {@code maximum}: the limit comes
 * from configuration, which the generator cannot read.
 *
 * <p>A bean, because the generator takes every converter bean as one of its own. It finds each
 * component the way {@link RecordSchemaConverter} does, so the two agree on what a record is.
 */
@Component
class WeightLimitSchemaConverter implements ModelConverter {

  private final BigDecimal weightLimitKg;

  /** Takes the configured limit {@link WithinWeightLimit} holds a weight to. */
  WeightLimitSchemaConverter(AthleteProperties athletes) {
    this.weightLimitKg = athletes.weightLimitKg();
  }

  @Override
  @SuppressWarnings("rawtypes")
  public @Nullable Schema resolve(
      AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
    if (!chain.hasNext()) {
      return null;
    }
    Schema<?> resolved = chain.next().resolve(type, context, chain);
    RecordSchemaConverter.eachComponent(
        type,
        resolved,
        context,
        (component, property) -> {
          if (component.getAnnotatedType().isAnnotationPresent(WithinWeightLimit.class)) {
            property.setMaximum(weightLimitKg);
          }
        });
    return resolved;
  }
}
