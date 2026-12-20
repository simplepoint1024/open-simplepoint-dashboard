package org.simplepoint.plugin.infra.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventJobView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventLedgerSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventQuarantineView;
import org.simplepoint.plugin.infra.api.model.InfraModels.EventReplayAuditView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ReplayEventsResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Broker-agnostic durable platform event ledger reader and dead-letter replay operator operating
 * directly on {@code sp_event_jobs_v1}, {@code sp_event_quarantine_v1}, and {@code
 * sp_event_replays_v1}.
 */
@Component
class PlatformEventLedgerService {

  private final @Nullable JdbcTemplate jdbc;
  private final @Nullable TransactionTemplate txTemplate;

  @Autowired
  PlatformEventLedgerService(
      @Autowired(required = false) final @Nullable DataSource dataSource,
      @Autowired(required = false) final @Nullable PlatformTransactionManager txManager) {
    this.jdbc = dataSource == null ? null : new JdbcTemplate(dataSource);
    this.txTemplate = txManager == null ? null : new TransactionTemplate(txManager);
  }

  EventLedgerSummaryView summary() {
    if (jdbc == null) {
      return unavailableSummary();
    }
    try {
      long outboxPending = countJobs("OUTBOX", "PENDING");
      long outboxProcessing = countJobs("OUTBOX", "PROCESSING");
      long outboxDead = countJobs("OUTBOX", "DEAD");
      long inboxPending = countJobs("INBOX", "PENDING");
      long inboxProcessing = countJobs("INBOX", "PROCESSING");
      long inboxDead = countJobs("INBOX", "DEAD");
      Long quarantine =
          jdbc.queryForObject("select count(*) from sp_event_quarantine_v1", Long.class);
      return new EventLedgerSummaryView(
          true,
          outboxPending,
          outboxProcessing,
          outboxDead,
          inboxPending,
          inboxProcessing,
          inboxDead,
          quarantine == null ? 0L : quarantine);
    } catch (RuntimeException ignored) {
      return unavailableSummary();
    }
  }

  Page<EventJobView> queryJobs(final Map<String, String> filters, final Pageable pageable) {
    Pageable normalized = InfraTableQuerySupport.normalizePageable(pageable);
    if (jdbc == null) {
      return Page.empty(normalized);
    }
    try {
      StringBuilder where = new StringBuilder(" where 1=1");
      List<Object> args = new ArrayList<>();
      String direction = filters == null ? null : InfraActorAccess.trimToNull(filters.get("direction"));
      String state = filters == null ? null : InfraActorAccess.trimToNull(filters.get("state"));
      String owner = filters == null ? null : InfraActorAccess.trimToNull(filters.get("owner"));
      final String keyword = filters == null ? null : InfraActorAccess.trimToNull(filters.get("keyword"));
      if (direction != null) {
        where.append(" and direction = ?");
        args.add(stripOp(direction));
      }
      if (state != null) {
        where.append(" and state = ?");
        args.add(stripOp(state));
      }
      if (owner != null) {
        where.append(" and lower(owner) like ?");
        args.add("%" + stripOp(owner).toLowerCase(java.util.Locale.ROOT) + "%");
      }
      if (keyword != null) {
        String like = "%" + keyword.toLowerCase(java.util.Locale.ROOT) + "%";
        where.append(
            " and (lower(owner) like ? or lower(subscription) like ? or lower(event_id) like ?)");
        args.add(like);
        args.add(like);
        args.add(like);
      }
      Long total =
          jdbc.queryForObject(
              "select count(*) from sp_event_jobs_v1" + where, Long.class, args.toArray());
      long totalCount = total == null ? 0L : total;
      if (totalCount == 0L || normalized.getOffset() >= totalCount) {
        return new PageImpl<>(List.of(), normalized, totalCount);
      }
      List<Object> pageArgs = new ArrayList<>(args);
      pageArgs.add(normalized.getPageSize());
      pageArgs.add(normalized.getOffset());
      List<EventJobView> rows =
          jdbc.query(
              "select id, owner, direction, subscription, event_id, state, attempts, last_error,"
                  + " next_at, created_at from sp_event_jobs_v1"
                  + where
                  + " order by created_at desc, id desc limit ? offset ?",
              (rs, rowNum) ->
                  new EventJobView(
                      rs.getString("id"),
                      rs.getString("owner"),
                      rs.getString("direction"),
                      rs.getString("subscription"),
                      rs.getString("event_id"),
                      rs.getString("state"),
                      rs.getInt("attempts"),
                      rs.getString("last_error"),
                      toInstant(rs.getLong("next_at")),
                      toInstant(rs.getLong("created_at"))),
              pageArgs.toArray());
      return new PageImpl<>(rows, normalized, totalCount);
    } catch (RuntimeException ignored) {
      return Page.empty(normalized);
    }
  }

  Page<EventQuarantineView> queryQuarantine(final Pageable pageable) {
    Pageable normalized = InfraTableQuerySupport.normalizePageable(pageable);
    if (jdbc == null) {
      return Page.empty(normalized);
    }
    try {
      Long total = jdbc.queryForObject("select count(*) from sp_event_quarantine_v1", Long.class);
      long totalCount = total == null ? 0L : total;
      if (totalCount == 0L || normalized.getOffset() >= totalCount) {
        return new PageImpl<>(List.of(), normalized, totalCount);
      }
      List<EventQuarantineView> rows =
          jdbc.query(
              "select id, owner, subscription, body_base64, original_bytes, created_at"
                  + " from sp_event_quarantine_v1 order by created_at desc, id desc limit ? offset ?",
              (rs, rowNum) ->
                  new EventQuarantineView(
                      rs.getString("id"),
                      rs.getString("owner"),
                      rs.getString("subscription"),
                      rs.getInt("original_bytes"),
                      decodePreview(rs.getString("body_base64")),
                      toInstant(rs.getLong("created_at"))),
              normalized.getPageSize(),
              normalized.getOffset());
      return new PageImpl<>(rows, normalized, totalCount);
    } catch (RuntimeException ignored) {
      return Page.empty(normalized);
    }
  }

  Page<EventReplayAuditView> queryReplayAudits(final Pageable pageable) {
    Pageable normalized = InfraTableQuerySupport.normalizePageable(pageable);
    if (jdbc == null) {
      return Page.empty(normalized);
    }
    try {
      Long total = jdbc.queryForObject("select count(*) from sp_event_replays_v1", Long.class);
      long totalCount = total == null ? 0L : total;
      if (totalCount == 0L || normalized.getOffset() >= totalCount) {
        return new PageImpl<>(List.of(), normalized, totalCount);
      }
      List<EventReplayAuditView> rows =
          jdbc.query(
              "select id, job_id, actor, reason, created_at from sp_event_replays_v1"
                  + " order by created_at desc, id desc limit ? offset ?",
              (rs, rowNum) ->
                  new EventReplayAuditView(
                      rs.getString("id"),
                      rs.getString("job_id"),
                      rs.getString("actor"),
                      rs.getString("reason"),
                      toInstant(rs.getLong("created_at"))),
              normalized.getPageSize(),
              normalized.getOffset());
      return new PageImpl<>(rows, normalized, totalCount);
    } catch (RuntimeException ignored) {
      return Page.empty(normalized);
    }
  }

  ReplayEventsResult replayDeadJobs(
      final List<String> jobIds, final String actor, final String reason) {
    if (jdbc == null || jobIds == null || jobIds.isEmpty()) {
      return new ReplayEventsResult(0, 0, List.of());
    }
    List<String> validIds =
        jobIds.stream()
            .filter(id -> id != null && !id.isBlank())
            .map(String::trim)
            .distinct()
            .limit(100)
            .toList();
    if (validIds.isEmpty()) {
      return new ReplayEventsResult(0, 0, List.of());
    }
    RunnableOrResult<ReplayEventsResult> work =
        () -> {
          long nowMillis = System.currentTimeMillis();
          List<String> replayed = new ArrayList<>();
          for (String jobId : validIds) {
            int updated =
                jdbc.update(
                    "update sp_event_jobs_v1 set state = 'PENDING', attempts = 0, next_at = ?,"
                        + " last_error = null where id = ? and state = 'DEAD'",
                    nowMillis,
                    jobId);
            if (updated == 1) {
              jdbc.update(
                  "insert into sp_event_replays_v1 (id, job_id, actor, reason, created_at)"
                      + " values (?, ?, ?, ?, ?)",
                  UUID.randomUUID().toString(),
                  jobId,
                  actor,
                  reason,
                  nowMillis);
              replayed.add(jobId);
            }
          }
          return new ReplayEventsResult(validIds.size(), replayed.size(), replayed);
        };
    if (txTemplate != null) {
      return txTemplate.execute(status -> work.run());
    }
    return work.run();
  }

  private long countJobs(final String direction, final String state) {
    Long count =
        jdbc.queryForObject(
            "select count(*) from sp_event_jobs_v1 where direction = ? and state = ?",
            Long.class,
            direction,
            state);
    return count == null ? 0L : count;
  }

  private static String stripOp(final String raw) {
    int idx = raw.indexOf(':');
    return idx > 0 ? raw.substring(idx + 1).trim() : raw.trim();
  }

  private static Instant toInstant(final long millis) {
    return millis <= 0L ? Instant.EPOCH : Instant.ofEpochMilli(millis);
  }

  private static String decodePreview(final @Nullable String base64) {
    if (base64 == null || base64.isBlank()) {
      return "";
    }
    try {
      String decoded = new String(Base64.getDecoder().decode(base64), StandardCharsets.UTF_8);
      return decoded.length() > 512 ? decoded.substring(0, 512) + "..." : decoded;
    } catch (IllegalArgumentException ignored) {
      return "(binary)";
    }
  }

  private static EventLedgerSummaryView unavailableSummary() {
    return new EventLedgerSummaryView(false, 0L, 0L, 0L, 0L, 0L, 0L, 0L);
  }

  @FunctionalInterface
  private interface RunnableOrResult<T> {
    T run();
  }
}
