package org.simplepoint.plugin.dna.runtime.service.record;

import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeErrorCode;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.springframework.security.access.AccessDeniedException;

/** Exact vendor diagnostics only; this classification alone never authorizes transaction replay. */
final class RecordContentionFailures {
  private static final Set<String> POSTGRES_STATES = Set.of("40001", "40P01", "55P03");
  private static final Set<String> DM_STATES = Set.of("40001", "40P01");
  private static final Set<Integer> DM_CODES = Set.of(-6001, -6003, -6004);
  private static final Set<Integer> ORACLE_CODES = Set.of(54, 60, 8177);
  private static final Set<Integer> SQLSERVER_CODES = Set.of(1205, 1222);
  private static final Set<String> SUPPORTED_DIALECTS =
      Set.of("postgresql", "mysql", "kingbase", "dm", "oracle", "sqlserver");

  private RecordContentionFailures() {}

  static boolean retryable(final String dialect, final Throwable failure) {
    if (dialect == null || !SUPPORTED_DIALECTS.contains(dialect)) {
      return false;
    }
    var pending = new ArrayDeque<Throwable>();
    var visited = Collections.newSetFromMap(new IdentityHashMap<Throwable, Boolean>());
    pending.add(failure);
    boolean found = false;
    while (!pending.isEmpty()) {
      var current = pending.removeFirst();
      if (!visited.add(current)) {
        continue;
      }
      if (visited.size() > 32
          || current instanceof RecordMutationMissException
          || current instanceof AccessDeniedException
          || current instanceof DnaRuntimeException domain
              && domain.errorCode() != DnaRuntimeErrorCode.RECORD_EXECUTION_FAILED) {
        return false;
      }
      if (current instanceof SQLException sql) {
        String state = sql.getSQLState();
        boolean matches = matchesDialectContention(dialect, state, sql.getErrorCode());
        if (matches) {
          found = true;
        } else if (state != null || sql.getErrorCode() != 0) {
          // A second concrete diagnostic (connection loss, integrity, cancellation, etc.) wins.
          return false;
        }
        if (sql.getNextException() != null) {
          pending.addLast(sql.getNextException());
        }
      }
      if (current.getCause() != null) {
        pending.addLast(current.getCause());
      }
      // Suppressed cleanup failures do not turn the primary failure into contention.
    }
    return found;
  }

  private static boolean matchesDialectContention(
      final String dialect, final String state, final int errorCode) {
    String safeState = state == null ? "" : state;
    return switch (dialect) {
      case "postgresql", "kingbase" -> POSTGRES_STATES.contains(safeState);
      case "mysql" ->
          "40001".equals(safeState) && errorCode == 1213
              || ("HY000".equals(safeState) || "40001".equals(safeState)) && errorCode == 1205;
      case "dm" -> DM_STATES.contains(safeState) || DM_CODES.contains(errorCode);
      case "oracle" -> ORACLE_CODES.contains(errorCode);
      case "sqlserver" -> SQLSERVER_CODES.contains(errorCode);
      default -> false;
    };
  }
}
