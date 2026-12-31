package com.ejt.transferlimits;

import com.ejt.transferlimits.LimitException.Reason;
import com.ejt.transferlimits.LimitModels.AccountLimitsResponse;
import com.ejt.transferlimits.LimitModels.ChannelLimit;
import com.ejt.transferlimits.LimitModels.Policy;
import com.ejt.transferlimits.LimitModels.TransferRequest;
import com.ejt.transferlimits.LimitModels.TransferResponse;
import com.ejt.transferlimits.LimitModels.UpdateLimitsRequest;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LimitsService {
  private final LimitRepository repository;
  private final Clock clock;

  public LimitsService(LimitRepository repository, Clock clock) {
    this.repository = repository;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public AccountLimitsResponse getLimits(String accountId) {
    LocalDate date = LocalDate.now(clock);
    List<ChannelLimit> limits = repository.findByAccount(accountId, date);
    if (limits.isEmpty()) {
      throw new LimitException(Reason.LIMIT_NOT_CONFIGURED, Map.of());
    }
    return new AccountLimitsResponse(accountId, date, limits);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public ChannelLimit updateLimits(String accountId, Channel channel, UpdateLimitsRequest request) {
    if (request.operationLimit().compareTo(request.dailyLimit()) > 0) {
      throw new LimitException(Reason.INVALID_LIMITS, Map.of());
    }
    Policy newPolicy = new Policy(request.dailyLimit(), request.operationLimit());
    repository.ensurePolicy(accountId, channel, newPolicy);
    repository
        .lockPolicy(accountId, channel)
        .orElseThrow(() -> new LimitException(Reason.LIMIT_NOT_CONFIGURED, Map.of()));
    LocalDate date = LocalDate.now(clock);
    BigDecimal consumed = repository.consumed(accountId, channel, date);

    if (newPolicy.dailyLimit().compareTo(consumed) < 0) {
      throw new LimitException(
          Reason.LIMIT_BELOW_CONSUMPTION,
          Map.of(
              "limit",
              newPolicy.dailyLimit().toPlainString(),
              "consumed",
              consumed.toPlainString()));
    }
    repository.updatePolicy(accountId, channel, newPolicy);
    return ChannelLimit.of(channel, newPolicy, consumed);
  }

  @Transactional(isolation = Isolation.READ_COMMITTED)
  public TransferResponse validateTransfer(String accountId, TransferRequest request) {
    Channel channel = request.channel();
    BigDecimal amount = request.amount();
    Policy policy =
        repository
            .lockPolicy(accountId, channel)
            .orElseThrow(() -> new LimitException(Reason.LIMIT_NOT_CONFIGURED, Map.of()));

    // Determine the day after waiting for the lock. Lock stays held until commit/rollback.
    LocalDate date = LocalDate.now(clock);
    if (amount.compareTo(policy.operationLimit()) > 0) {
      throw new LimitException(
          Reason.OPERATION_LIMIT_EXCEEDED,
          Map.of(
              "amount", amount.toPlainString(), "limit", policy.operationLimit().toPlainString()));
    }
    BigDecimal consumed = repository.consumed(accountId, channel, date);
    BigDecimal remaining = policy.dailyLimit().subtract(consumed);
    if (amount.compareTo(remaining) > 0) {
      throw new LimitException(
          Reason.DAILY_LIMIT_EXCEEDED,
          Map.of("amount", amount.toPlainString(), "remaining", remaining.toPlainString()));
    }
    repository.addConsumption(accountId, channel, date, amount);
    return new TransferResponse(
        true, accountId, channel, date, amount, consumed.add(amount), remaining.subtract(amount));
  }
}
