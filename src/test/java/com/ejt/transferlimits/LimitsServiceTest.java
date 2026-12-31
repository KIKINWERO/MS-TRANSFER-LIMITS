package com.ejt.transferlimits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.ejt.transferlimits.LimitModels.AccountLimitsResponse;
import com.ejt.transferlimits.LimitModels.ChannelLimit;
import com.ejt.transferlimits.LimitModels.Policy;
import com.ejt.transferlimits.LimitModels.TransferRequest;
import com.ejt.transferlimits.LimitModels.TransferResponse;
import com.ejt.transferlimits.LimitModels.UpdateLimitsRequest;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

class LimitsServiceTest {
  private static final String ACCOUNT = "A-100";
  private static final Channel CHANNEL = Channel.WEB;
  private static final Clock CLOCK =
      Clock.fixed(Instant.parse("2026-12-31T02:00:00Z"), ZoneId.of("America/Mexico_City"));
  private static final LocalDate DAY = LocalDate.of(2026, 12, 30);
  private static final Policy POLICY = new Policy(money("1000.00"), money("700.00"));

  private LimitRepository repository;
  private LimitsService service;

  @BeforeEach
  void setUp() {
    repository = mock(LimitRepository.class);
    service = new LimitsService(repository, CLOCK);
  }

  @Test
  void returnsConfiguredChannelsForBusinessDate() {
    ChannelLimit expected = ChannelLimit.of(CHANNEL, POLICY, money("100.00"));
    when(repository.findByAccount(ACCOUNT, DAY)).thenReturn(List.of(expected));
    assertEquals(
        new AccountLimitsResponse(ACCOUNT, DAY, List.of(expected)), service.getLimits(ACCOUNT));
  }

  @Test
  void reportsMissingAccount() {
    when(repository.findByAccount(ACCOUNT, DAY)).thenReturn(List.of());
    assertEquals(
        "LIMIT_NOT_CONFIGURED",
        assertThrows(LimitException.class, () -> service.getLimits(ACCOUNT)).code());
  }

  @Test
  void createsOrUpdatesLimitsWithoutChangingConsumption() {
    when(repository.lockPolicy(ACCOUNT, CHANNEL)).thenReturn(Optional.of(POLICY));
    when(repository.consumed(ACCOUNT, CHANNEL, DAY)).thenReturn(money("200.00"));
    Policy next = new Policy(money("1500.00"), money("800.00"));
    ChannelLimit actual =
        service.updateLimits(
            ACCOUNT, CHANNEL, new UpdateLimitsRequest(next.dailyLimit(), next.operationLimit()));

    assertEquals(ChannelLimit.of(CHANNEL, next, money("200.00")), actual);
    InOrder order = inOrder(repository);
    order.verify(repository).ensurePolicy(ACCOUNT, CHANNEL, next);
    order.verify(repository).lockPolicy(ACCOUNT, CHANNEL);
    order.verify(repository).consumed(ACCOUNT, CHANNEL, DAY);
    order.verify(repository).updatePolicy(ACCOUNT, CHANNEL, next);
  }

  @Test
  void rejectsOperationLimitAboveDailyLimit() {
    LimitException exception =
        assertThrows(
            LimitException.class,
            () ->
                service.updateLimits(
                    ACCOUNT, CHANNEL, new UpdateLimitsRequest(money("100"), money("101"))));
    assertEquals("INVALID_LIMITS", exception.code());
    verifyNoInteractions(repository);
  }

  @Test
  void rejectsLoweringDailyLimitBelowExistingConsumption() {
    when(repository.lockPolicy(ACCOUNT, CHANNEL)).thenReturn(Optional.of(POLICY));
    when(repository.consumed(ACCOUNT, CHANNEL, DAY)).thenReturn(money("600"));
    LimitException exception =
        assertThrows(
            LimitException.class,
            () ->
                service.updateLimits(
                    ACCOUNT, CHANNEL, new UpdateLimitsRequest(money("500"), money("400"))));
    assertEquals("LIMIT_BELOW_CONSUMPTION", exception.code());
    assertTrue(exception.getMessage().contains("600"));
    verify(repository, never()).updatePolicy(anyString(), any(), any());
  }

  @Test
  void rejectsMissingLockedPolicyDuringUpdate() {
    when(repository.lockPolicy(ACCOUNT, CHANNEL)).thenReturn(Optional.empty());
    assertEquals(
        "LIMIT_NOT_CONFIGURED",
        assertThrows(
                LimitException.class,
                () ->
                    service.updateLimits(
                        ACCOUNT, CHANNEL, new UpdateLimitsRequest(money("100"), money("50"))))
            .code());
  }

  @Test
  void approvesExactlyAtBothLimitsAndConsumesOnlyAfterLock() {
    when(repository.lockPolicy(ACCOUNT, CHANNEL)).thenReturn(Optional.of(POLICY));
    when(repository.consumed(ACCOUNT, CHANNEL, DAY)).thenReturn(money("300.00"));
    TransferResponse actual =
        service.validateTransfer(ACCOUNT, new TransferRequest(CHANNEL, money("700.00")));
    assertTrue(actual.approved());
    assertEquals(money("1000.00"), actual.consumed());
    assertEquals(money("0.00"), actual.remaining());
    assertEquals(DAY, actual.date());
    InOrder order = inOrder(repository);
    order.verify(repository).lockPolicy(ACCOUNT, CHANNEL);
    order.verify(repository).consumed(ACCOUNT, CHANNEL, DAY);
    order.verify(repository).addConsumption(ACCOUNT, CHANNEL, DAY, money("700.00"));
  }

  @Test
  void rejectsOverOperationLimitWithoutReadingOrChangingConsumption() {
    when(repository.lockPolicy(ACCOUNT, CHANNEL)).thenReturn(Optional.of(POLICY));
    LimitException exception =
        assertThrows(
            LimitException.class,
            () -> service.validateTransfer(ACCOUNT, new TransferRequest(CHANNEL, money("700.01"))));
    assertEquals("OPERATION_LIMIT_EXCEEDED", exception.code());
    assertTrue(exception.getMessage().contains("700.01"));
    verify(repository, never()).consumed(anyString(), any(), any());
    verify(repository, never()).addConsumption(anyString(), any(), any(), any());
  }

  @Test
  void secondValidationReevaluatesConsumptionAndRejectsWhenInsufficient() {
    when(repository.lockPolicy(ACCOUNT, CHANNEL)).thenReturn(Optional.of(POLICY));
    when(repository.consumed(ACCOUNT, CHANNEL, DAY)).thenReturn(money("0.00"), money("600.00"));
    TransferRequest request = new TransferRequest(CHANNEL, money("600.00"));
    assertTrue(service.validateTransfer(ACCOUNT, request).approved());
    LimitException exception =
        assertThrows(LimitException.class, () -> service.validateTransfer(ACCOUNT, request));
    assertEquals("DAILY_LIMIT_EXCEEDED", exception.code());
    assertTrue(exception.getMessage().contains("400.00"));
    verify(repository, times(1)).addConsumption(ACCOUNT, CHANNEL, DAY, request.amount());
    verify(repository, times(2)).lockPolicy(ACCOUNT, CHANNEL);
  }

  @Test
  void rejectsUnconfiguredChannel() {
    when(repository.lockPolicy(ACCOUNT, Channel.BRANCH)).thenReturn(Optional.empty());
    LimitException exception =
        assertThrows(
            LimitException.class,
            () ->
                service.validateTransfer(
                    ACCOUNT, new TransferRequest(Channel.BRANCH, money("1.00"))));
    assertEquals("LIMIT_NOT_CONFIGURED", exception.code());
    verify(repository, never()).addConsumption(anyString(), any(), any(), any());
  }

  @Test
  void nextBusinessDayUsesDifferentConsumptionKey() {
    Clock nextDay = Clock.fixed(Instant.parse("2026-12-31T06:00:00Z"), CLOCK.getZone());
    LocalDate tomorrow = DAY.plusDays(1);
    when(repository.lockPolicy(ACCOUNT, CHANNEL)).thenReturn(Optional.of(POLICY));
    when(repository.consumed(ACCOUNT, CHANNEL, tomorrow)).thenReturn(money("0.00"));
    TransferResponse result =
        new LimitsService(repository, nextDay)
            .validateTransfer(ACCOUNT, new TransferRequest(CHANNEL, money("5.00")));
    assertEquals(tomorrow, result.date());
    verify(repository).addConsumption(ACCOUNT, CHANNEL, tomorrow, money("5.00"));
  }

  private static BigDecimal money(String value) {
    return new BigDecimal(value);
  }
}
