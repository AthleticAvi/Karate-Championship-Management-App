package com.management.web;

import io.swagger.v3.core.converter.AnnotatedType;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.core.converter.ModelConverterContext;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import java.lang.reflect.AnnotatedParameterizedType;
import java.lang.reflect.RecordComponent;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Map;
import java.util.function.BiConsumer;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * States on a record's schema what the API enforces on it and the generator leaves out.
 *
 * <ul>
 *   <li>A component of a primitive type is required: Jackson reads a missing one as null, and
 *       refuses null for a primitive.
 *   <li>{@code @NotBlank} text needs a character that is not a space, which the generator does not
 *       say: it writes the {@code minLength} of a {@code @Size}, often 0. The pattern says it, and
 *       so says the text is not empty.
 *   <li>{@code @Pattern} matches the whole value, but a pattern in the description matches anywhere
 *       in it, so it is anchored.
 *   <li>The generator reads the constraints on a list's items, but not those on a map's keys and
 *       values. They are resolved here the way the generator resolves an item. No map holds
 *       records: such values would be written out whole, without their JSON view.
 *   <li>{@link EveryKeyOf} names the keys a map must hold, which are the map's {@code required}.
 * </ul>
 *
 * <p>A constraint a feature owns is stated by a converter in that feature's web package, through
 * {@link #eachComponent}, so this package reads no feature's types.
 *
 * <p>A converter rather than a property customizer, because only the record holds a component's
 * type arguments and their annotations: a property customizer sees neither. A bean, because the
 * generator takes every converter bean as one of its own.
 */
@Component
public final class RecordSchemaConverter implements ModelConverter {

  /**
   * Any character that {@link String#isBlank} does not count as space, which is how Bean Validation
   * checks {@code @NotBlank}. Written out, because {@code \S} means a different set in Java and in
   * the description's regular expressions.
   */
  static final String NOT_BLANK =
      "[^\\t\\n\\u000B\\f\\r\\u001C-\\u001F \\u1680\\u2000-\\u2006\\u2008-\\u200A\\u2028\\u2029"
          + "\\u205F\\u3000]";

  @Override
  @SuppressWarnings("rawtypes")
  public @Nullable Schema resolve(
      AnnotatedType type, ModelConverterContext context, Iterator<ModelConverter> chain) {
    if (!chain.hasNext()) {
      return null;
    }
    Schema<?> resolved = chain.next().resolve(type, context, chain);
    Schema<?> record = recordSchema(type, resolved, context);
    if (record != null) {
      eachComponent(
          type,
          resolved,
          context,
          (component, property) -> state(component, property, record, context));
    }
    return resolved;
  }

  /**
   * The schema of the record a type resolved to, or null when it is not a record or has no
   * properties. The generator writes a record once and refers to it after, so its schema is looked
   * up among those already written.
   */
  private static @Nullable Schema<?> recordSchema(
      AnnotatedType type, @Nullable Schema<?> resolved, ModelConverterContext context) {
    if (resolved == null || !raw(type).isRecord()) {
      return null;
    }
    Schema<?> record =
        resolved.get$ref() == null
            ? resolved
            : context
                .getDefinedModels()
                .get(resolved.get$ref().substring(Components.COMPONENTS_SCHEMAS_REF.length()));
    return record == null || record.getProperties() == null ? null : record;
  }

  /**
   * Hands each component of the record a type resolved to, with its schema, to {@code rule}: what a
   * converter states on it. Not a record hands nothing, and a component a JSON view leaves out has
   * no schema, so it is skipped.
   */
  public static void eachComponent(
      AnnotatedType type,
      @Nullable Schema<?> resolved,
      ModelConverterContext context,
      BiConsumer<RecordComponent, Schema<?>> rule) {
    Schema<?> record = recordSchema(type, resolved, context);
    if (record == null) {
      return;
    }
    for (RecordComponent component : raw(type).getRecordComponents()) {
      Schema<?> property = record.getProperties().get(component.getName());
      if (property != null) {
        rule.accept(component, property);
      }
    }
  }

  private static Class<?> raw(AnnotatedType type) {
    return Json.mapper().constructType(type.getType()).getRawClass();
  }

  private static void state(
      RecordComponent component,
      Schema<?> property,
      Schema<?> record,
      ModelConverterContext context) {
    if (component.getType().isPrimitive()) {
      record.addRequiredItem(component.getName());
    }
    // Read from the component's type, which keeps them when a record declares its own accessor.
    if (component.getAnnotatedType().isAnnotationPresent(NotBlank.class)) {
      property.setPattern(NOT_BLANK);
    }
    Pattern pattern = component.getAnnotatedType().getAnnotation(Pattern.class);
    if (pattern != null) {
      property.setPattern("^(?:" + pattern.regexp() + ")$");
    }
    EveryKeyOf everyKey = component.getAnnotatedType().getAnnotation(EveryKeyOf.class);
    if (everyKey != null) {
      property.setRequired(
          Arrays.stream(everyKey.value().getEnumConstants()).map(Enum::name).toList());
    }
    if (Map.class.isAssignableFrom(component.getType())
        && component.getAnnotatedType() instanceof AnnotatedParameterizedType map) {
      java.lang.reflect.AnnotatedType[] arguments = map.getAnnotatedActualTypeArguments();
      property.setPropertyNames(context.resolve(asValue(arguments[0])));
      property.setAdditionalProperties(context.resolve(asValue(arguments[1])));
    }
  }

  /** A type argument as the generator resolves a list's item: with its constraints. */
  private static AnnotatedType asValue(java.lang.reflect.AnnotatedType argument) {
    return new AnnotatedType(argument.getType())
        .ctxAnnotations(argument.getAnnotations())
        .schemaProperty(true);
  }
}
