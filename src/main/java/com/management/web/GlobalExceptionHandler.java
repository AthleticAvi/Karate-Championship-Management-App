package com.management.web;

import com.management.account.domain.AccountAlreadyExistsException;
import com.management.account.domain.AccountNotFoundException;
import com.management.account.domain.LastAdminException;
import com.management.athlete.domain.Athlete;
import com.management.athlete.web.AthleteMapper;
import com.management.config.KumiteGameProperties;
import com.management.domain.IdentityChangedException;
import com.management.domain.IdentityInUseException;
import com.management.domain.IdentityNotFoundException;
import com.management.kumitegame.domain.ActionForbiddenException;
import com.management.kumitegame.domain.ActionRefusedException;
import com.management.kumitegame.domain.GameNotFoundException;
import com.management.kumitegame.domain.InvalidGameRequestException;
import com.management.kumitegame.service.GameChangedException;
import com.management.kumitegame.web.KumiteGameMapper;
import com.management.referee.domain.Referee;
import com.management.referee.web.RefereeMapper;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.core.JsonParser;
import tools.jackson.core.exc.InputCoercionException;
import tools.jackson.core.exc.StreamConstraintsException;
import tools.jackson.core.exc.StreamReadException;
import tools.jackson.databind.exc.MismatchedInputException;
import tools.jackson.databind.exc.UnrecognizedPropertyException;

/**
 * Maps every exception this API can raise to a status code and an RFC 9457 problem detail.
 *
 * <p><strong>Extends the framework's base handler</strong>, which is what makes the exceptions the
 * framework itself raises — unreadable body, unsupported media type, missing parameter, failed
 * binding — come out as correct statuses and problem details without a line of code here. Anything
 * not overridden below is inherited correctly rather than falling through to the catch-all as a
 * 500.
 *
 * <p><strong>Problem details rather than a hand-rolled body.</strong> This class used to return a
 * nested {@code ErrorResponse} of a status integer and a message, served as {@code
 * application/json} — a worse subset of a specified format: no title, no type, no instance, no room
 * for extension fields, and a content type that did not say the payload was an error. {@code
 * ProblemDetail} is a first-class framework type and {@code
 * context/workflow/web-frameworks/spring-boot/design/error-handling.md} forbids inventing one.
 *
 * <p><strong>The {@code type} field is deliberately left at its default.</strong> RFC 9457 defines
 * an absent type as {@code about:blank}, and a URI pointing at documentation that does not exist is
 * worse than no URI. Add one per problem when there is somewhere real to point it.
 *
 * <p><strong>Logging follows the status class.</strong> A 4xx is normal traffic and is logged at
 * debug, if at all; logging client mistakes at error level trains people to ignore the error log. A
 * 5xx is logged at error with the throwable, because it is the server's fault and someone has to be
 * able to find it.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

  private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

  private final KumiteGameProperties gameProperties;

  /** The side colours, so a game sent back in {@code current} reads as every other answer does. */
  public GlobalExceptionHandler(KumiteGameProperties gameProperties) {
    this.gameProperties = gameProperties;
  }

  /**
   * The catch-all.
   *
   * <p>Returns a generic detail and never reflects the exception message, which may carry internal
   * identifiers, query fragments or file paths. The message goes to the log instead, with its stack
   * trace, which is where it is useful and safe.
   */
  @ExceptionHandler(Exception.class)
  public ProblemDetail handleUnexpectedException(Exception ex) {
    log.error("Unhandled exception reached the catch-all", ex);
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.INTERNAL_SERVER_ERROR, "An unexpected error occurred.");
    problem.setTitle("Internal server error");
    return problem;
  }

  /**
   * Missing or wrong credentials. One fixed detail, so nothing says which of the two it was or
   * whether the account exists.
   */
  @ExceptionHandler(AuthenticationException.class)
  public ProblemDetail handleUnauthenticated(AuthenticationException ex) {
    log.debug("Authentication failed: {}", ex.getClass().getSimpleName());
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.UNAUTHORIZED, "Valid credentials are required.");
    problem.setTitle("Authentication required");
    return problem;
  }

  /** Accounts could not be read, so nobody knows if the credentials are right: not a 401. */
  @ExceptionHandler(AuthenticationServiceException.class)
  public ProblemDetail handleAuthenticationFault(AuthenticationServiceException ex) {
    return handleUnexpectedException(ex);
  }

  @ExceptionHandler(AccessDeniedException.class)
  public ProblemDetail handleAccessDenied(AccessDeniedException ex) {
    log.debug("Access denied");
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(HttpStatus.FORBIDDEN, "This account may not do this.");
    problem.setTitle("Access denied");
    return problem;
  }

  /**
   * An action the account's role may not take on the game as it stands. The role table admitted the
   * endpoint, so the game decided, and the detail says which move needs an Admin.
   */
  @ExceptionHandler(ActionForbiddenException.class)
  public ProblemDetail handleActionForbidden(ActionForbiddenException ex) {
    return clientError(HttpStatus.FORBIDDEN, "Access denied", ex);
  }

  @ExceptionHandler(AccountNotFoundException.class)
  public ProblemDetail handleAccountNotFound(AccountNotFoundException ex) {
    return notFound("Account not found", ex);
  }

  @ExceptionHandler(AccountAlreadyExistsException.class)
  public ProblemDetail handleAccountAlreadyExists(AccountAlreadyExistsException ex) {
    return clientError(HttpStatus.CONFLICT, "Account already exists", ex);
  }

  @ExceptionHandler(LastAdminException.class)
  public ProblemDetail handleLastAdmin(LastAdminException ex) {
    return clientError(HttpStatus.CONFLICT, "Last Admin", ex);
  }

  @ExceptionHandler(GameNotFoundException.class)
  public ProblemDetail handleGameNotFound(GameNotFoundException ex) {
    return notFound("Game not found", ex);
  }

  /** No athlete or referee has the id: the title names which. */
  @ExceptionHandler(IdentityNotFoundException.class)
  public ProblemDetail handleIdentityNotFound(IdentityNotFoundException ex) {
    return notFound(StringUtils.capitalize(ex.noun()) + " not found", ex);
  }

  /**
   * A change to an athlete or referee that lost to another write: 409, with it as it now stands.
   *
   * <p>A change sets values, so retrying it would overwrite what the caller never saw. The current
   * one goes back in a {@code current} extension property, in its own response shape, so the caller
   * can decide without a second read. A kind with no case here is a server fault.
   */
  @ExceptionHandler(IdentityChangedException.class)
  public ProblemDetail handleIdentityChanged(IdentityChangedException ex) {
    return switch (ex.current()) {
      case Athlete athlete -> changed(ex, ex.noun(), AthleteMapper.toResponse(athlete));
      case Referee referee -> changed(ex, ex.noun(), RefereeMapper.toResponse(referee));
      default -> handleUnexpectedException(ex);
    };
  }

  /**
   * An absolute action on a game that has changed since the version the caller sent, or that lost
   * to another write inside the request: 409, with the game as it now stands.
   *
   * <p>Setting the time, recording a result, changing the settings or a status change sets a value,
   * so applying it anyway would overwrite what the caller never saw.
   */
  @ExceptionHandler(GameChangedException.class)
  public ProblemDetail handleGameChanged(GameChangedException ex) {
    return changed(
        ex, "game", KumiteGameMapper.toResponse(ex.current(), gameProperties.sideColours()));
  }

  /** Deleting an athlete or referee a game names: the title names which. */
  @ExceptionHandler(IdentityInUseException.class)
  public ProblemDetail handleIdentityInUse(IdentityInUseException ex) {
    return clientError(HttpStatus.CONFLICT, StringUtils.capitalize(ex.noun()) + " in use", ex);
  }

  /**
   * Input this application inspected and rejected, with a message it wrote itself.
   *
   * <p>The detail is echoed because {@link InvalidGameRequestException} is only ever raised by this
   * project's own validation, so the text is known to be safe and useful to the caller.
   */
  @ExceptionHandler(InvalidGameRequestException.class)
  public ProblemDetail handleInvalidGameRequest(InvalidGameRequestException ex) {
    return badRequest("Invalid request", ex);
  }

  /**
   * Bean Validation failures, with every failing field listed.
   *
   * <p>Overrides the base class's hook rather than declaring a separate {@code @ExceptionHandler} —
   * two handlers competing for the same exception is the failure mode {@code
   * context/workflow/web-frameworks/spring-boot/design/error-handling.md} warns about. The
   * per-field messages go in an {@code errors} extension property so the body stays
   * machine-readable: a caller fixing three fields gets all three in one round trip, keyed by field
   * path.
   */
  @Override
  protected @Nullable ResponseEntity<Object> handleMethodArgumentNotValid(
      MethodArgumentNotValidException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    Map<String, String> errors = new LinkedHashMap<>();
    ex.getBindingResult()
        .getFieldErrors()
        .forEach(fieldError ->
            errors.merge(
                fieldError.getField(),
                String.valueOf(fieldError.getDefaultMessage()),
                (first, second) -> first + "; " + second));

    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(status, "The request failed validation.");
    problem.setTitle("Invalid request");
    problem.setProperty("errors", errors);
    return handleExceptionInternal(ex, problem, headers, status, request);
  }

  /**
   * A query value that does not convert, such as a game status that does not exist.
   *
   * <p>The framework's detail repeats the value the caller sent. Only a message this project wrote
   * is returned, so the detail names the parameter alone.
   */
  @Override
  protected @Nullable ResponseEntity<Object> handleTypeMismatch(
      TypeMismatchException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
    String parameter = ex.getPropertyName();
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(
            status,
            parameter == null
                ? "A value sent is not one it accepts."
                : "The value of " + parameter + " is not one it accepts.");
    problem.setTitle("Invalid request");
    return handleExceptionInternal(ex, problem, headers, status, request);
  }

  /**
   * A body past the JSON parser's size limit is 413, and a field the request does not take, a field
   * sent twice, or a value its field does not take, is a field error, not the framework's bare 400.
   *
   * <p>The caller's JSON may be perfectly valid, so a parse error would send them looking for the
   * wrong fault. Everything else unreadable stays with the base class, including the parser's other
   * limits, such as a name's length, which a smaller body would not cure.
   */
  @Override
  protected @Nullable ResponseEntity<Object> handleHttpMessageNotReadable(
      HttpMessageNotReadableException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    if (ex.getMostSpecificCause() instanceof StreamReadException twice
        && twice.getOriginalMessage() != null
        && twice.getOriginalMessage().startsWith("Duplicate Object property")
        && twice.processor() instanceof JsonParser parser
        && parser.currentName() instanceof String name) {
      StringBuilder path = pathOf(twice);
      appendStep(path, name, parser.currentValue() instanceof Map);
      return fieldError(
          path.toString(),
          "The request has a field sent twice.",
          "is sent more than once",
          ex,
          headers,
          status,
          request);
    }
    if (ex.getMostSpecificCause() instanceof JacksonException field
        && (field instanceof MismatchedInputException || field instanceof InputCoercionException)
        && !field.getPath().isEmpty()) {
      return handleFieldNotRead(field, ex, headers, status, request);
    }
    if (!isBodyTooLong(ex)) {
      return super.handleHttpMessageNotReadable(ex, headers, status, request);
    }
    HttpStatus tooLarge = HttpStatus.CONTENT_TOO_LARGE;
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(tooLarge, "The request body is too large.");
    problem.setTitle("Request too large");
    return handleExceptionInternal(ex, problem, headers, tooLarge, request);
  }

  /**
   * A field the request does not take, or a value its field does not take, in the shape of a field
   * error, keyed by its path as Bean Validation writes one, such as {@code panel[0].extra} or
   * {@code pointValues[IPPON]}. A field sent twice is named the same way, its name or map key too.
   *
   * <p>A value its field does not take is one of another JSON type, outside an enum, a number past
   * the range of its type, or a missing or null boolean or number. Jackson refuses each, through
   * the settings in {@code application.properties} and {@link ApiMediaTypeConfiguration}, and stops
   * at the first, so one field is named. A name or a map key is the caller's own text, so it goes
   * back only as a key of {@code errors}, never in the detail. Jackson's message is not used: it
   * names the class and repeats the value.
   */
  private @Nullable ResponseEntity<Object> handleFieldNotRead(
      JacksonException field,
      HttpMessageNotReadableException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    boolean unknown = field instanceof UnrecognizedPropertyException;
    return fieldError(
        pathOf(field).toString(),
        unknown
            ? "The request has a field it does not take."
            : "The request has a value its field does not take.",
        unknown ? "is not a field of this request" : "is not a value this field takes",
        ex,
        headers,
        status,
        request);
  }

  /**
   * Where Jackson stopped, as Bean Validation writes a path. Jackson has no type of its own for a
   * field sent twice, so only its wording tells one apart: {@code ApiDescriptionIT} sends every
   * body with a field twice, so a reworded message fails it. A field sent twice stops the parser
   * between two fields, so its path ends at the object that holds it: the parser still holds the
   * name, and what is being read, a map or a record.
   */
  private static StringBuilder pathOf(JacksonException field) {
    StringBuilder path = new StringBuilder();
    for (JacksonException.Reference step : field.getPath()) {
      if (step.getPropertyName() == null) {
        path.append('[').append(step.getIndex()).append(']');
      } else {
        appendStep(path, step.getPropertyName(), step.from() instanceof Map);
      }
    }
    return path;
  }

  private static void appendStep(StringBuilder path, String name, boolean inMap) {
    if (inMap) {
      path.append('[').append(name).append(']');
    } else {
      path.append(path.isEmpty() ? "" : ".").append(name);
    }
  }

  /** A failure the body itself shows, in the shape of a field error naming its path. */
  private @Nullable ResponseEntity<Object> fieldError(
      String path,
      String detail,
      String message,
      HttpMessageNotReadableException ex,
      HttpHeaders headers,
      HttpStatusCode status,
      WebRequest request) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setTitle("Invalid request");
    problem.setProperty("errors", Map.of(path, message));
    return handleExceptionInternal(ex, problem, headers, status, request);
  }

  /**
   * A concurrent modification the application could not absorb.
   *
   * <p>An append to a game is retried; this handler sees only a conflict that persisted through
   * every attempt. The detail names nothing, because it covers every document, and the framework's
   * own message can carry document identifiers and query fragments, which is internal text.
   *
   * <p>A transaction that lost a write conflict through every attempt arrives as a data integrity
   * violation, because that is what the mapping layer makes of one. A duplicate key on a create is
   * caught in the service, so nothing else raises it here.
   */
  @ExceptionHandler({
    org.springframework.dao.OptimisticLockingFailureException.class,
    org.springframework.dao.DataIntegrityViolationException.class
  })
  public ProblemDetail handleConcurrentWrite(org.springframework.dao.DataAccessException ex) {
    log.warn("A concurrent write reached the handler", ex);
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.CONFLICT,
            "Someone else changed this at the same moment. Retry the operation.");
    problem.setTitle("Concurrent update");
    return problem;
  }

  /**
   * An action refused because the data would contradict itself.
   *
   * <p>409 rather than 400: the request was well formed and the game exists, and it is what the
   * game already holds that forbids it. The detail is echoed because this project wrote it, and it
   * names what conflicts.
   */
  @ExceptionHandler(ActionRefusedException.class)
  public ProblemDetail handleActionRefused(ActionRefusedException ex) {
    return clientError(HttpStatus.CONFLICT, "Action refused", ex);
  }

  /**
   * Any other illegal argument, reported as bad input but <strong>without its message</strong>.
   *
   * <p>#36 requires that {@link IllegalArgumentException} and {@code NumberFormatException} answer
   * 400 rather than 500, and they still do — one handler covers both, since the latter is a
   * subclass. What changed is the body. This handler catches illegal arguments raised anywhere
   * beneath the controller, including inside the framework and the driver: Spring Data's "The given
   * id must not be null" and the enum conversion failures a legacy document can provoke are both
   * {@code IllegalArgumentException}s that say nothing a client should see and describe a fault the
   * client did not cause. Echoing them leaked internal text through a status that blamed the
   * caller.
   *
   * <p>So the message goes to the log, exactly as the catch-all does it, and the caller gets a
   * fixed detail. Validation whose wording is genuinely useful raises {@link
   * InvalidGameRequestException} instead and keeps its message; request-shape validation is
   * constraints at the edge since #39 and never reaches this handler.
   */
  @ExceptionHandler(IllegalArgumentException.class)
  public ProblemDetail handleIllegalArgument(IllegalArgumentException ex) {
    log.warn("Illegal argument surfaced below the controller", ex);
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.BAD_REQUEST, "The request contained an invalid value.");
    problem.setTitle("Invalid request");
    return problem;
  }

  /** A write that lost to another: 409, with what it lost to in {@code current}. */
  private static ProblemDetail changed(Exception ex, String noun, Object current) {
    log.debug("Concurrent update (409): {}", ex.getMessage());
    ProblemDetail problem =
        ProblemDetail.forStatusAndDetail(
            HttpStatus.CONFLICT,
            "Someone else changed this "
                + noun
                + " at the same moment. It is returned as it now stands.");
    problem.setTitle("Concurrent update");
    problem.setProperty("current", current);
    return problem;
  }

  /** Jackson has one exception type for every limit, so only its wording tells them apart. */
  private static boolean isBodyTooLong(HttpMessageNotReadableException ex) {
    return ex.getMostSpecificCause() instanceof StreamConstraintsException limit
        && limit.getOriginalMessage().startsWith("Document length");
  }

  private ProblemDetail notFound(String title, Exception ex) {
    return clientError(HttpStatus.NOT_FOUND, title, ex);
  }

  private ProblemDetail badRequest(String title, Exception ex) {
    return clientError(HttpStatus.BAD_REQUEST, title, ex);
  }

  private ProblemDetail clientError(HttpStatus status, String title, Exception ex) {
    log.debug("{} ({}): {}", title, status.value(), ex.getMessage());
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, ex.getMessage());
    problem.setTitle(title);
    return problem;
  }
}
