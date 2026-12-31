package com.ejt.transferlimits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.ejt.transferlimits.LimitException.Reason;
import com.ejt.transferlimits.LimitModels.AccountLimitsResponse;
import com.ejt.transferlimits.LimitModels.ChannelLimit;
import com.ejt.transferlimits.LimitModels.Policy;
import com.ejt.transferlimits.LimitModels.TransferRequest;
import com.ejt.transferlimits.LimitModels.TransferResponse;
import com.ejt.transferlimits.LimitModels.UpdateLimitsRequest;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Validation;
import jakarta.validation.ValidatorFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.web.server.ResponseStatusException;

class ApiUnitTest {
  private static final BigDecimal DAILY = new BigDecimal("1000.00");
  private static final BigDecimal OPERATION = new BigDecimal("500.00");
  private static final LocalDate DAY = LocalDate.of(2026, 12, 30);

  @Test
  void controllerDelegatesEachEndpoint() {
    LimitsService service = mock(LimitsService.class);
    LimitsController controller = new LimitsController(service);
    var update = new UpdateLimitsRequest(DAILY, OPERATION);
    var limit = ChannelLimit.of(Channel.WEB, new Policy(DAILY, OPERATION), BigDecimal.ZERO);
    var account = new AccountLimitsResponse("A", DAY, List.of(limit));
    var request = new TransferRequest(Channel.WEB, OPERATION);
    var approved =
        new TransferResponse(true, "A", Channel.WEB, DAY, OPERATION, OPERATION, OPERATION);
    when(service.getLimits("A")).thenReturn(account);
    when(service.updateLimits("A", Channel.WEB, update)).thenReturn(limit);
    when(service.validateTransfer("A", request)).thenReturn(approved);
    assertEquals(account, controller.getLimits("A"));
    assertEquals(limit, controller.updateLimits("A", Channel.WEB, update));
    assertEquals(approved, controller.validateTransfer("A", request));
  }

  @Test
  void validatesAmountsAndChannelsWithoutSpringContext() {
    try (ValidatorFactory factory = Validation.buildDefaultValidatorFactory()) {
      var validator = factory.getValidator();
      assertTrue(validator.validate(new TransferRequest(Channel.WEB, OPERATION)).isEmpty());
      assertFalse(validator.validate(new TransferRequest(null, OPERATION)).isEmpty());
      assertFalse(validator.validate(new TransferRequest(Channel.WEB, BigDecimal.ZERO)).isEmpty());
      assertFalse(
          validator.validate(new TransferRequest(Channel.WEB, new BigDecimal("-1"))).isEmpty());
      assertFalse(
          validator.validate(new TransferRequest(Channel.WEB, new BigDecimal("0.001"))).isEmpty());
      assertFalse(
          validator
              .validate(new TransferRequest(Channel.WEB, new BigDecimal("100000000000000000")))
              .isEmpty());
      assertFalse(validator.validate(new UpdateLimitsRequest(null, OPERATION)).isEmpty());
      assertFalse(validator.validate(new UpdateLimitsRequest(DAILY, null)).isEmpty());
      assertTrue(validator.validate(new UpdateLimitsRequest(DAILY, OPERATION)).isEmpty());
    }
  }

  @Test
  void mapsBusinessAndInfrastructureErrorsToProblemDetails() {
    ApiErrors errors = new ApiErrors();
    HttpServletRequest servletRequest = mock(HttpServletRequest.class);
    when(servletRequest.getRequestURI()).thenReturn("/api/v1/accounts/A/transfer-validations");
    ProblemDetail rejected =
        errors.businessError(
            new LimitException(
                Reason.DAILY_LIMIT_EXCEEDED, Map.of("amount", "20", "remaining", "10")),
            servletRequest);
    assertEquals(422, rejected.getStatus());
    assertEquals("Daily limit exceeded", rejected.getTitle());
    assertEquals("Amount 20 exceeds the remaining daily limit of 10.", rejected.getDetail());
    assertEquals("urn:ms-transfer-limits:daily-limit-exceeded", rejected.getType().toString());
    assertEquals("DAILY_LIMIT_EXCEEDED", rejected.getProperties().get("code"));
    assertEquals("/api/v1/accounts/A/transfer-validations", rejected.getInstance().toString());

    assertEquals(
        400, errors.invalidInput(new IllegalArgumentException(), servletRequest).getStatus());
    assertEquals(
        503,
        errors
            .persistenceError(new DataAccessResourceFailureException("secret"), servletRequest)
            .getStatus());
    assertFalse(
        errors
            .persistenceError(new DataAccessResourceFailureException("secret"), servletRequest)
            .getDetail()
            .contains("secret"));
    assertEquals(
        500,
        errors
            .unexpectedError(new RuntimeException("secret"), servletRequest)
            .getStatusCode()
            .value());
    assertEquals(
        405,
        errors
            .unexpectedError(
                new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED), servletRequest)
            .getStatusCode()
            .value());
  }

  @Test
  void templatesDoNotResolveUntrustedLookups() {
    LimitException exception =
        new LimitException(
            Reason.OPERATION_LIMIT_EXCEEDED, Map.of("amount", "${env:SECRET}", "limit", "10"));
    assertTrue(exception.getMessage().contains("${env:SECRET}"));
  }

  @Test
  void configuresBusinessClock() {
    assertEquals(
        "America/Mexico_City",
        new TransferLimitsApplication().businessClock("America/Mexico_City").getZone().getId());
  }
}
