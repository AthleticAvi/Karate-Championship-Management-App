package com.management.web;

import com.management.config.AthleteProperties;
import com.management.filters.RequestCorrelationFilter;
import io.swagger.v3.core.converter.ModelConverter;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.IntegerSchema;
import io.swagger.v3.oas.models.media.MapSchema;
import io.swagger.v3.oas.models.media.ObjectSchema;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/**
 * Completes the generated API description with what the generator cannot see.
 *
 * <p>It reads a status only from an annotation, and the exception handler sets statuses at runtime,
 * so on its own it lists no failure at all. The rules in {@link #addFailures} state which failures
 * each kind of operation can meet, from the table in {@code
 * src/main/java/com/management/web/README.md}. They are a default for every operation, so check a
 * new endpoint against them: one that can fail differently states it with an annotation.
 *
 * <p>The problem schema is written out because the framework's {@code ProblemDetail} class does not
 * match its own wire form: extension fields sit at the top level, and an unset type is not sent.
 * {@code ApiDescriptionIT} compares it with real answers.
 */
@Configuration(proxyBeanMethods = false)
class ApiDescriptionConfiguration {

  private static final String PROBLEM_SCHEMA = "ProblemDetail";
  private static final String NULL_TYPE = "null";
  private static final String BASIC_SCHEME = "basicAuth";
  private static final String SORT = "sort";

  @Bean
  OpenApiCustomizer apiDescriptionCustomizer() {
    return ApiDescriptionConfiguration::complete;
  }

  /** The generator takes a converter bean as one of its own. */
  @Bean
  ModelConverter recordSchemaConverter(AthleteProperties athletes) {
    return new RecordSchemaConverter(athletes.weightLimitKg());
  }

  private static void complete(OpenAPI description) {
    var schemas = description.getComponents().getSchemas();
    schemas.values().forEach(ApiDescriptionConfiguration::allowNullInEnums);
    description
        .getPaths()
        .forEach((path, item) ->
            item.readOperationsMap()
                .forEach((method, operation) -> {
                  operation
                      .getResponses()
                      .values()
                      .forEach(response -> requireEveryField(response, schemas));
                  allowNoOtherFields(operation, schemas);
                  addFailures(method, operation);
                  addAccess(ApiAccess.levelOf(method.name(), path), operation);
                  addHeaders(operation);
                  removeOrder(operation);
                }));
    schemas.put(PROBLEM_SCHEMA, problemSchema());
    description
        .getComponents()
        .addSecuritySchemes(
            BASIC_SCHEME, new SecurityScheme().type(SecurityScheme.Type.HTTP).scheme("basic"));
  }

  /**
   * A null-marked enum still lists only its constants, which rejects the null it allows.
   *
   * <p>The generator marks the type as nullable and leaves the list of values alone.
   */
  private static void allowNullInEnums(Schema<?> schema) {
    if (schema.getProperties() != null) {
      for (Schema<?> property : schema.getProperties().values()) {
        allowNullInEnum(property);
      }
    }
  }

  private static <T> void allowNullInEnum(Schema<T> property) {
    boolean nullable = property.getTypes() != null && property.getTypes().contains(NULL_TYPE);
    if (nullable && property.getEnum() != null && !property.getEnum().contains(null)) {
      property.addEnumItemObject(null);
    }
  }

  /** A response always carries every field, with null for a value that is absent. */
  private static void requireEveryField(ApiResponse response, Map<String, ?> schemas) {
    if (response.getContent() != null) {
      response
          .getContent()
          .values()
          .forEach(media ->
              forEachRecordReached(
                  media.getSchema(),
                  schemas,
                  schema -> schema.setRequired(new ArrayList<>(schema.getProperties().keySet())),
                  new HashSet<>()));
    }
  }

  /**
   * A request body takes only the fields it states, so a client learns from the description that
   * any other is refused. Responses do not say so: a field can be added to one without breaking a
   * client.
   */
  private static void allowNoOtherFields(Operation operation, Map<String, ?> schemas) {
    if (operation.getRequestBody() != null) {
      operation
          .getRequestBody()
          .getContent()
          .values()
          .forEach(media ->
              forEachRecordReached(
                  media.getSchema(),
                  schemas,
                  schema -> schema.setAdditionalProperties(false),
                  new HashSet<>()));
    }
  }

  /**
   * Follows a field into a list, a map, or a nullable reference, which the generator writes as a
   * choice of the reference and null, so a nested record is held to the same rule as the one that
   * holds it. Only a named schema is a record: a map written inline keeps its own values.
   */
  @SuppressWarnings("rawtypes")
  private static void forEachRecordReached(
      Schema<?> reference, Map<String, ?> schemas, Consumer<Schema<?>> action, Set<String> seen) {
    if (reference.getItems() != null) {
      forEachRecordReached(reference.getItems(), schemas, action, seen);
    }
    if (reference.getAdditionalProperties() instanceof Schema<?> values) {
      forEachRecordReached(values, schemas, action, seen);
    }
    for (List<Schema> choices : choicesOf(reference)) {
      choices.forEach(choice -> forEachRecordReached(choice, schemas, action, seen));
    }
    if (reference.get$ref() == null) {
      return;
    }
    String name = reference.get$ref().substring(Components.COMPONENTS_SCHEMAS_REF.length());
    // An annotation can name a schema this class adds afterwards, and that one states its own.
    if (!seen.add(name) || !(schemas.get(name) instanceof Schema<?> schema)) {
      return;
    }
    action.accept(schema);
    schema
        .getProperties()
        .values()
        .forEach(field -> forEachRecordReached(field, schemas, action, seen));
  }

  @SuppressWarnings("rawtypes")
  private static List<List<Schema>> choicesOf(Schema<?> schema) {
    List<List<Schema>> choices = new ArrayList<>();
    if (schema.getAnyOf() != null) {
      choices.add(schema.getAnyOf());
    }
    if (schema.getOneOf() != null) {
      choices.add(schema.getOneOf());
    }
    return choices;
  }

  private static void addFailures(PathItem.HttpMethod method, Operation operation) {
    boolean reads = method == PathItem.HttpMethod.GET;
    boolean addressesOne = hasPathParameter(operation);
    if (!reads && method != PathItem.HttpMethod.DELETE) {
      addFailure(operation, HttpStatus.BAD_REQUEST);
    }
    if (addressesOne) {
      addFailure(operation, HttpStatus.NOT_FOUND);
    }
    if (!reads && addressesOne) {
      addFailure(operation, HttpStatus.CONFLICT);
    }
    if (operation.getRequestBody() != null) {
      addFailure(operation, HttpStatus.CONTENT_TOO_LARGE);
      addFailure(operation, HttpStatus.UNSUPPORTED_MEDIA_TYPE);
    }
    addFailure(operation, HttpStatus.INTERNAL_SERVER_ERROR);
  }

  /**
   * Wrong credentials answer 401 on any operation, a public read included. By rule, only an Admin
   * row answers 403: a Scorekeeper row admits both roles an account can hold. An operation whose
   * domain refuses a role, such as a game's status changes, states its own 403.
   */
  private static void addAccess(ApiAccess.Level level, Operation operation) {
    addFailure(operation, HttpStatus.UNAUTHORIZED);
    if (level != ApiAccess.Level.PUBLIC) {
      operation.addSecurityItem(new SecurityRequirement().addList(BASIC_SCHEME));
    }
    if (level == ApiAccess.Level.ADMIN) {
      addFailure(operation, HttpStatus.FORBIDDEN);
    }
  }

  private static boolean hasPathParameter(Operation operation) {
    List<Parameter> parameters = operation.getParameters();
    return parameters != null
        && parameters.stream().anyMatch(parameter -> "path".equals(parameter.getIn()));
  }

  /** Leaves alone a status an endpoint already states for itself. */
  private static void addFailure(Operation operation, HttpStatus status) {
    Schema<?> problem = new Schema<>().$ref(Components.COMPONENTS_SCHEMAS_REF + PROBLEM_SCHEMA);
    operation
        .getResponses()
        .computeIfAbsent(
            String.valueOf(status.value()),
            code ->
                new ApiResponse()
                    .description(status.getReasonPhrase())
                    .content(
                        new Content()
                            .addMediaType(
                                MediaType.APPLICATION_PROBLEM_JSON_VALUE,
                                new io.swagger.v3.oas.models.media.MediaType().schema(problem))));
  }

  private static void addHeaders(Operation operation) {
    operation
        .getResponses()
        .forEach((status, response) -> {
          response.addHeaderObject(
              RequestCorrelationFilter.HEADER,
              header("Ties this answer to the server's log lines"));
          if (String.valueOf(HttpStatus.CREATED.value()).equals(status)) {
            response.addHeaderObject(
                HttpHeaders.LOCATION, header("The relative path of what was created"));
          }
        });
  }

  /**
   * A list takes the framework's page request, which the generator describes with an order. No list
   * reads one: each keeps its own, so a page never shifts with what another caller asked.
   */
  private static void removeOrder(Operation operation) {
    if (operation.getParameters() != null) {
      operation
          .getParameters()
          .removeIf(
              parameter -> "query".equals(parameter.getIn()) && SORT.equals(parameter.getName()));
    }
  }

  private static Header header(String description) {
    return new Header().description(description).schema(new StringSchema());
  }

  private static Schema<?> problemSchema() {
    Schema<?> problem =
        new ObjectSchema()
            .description("An RFC 9457 problem detail")
            .addProperty("title", new StringSchema())
            .addProperty("status", new IntegerSchema())
            .addProperty("detail", new StringSchema())
            .addProperty("instance", new StringSchema())
            .addProperty(
                "errors",
                new MapSchema()
                    .additionalProperties(new StringSchema())
                    .description(
                        "Each failing field and why, on a failed validation, a field the request"
                            + " does not take, a field sent twice, or a value its field does not"
                            + " take"));
    problem.setRequired(List.of("title", "status", "detail", "instance"));
    return problem;
  }
}
