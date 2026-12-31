package com.ejt.transferlimits;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

public final class LimitModels {
  private LimitModels() {}

  public record UpdateLimitsRequest(
      @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal dailyLimit,
      @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal operationLimit) {}

  public record TransferRequest(
      @NotNull Channel channel,
      @NotNull @DecimalMin("0.01") @Digits(integer = 17, fraction = 2) BigDecimal amount) {}

  public record Policy(BigDecimal dailyLimit, BigDecimal operationLimit) {}

  public record ChannelLimit(
      Channel channel,
      BigDecimal dailyLimit,
      BigDecimal operationLimit,
      BigDecimal consumed,
      BigDecimal remaining) {

    static ChannelLimit of(Channel channel, Policy policy, BigDecimal consumed) {
      return new ChannelLimit(
          channel,
          policy.dailyLimit(),
          policy.operationLimit(),
          consumed,
          policy.dailyLimit().subtract(consumed));
    }
  }

  public record AccountLimitsResponse(
      String accountId, LocalDate date, List<ChannelLimit> limits) {}

  public record TransferResponse(
      boolean approved,
      String accountId,
      Channel channel,
      LocalDate date,
      BigDecimal amount,
      BigDecimal consumed,
      BigDecimal remaining) {}
}
