package com.ejt.transferlimits;

import java.util.Map;
import org.apache.commons.text.StringSubstitutor;
import org.springframework.http.HttpStatus;

public final class LimitException extends RuntimeException {
  public enum Reason {
    LIMIT_NOT_CONFIGURED(
        HttpStatus.NOT_FOUND,
        "Limit not configured",
        "No limits configured for the requested account or channel."),
    INVALID_LIMITS(
        HttpStatus.BAD_REQUEST,
        "Invalid limits",
        "The operation limit cannot exceed the daily limit."),
    OPERATION_LIMIT_EXCEEDED(
        HttpStatus.UNPROCESSABLE_CONTENT,
        "Operation limit exceeded",
        "Amount ${amount} exceeds the operation limit of ${limit}."),
    DAILY_LIMIT_EXCEEDED(
        HttpStatus.UNPROCESSABLE_CONTENT,
        "Daily limit exceeded",
        "Amount ${amount} exceeds the remaining daily limit of ${remaining}."),
    LIMIT_BELOW_CONSUMPTION(
        HttpStatus.CONFLICT,
        "Limit below consumption",
        "The new daily limit ${limit} is below today's consumption of ${consumed}.");

    private final HttpStatus status;
    private final String title;
    private final String template;

    Reason(HttpStatus status, String title, String template) {
      this.status = status;
      this.title = title;
      this.template = template;
    }
  }

  private final Reason reason;

  public LimitException(Reason reason, Map<String, ?> values) {
    // Only fixed templates and a map lookup: never enable interpolator lookups.
    super(
        new StringSubstitutor(values)
            .setEnableSubstitutionInVariables(false)
            .setDisableSubstitutionInValues(true)
            .replace(reason.template));
    this.reason = reason;
  }

  public String code() {
    return reason.name();
  }

  public HttpStatus status() {
    return reason.status;
  }

  public String title() {
    return reason.title;
  }
}
