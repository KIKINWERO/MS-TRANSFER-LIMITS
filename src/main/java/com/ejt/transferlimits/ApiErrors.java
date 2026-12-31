package com.ejt.transferlimits;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.net.URI;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

@RestControllerAdvice
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ApiErrors {
  private static final Logger LOG = LoggerFactory.getLogger(ApiErrors.class);

  @ExceptionHandler(LimitException.class)
  public ProblemDetail businessError(LimitException exception, HttpServletRequest request) {
    return problem(
        exception.status(), exception.code(), exception.title(), exception.getMessage(), request);
  }

  @ExceptionHandler({
    MethodArgumentNotValidException.class,
    HandlerMethodValidationException.class,
    HttpMessageNotReadableException.class,
    MethodArgumentTypeMismatchException.class,
    ConstraintViolationException.class
  })
  public ProblemDetail invalidInput(Exception exception, HttpServletRequest request) {
    return problem(
        HttpStatus.BAD_REQUEST,
        "INVALID_REQUEST",
        "Invalid request",
        "Check the account identifier, channel and positive amounts (maximum two decimal places).",
        request);
  }

  @ExceptionHandler(DataAccessException.class)
  public ProblemDetail persistenceError(DataAccessException exception, HttpServletRequest request) {
    LOG.error("Persistence operation failed: {}", exception.getClass().getSimpleName());
    return problem(
        HttpStatus.SERVICE_UNAVAILABLE,
        "PERSISTENCE_UNAVAILABLE",
        "Service unavailable",
        "The limits service could not access its data. Try again later.",
        request);
  }

  @ExceptionHandler(Exception.class)
  public ResponseEntity<ProblemDetail> unexpectedError(
      Exception exception, HttpServletRequest request) {
    if (exception instanceof ErrorResponse response) {
      HttpStatusCode status = response.getStatusCode();
      return ResponseEntity.status(status)
          .headers(response.getHeaders())
          .body(
              problem(
                  status,
                  "HTTP_" + status.value(),
                  "HTTP request error",
                  "The request could not be processed.",
                  request));
    }
    LOG.error("Unexpected failure: {}", exception.getClass().getSimpleName());
    return ResponseEntity.internalServerError()
        .body(
            problem(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "Internal server error",
                "An unexpected error occurred.",
                request));
  }

  private ProblemDetail problem(
      HttpStatusCode status, String code, String title, String detail, HttpServletRequest request) {
    ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
    problem.setType(
        URI.create("urn:ms-transfer-limits:" + code.toLowerCase(Locale.ROOT).replace('_', '-')));
    problem.setTitle(title);
    problem.setInstance(URI.create(request.getRequestURI()));
    problem.setProperty("code", code);
    return problem;
  }
}
