package org.simplepoint.data.calcite.core.query;

import java.sql.SQLException;
import java.sql.Statement;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Tracks live JDBC statements by logical execution ID so long-running Calcite or native queries
 * can be cancelled promptly across threads.
 */
public final class ActiveSqlStatementRegistry {

  private static final ConcurrentHashMap<String, ExecutionSlot> SLOTS = new ConcurrentHashMap<>();

  private ActiveSqlStatementRegistry() {}

  /**
   * Opens a logical execution lifecycle for the supplied execution ID. Closing the returned handle
   * releases the slot and prevents unbounded growth.
   */
  public static ExecutionHandle open(final String executionId) {
    if (executionId == null || executionId.isBlank()) {
      return ExecutionHandle.NOOP;
    }
    String key = executionId.trim();
    ExecutionSlot slot = new ExecutionSlot();
    SLOTS.put(key, slot);
    return new ExecutionHandle(key, slot);
  }

  /**
   * Attaches a live JDBC {@link Statement} to an active execution slot. If the execution was
   * already cancelled before attachment, the statement is cancelled immediately and an exception is
   * thrown.
   */
  public static AutoCloseable attach(final String executionId, final Statement statement)
      throws SQLException {
    if (executionId == null || executionId.isBlank() || statement == null) {
      return () -> {};
    }
    ExecutionSlot slot = SLOTS.get(executionId.trim());
    if (slot == null) {
      return () -> {};
    }
    if (slot.cancelled.get()) {
      cancelQuietly(statement);
      throw new SQLException("SQL 执行已取消", "57014");
    }
    slot.statements.add(statement);
    if (slot.cancelled.get()) {
      slot.statements.remove(statement);
      cancelQuietly(statement);
      throw new SQLException("SQL 执行已取消", "57014");
    }
    return () -> slot.statements.remove(statement);
  }

  /** Returns whether the execution has been marked cancelled. */
  public static boolean isCancelled(final String executionId) {
    if (executionId == null || executionId.isBlank()) {
      return false;
    }
    ExecutionSlot slot = SLOTS.get(executionId.trim());
    return slot != null && slot.cancelled.get();
  }

  /**
   * Requests cancellation for all live statements associated with {@code executionId}.
   *
   * @return {@code true} if an active execution existed and cancellation was signalled
   */
  public static boolean cancel(final String executionId) {
    if (executionId == null || executionId.isBlank()) {
      return false;
    }
    ExecutionSlot slot = SLOTS.get(executionId.trim());
    if (slot == null) {
      return false;
    }
    slot.cancelled.set(true);
    for (Statement statement : slot.statements) {
      cancelQuietly(statement);
    }
    return true;
  }

  private static void cancelQuietly(final Statement statement) {
    try {
      if (!statement.isClosed()) {
        statement.cancel();
      }
    } catch (SQLException | RuntimeException ignored) {
      // Best-effort cancellation; statement may already have completed or closed.
    }
  }

  private static final class ExecutionSlot {
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final Set<Statement> statements = ConcurrentHashMap.newKeySet();
  }

  /** Handle guarding the lifecycle of one tracked execution slot. */
  public static final class ExecutionHandle implements AutoCloseable {

    private static final ExecutionHandle NOOP = new ExecutionHandle(null, null);

    private final String executionId;
    private final ExecutionSlot slot;

    private ExecutionHandle(final String executionId, final ExecutionSlot slot) {
      this.executionId = executionId;
      this.slot = slot;
    }

    /** Returns whether this execution was cancelled. */
    public boolean isCancelled() {
      return slot != null && slot.cancelled.get();
    }

    @Override
    public void close() {
      if (executionId != null && slot != null) {
        SLOTS.remove(executionId, slot);
      }
    }
  }
}
