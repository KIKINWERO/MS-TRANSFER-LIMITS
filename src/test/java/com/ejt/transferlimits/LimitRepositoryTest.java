package com.ejt.transferlimits;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.ejt.transferlimits.LimitModels.ChannelLimit;
import com.ejt.transferlimits.LimitModels.Policy;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

class LimitRepositoryTest {
  private final LocalDate day = LocalDate.of(2026, 12, 30);
  private final BigDecimal daily = new BigDecimal("1000.00");
  private final BigDecimal operation = new BigDecimal("750.00");
  private final BigDecimal used = new BigDecimal("100.00");
  private final Policy policy = new Policy(daily, operation);
  private JdbcTemplate jdbc;
  private ResultSet rs;
  private LimitRepository repository;

  @BeforeEach
  void setUp() throws Exception {
    jdbc = mock(JdbcTemplate.class);
    rs = mock(ResultSet.class);
    repository = new LimitRepository(jdbc);
    when(rs.getBigDecimal("daily_limit")).thenReturn(daily);
    when(rs.getBigDecimal("operation_limit")).thenReturn(operation);
    when(rs.getBigDecimal("consumed")).thenReturn(used);
    when(rs.getString("channel")).thenReturn("WEB");
  }

  @Test
  void mapsAccountLimitsAndRemaining() {
    when(jdbc.query(
            contains("LEFT JOIN daily_consumption"),
            org.mockito.ArgumentMatchers.<RowMapper<ChannelLimit>>any(),
            eq(day),
            eq("A")))
        .thenAnswer(call -> List.of(call.<RowMapper<ChannelLimit>>getArgument(1).mapRow(rs, 0)));
    assertEquals(
        List.of(ChannelLimit.of(Channel.WEB, policy, used)), repository.findByAccount("A", day));
  }

  @Test
  void locksAccountChannelAndMapsPolicy() {
    when(jdbc.query(
            contains("FOR UPDATE"),
            org.mockito.ArgumentMatchers.<RowMapper<Policy>>any(),
            eq("A"),
            eq("WEB")))
        .thenAnswer(call -> List.of(call.<RowMapper<Policy>>getArgument(1).mapRow(rs, 0)));
    assertEquals(Optional.of(policy), repository.lockPolicy("A", Channel.WEB));
  }

  @Test
  void missingPolicyReturnsEmpty() {
    when(jdbc.query(
            contains("FOR UPDATE"),
            org.mockito.ArgumentMatchers.<RowMapper<Policy>>any(),
            eq("A"),
            eq("WEB")))
        .thenReturn(List.of());
    assertTrue(repository.lockPolicy("A", Channel.WEB).isEmpty());
  }

  @Test
  void readsDailyConsumptionAndStartsNewDayAtZero() {
    when(jdbc.query(
            contains("WHERE account_id"),
            org.mockito.ArgumentMatchers.<RowMapper<BigDecimal>>any(),
            eq("A"),
            eq("WEB"),
            eq(day)))
        .thenAnswer(call -> List.of(call.<RowMapper<BigDecimal>>getArgument(1).mapRow(rs, 0)));
    when(jdbc.query(
            contains("WHERE account_id"),
            org.mockito.ArgumentMatchers.<RowMapper<BigDecimal>>any(),
            eq("A"),
            eq("WEB"),
            eq(day.plusDays(1))))
        .thenReturn(List.of());
    assertEquals(used, repository.consumed("A", Channel.WEB, day));
    assertEquals(BigDecimal.ZERO, repository.consumed("A", Channel.WEB, day.plusDays(1)));
  }

  @Test
  void writesWithBoundParametersAndConflictSafeInserts() {
    repository.ensurePolicy("A", Channel.WEB, policy);
    repository.updatePolicy("A", Channel.WEB, policy);
    repository.addConsumption("A", Channel.WEB, day, used);

    verify(jdbc)
        .update(
            contains("ON CONFLICT (account_id, channel) DO NOTHING"),
            eq("A"),
            eq("WEB"),
            eq(daily),
            eq(operation));
    verify(jdbc)
        .update(contains("UPDATE account_limits"), eq(daily), eq(operation), eq("A"), eq("WEB"));
    verify(jdbc)
        .update(
            contains("daily_consumption.consumed + EXCLUDED.consumed"),
            eq("A"),
            eq("WEB"),
            eq(day),
            eq(used));
  }
}
