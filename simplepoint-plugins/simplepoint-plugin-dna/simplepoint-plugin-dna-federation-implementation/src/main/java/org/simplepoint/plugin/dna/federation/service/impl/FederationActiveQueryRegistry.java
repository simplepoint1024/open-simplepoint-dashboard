package org.simplepoint.plugin.dna.federation.service.impl;

import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.simplepoint.data.calcite.core.query.ActiveSqlStatementRegistry;
import org.simplepoint.plugin.dna.federation.api.vo.FederationQueryModels;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Coordinates live SQL execution metadata and cancellation across SQL console and external DNA
 * JDBC sessions.
 */
@Component
public class FederationActiveQueryRegistry {

  private static final int SQL_PREVIEW_MAX = 240;

  private final ConcurrentHashMap<String, RunningEntry> active = new ConcurrentHashMap<>();

  /** Registers an active SQL execution and returns a handle that cleans up on completion. */
  public TrackedExecution start(
      final String requestedExecutionId,
      final String catalogCode,
      final FederationQueryModels.SqlExecutionMode mode,
      final String sql) {
    String executionId = normalizeExecutionId(requestedExecutionId);
    String principal = currentPrincipal();
    RunningEntry entry =
        new RunningEntry(
            executionId,
            catalogCode == null ? "" : catalogCode,
            mode == null ? FederationQueryModels.SqlExecutionMode.FEDERATION.name() : mode.name(),
            previewSql(sql),
            principal,
            Instant.now());
    active.put(executionId, entry);
    ActiveSqlStatementRegistry.ExecutionHandle statementHandle =
        ActiveSqlStatementRegistry.open(executionId);
    return new TrackedExecution(executionId, entry, statementHandle);
  }

  /** Cancels a running query if the caller owns it or holds Administrator role. */
  public boolean cancel(final String executionId) {
    if (executionId == null || executionId.isBlank()) {
      return false;
    }
    String key = executionId.trim();
    RunningEntry entry = active.get(key);
    if (entry == null) {
      return ActiveSqlStatementRegistry.cancel(key);
    }
    if (!canManage(entry)) {
      throw new IllegalStateException("无权终止其他用户的查询任务");
    }
    entry.cancelled = true;
    return ActiveSqlStatementRegistry.cancel(key);
  }

  /** Cancels any running query by execution ID (used by authenticated socket CANCEL frames). */
  public boolean cancelForOwner(final String executionId, final String ownerSubject) {
    if (executionId == null || executionId.isBlank()) {
      return false;
    }
    String key = executionId.trim();
    RunningEntry entry = active.get(key);
    if (entry != null && ownerSubject != null && !ownerSubject.isBlank()
        && !entry.executedBy.equalsIgnoreCase(ownerSubject.trim())
        && !isAdministrator()) {
      throw new IllegalStateException("无权终止其他用户的查询任务");
    }
    if (entry != null) {
      entry.cancelled = true;
    }
    return ActiveSqlStatementRegistry.cancel(key);
  }

  /** Lists active queries visible to the current caller (all for Administrator, own otherwise). */
  public List<FederationQueryModels.ActiveSqlExecution> listActive() {
    boolean admin = isAdministrator();
    String principal = currentPrincipal();
    Instant now = Instant.now();
    return active.values().stream()
        .filter(entry -> admin || Objects.equals(entry.executedBy, principal))
        .sorted(Comparator.comparing(entry -> entry.startedAt))
        .map(
            entry ->
                new FederationQueryModels.ActiveSqlExecution(
                    entry.executionId,
                    entry.catalogCode,
                    entry.executionMode,
                    entry.sqlPreview,
                    entry.executedBy,
                    entry.startedAt,
                    Math.max(0L, Duration.between(entry.startedAt, now).toMillis()),
                    entry.cancelled))
        .toList();
  }

  private boolean canManage(final RunningEntry entry) {
    return isAdministrator() || Objects.equals(entry.executedBy, currentPrincipal());
  }

  private static String normalizeExecutionId(final String requested) {
    if (requested != null && !requested.isBlank()) {
      String trimmed = requested.trim();
      if (trimmed.length() <= 128) {
        return trimmed;
      }
    }
    return UUID.randomUUID().toString();
  }

  private static String previewSql(final String sql) {
    if (sql == null) {
      return "";
    }
    String compact = sql.replaceAll("\\s+", " ").trim();
    return compact.length() > SQL_PREVIEW_MAX
        ? compact.substring(0, SQL_PREVIEW_MAX) + "..."
        : compact;
  }

  private static String currentPrincipal() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || auth.getName() == null || auth.getName().isBlank()) {
      return "anonymous";
    }
    return auth.getName().trim();
  }

  private static boolean isAdministrator() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    return auth != null
        && auth.getAuthorities().stream()
            .anyMatch(granted -> "ROLE_Administrator".equals(granted.getAuthority()));
  }

  private static final class RunningEntry {
    private final String executionId;
    private final String catalogCode;
    private final String executionMode;
    private final String sqlPreview;
    private final String executedBy;
    private final Instant startedAt;
    private volatile boolean cancelled;

    private RunningEntry(
        final String executionId,
        final String catalogCode,
        final String executionMode,
        final String sqlPreview,
        final String executedBy,
        final Instant startedAt) {
      this.executionId = executionId;
      this.catalogCode = catalogCode;
      this.executionMode = executionMode;
      this.sqlPreview = sqlPreview;
      this.executedBy = executedBy;
      this.startedAt = startedAt;
    }
  }

  /** Scoped handle tracking one execution inside both metadata and statement registries. */
  public final class TrackedExecution implements AutoCloseable {

    private final String executionId;
    private final RunningEntry entry;
    private final ActiveSqlStatementRegistry.ExecutionHandle statementHandle;

    private TrackedExecution(
        final String executionId,
        final RunningEntry entry,
        final ActiveSqlStatementRegistry.ExecutionHandle statementHandle) {
      this.executionId = executionId;
      this.entry = entry;
      this.statementHandle = statementHandle;
    }

    /** Returns the unique execution identifier assigned to this tracked query. */
    public String executionId() {
      return executionId;
    }

    public boolean isCancelled() {
      return entry.cancelled || statementHandle.isCancelled();
    }

    @Override
    public void close() {
      active.remove(executionId, entry);
      statementHandle.close();
    }
  }
}
