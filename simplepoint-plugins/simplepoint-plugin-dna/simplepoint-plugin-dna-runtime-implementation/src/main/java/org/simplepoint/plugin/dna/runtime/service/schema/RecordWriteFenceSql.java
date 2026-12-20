package org.simplepoint.plugin.dna.runtime.service.schema;

import java.util.List;
import java.util.function.Function;

/** Native transaction-lock infrastructure SQL; business Record queries and DML still use Calcite. */
public record RecordWriteFenceSql(String initialize, String lockShared, String lockExclusive, String advance) {

  /** Compiles fixed columns using the selected database dialect's identifier quoting. */
  static RecordWriteFenceSql compile(final String table, final Function<String, String> quote,
      final String duplicateSuffix) {
    String columns = String.join(", ", List.of("id", "tenant_id", "record_version", "created_by", "created_at",
        "updated_by", "updated_at", "model_id", "write_revision", "previous_revision", "publication_fingerprint")
        .stream().map(quote).toList());
    String identity = identityClause(quote);
    String select = selectClause(table, quote, identity);
    String update = updateClause(table, quote, identity);
    return new RecordWriteFenceSql("INSERT INTO " + table + " (" + columns
        + ") VALUES (?, ?, 0, ?, ?, ?, ?, ?, 0, 0, ?)" + duplicateSuffix,
        select + " FOR SHARE", select + " FOR UPDATE", update);
  }

  /** Compiles idempotent MERGE initialization and dialect-specific locking clauses. */
  static RecordWriteFenceSql compileMerge(
      final String table,
      final Function<String, String> quote,
      final boolean fromDual,
      final String mergeTargetHint,
      final String sharedLockQuery,
      final String exclusiveLockQuery,
      final String mergeTerminator) {
    List<String> columnNames = List.of("id", "tenant_id", "record_version", "created_by", "created_at",
        "updated_by", "updated_at", "model_id", "write_revision", "previous_revision", "publication_fingerprint");
    String columns = String.join(", ", columnNames.stream().map(quote).toList());
    String sourceSelect = "? AS " + quote.apply("id")
        + ", ? AS " + quote.apply("tenant_id")
        + ", 0 AS " + quote.apply("record_version")
        + ", ? AS " + quote.apply("created_by")
        + ", ? AS " + quote.apply("created_at")
        + ", ? AS " + quote.apply("updated_by")
        + ", ? AS " + quote.apply("updated_at")
        + ", ? AS " + quote.apply("model_id")
        + ", 0 AS " + quote.apply("write_revision")
        + ", 0 AS " + quote.apply("previous_revision")
        + ", ? AS " + quote.apply("publication_fingerprint")
        + (fromDual ? " FROM DUAL" : "");
    String sourceValues = String.join(", ", columnNames.stream().map(name -> "s." + quote.apply(name)).toList());
    String idColumn = quote.apply("id");
    String initialize = "MERGE INTO " + table + mergeTargetHint + " t USING (SELECT " + sourceSelect
        + ") s ON (t." + idColumn + " = s." + idColumn + ") WHEN NOT MATCHED THEN INSERT (" + columns
        + ") VALUES (" + sourceValues + ")" + mergeTerminator;
    String identity = identityClause(quote);
    String update = updateClause(table, quote, identity);
    return new RecordWriteFenceSql(initialize, sharedLockQuery, exclusiveLockQuery, update);
  }

  static String identityClause(final Function<String, String> quote) {
    return quote.apply("id") + " = ? AND " + quote.apply("tenant_id") + " = ? AND "
        + quote.apply("model_id") + " = ? AND " + quote.apply("deleted_at") + " IS NULL";
  }

  static String selectClause(
      final String table, final Function<String, String> quote, final String identity) {
    return "SELECT " + quote.apply("write_revision") + ", " + quote.apply("publication_fingerprint")
        + ", " + quote.apply("previous_revision")
        + " FROM " + table + " WHERE " + identity;
  }

  private static String updateClause(
      final String table, final Function<String, String> quote, final String identity) {
    return "UPDATE " + table + " SET " + quote.apply("write_revision") + " = ?, "
        + quote.apply("publication_fingerprint") + " = ?, " + quote.apply("previous_revision") + " = ?, "
        + quote.apply("updated_by") + " = ?, "
        + quote.apply("updated_at") + " = ?, " + quote.apply("record_version") + " = "
        + quote.apply("record_version") + " + 1 WHERE " + identity + " AND " + quote.apply("write_revision") + " = ?";
  }
}
