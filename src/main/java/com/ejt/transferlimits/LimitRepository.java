package com.ejt.transferlimits;

import com.ejt.transferlimits.LimitModels.ChannelLimit;
import com.ejt.transferlimits.LimitModels.Policy;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class LimitRepository {
  private final JdbcTemplate jdbc;

  public LimitRepository(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public List<ChannelLimit> findByAccount(String accountId, LocalDate date) {
    return jdbc.query(
        """
        SELECT l.channel, l.daily_limit, l.operation_limit, COALESCE(c.consumed, 0) AS consumed
        FROM account_limits l
        LEFT JOIN daily_consumption c
          ON c.account_id = l.account_id AND c.channel = l.channel AND c.business_date = ?
        WHERE l.account_id = ?
        ORDER BY l.channel
        """,
        (rs, row) ->
            ChannelLimit.of(
                Channel.valueOf(rs.getString("channel")),
                new Policy(rs.getBigDecimal("daily_limit"), rs.getBigDecimal("operation_limit")),
                rs.getBigDecimal("consumed")),
        date,
        accountId);
  }

  // Both limit updates and transfer validation serialize on this same persistent row.
  public Optional<Policy> lockPolicy(String accountId, Channel channel) {
    return jdbc
        .query(
            """
            SELECT daily_limit, operation_limit FROM account_limits
            WHERE account_id = ? AND channel = ? FOR UPDATE
            """,
            (rs, row) ->
                new Policy(rs.getBigDecimal("daily_limit"), rs.getBigDecimal("operation_limit")),
            accountId,
            channel.name())
        .stream()
        .findFirst();
  }

  public void ensurePolicy(String accountId, Channel channel, Policy policy) {
    jdbc.update(
        """
        INSERT INTO account_limits (account_id, channel, daily_limit, operation_limit)
        VALUES (?, ?, ?, ?) ON CONFLICT (account_id, channel) DO NOTHING
        """,
        accountId,
        channel.name(),
        policy.dailyLimit(),
        policy.operationLimit());
  }

  public void updatePolicy(String accountId, Channel channel, Policy policy) {
    jdbc.update(
        """
        UPDATE account_limits SET daily_limit = ?, operation_limit = ?
        WHERE account_id = ? AND channel = ?
        """,
        policy.dailyLimit(),
        policy.operationLimit(),
        accountId,
        channel.name());
  }

  public BigDecimal consumed(String accountId, Channel channel, LocalDate date) {
    return jdbc
        .query(
            """
            SELECT consumed FROM daily_consumption
            WHERE account_id = ? AND channel = ? AND business_date = ?
            """,
            (rs, row) -> rs.getBigDecimal("consumed"),
            accountId,
            channel.name(),
            date)
        .stream()
        .findFirst()
        .orElse(BigDecimal.ZERO);
  }

  public void addConsumption(String accountId, Channel channel, LocalDate date, BigDecimal amount) {
    jdbc.update(
        """
        INSERT INTO daily_consumption (account_id, channel, business_date, consumed)
        VALUES (?, ?, ?, ?)
        ON CONFLICT (account_id, channel, business_date)
        DO UPDATE SET consumed = daily_consumption.consumed + EXCLUDED.consumed
        """,
        accountId,
        channel.name(),
        date,
        amount);
  }
}
