package org.simplepoint.plugin.dna.runtime.service.record;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.simplepoint.api.numbering.SerialNumberFormat;
import org.simplepoint.api.numbering.SerialNumberRule;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeErrorCode;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.service.schema.ManagedRuntimeDataSourceProvider.ManagedRuntimeDataSource;
import org.simplepoint.plugin.dna.runtime.service.schema.PhysicalSchemaTarget;

/** Allocates and binds trusted generated values on the record transaction's physical connection. */
final class RecordSerialNumbers {
  private static final String PLATFORM_ACTOR = "platform-numbering";

  private RecordSerialNumbers() {}

  record Field(String id, SerialNumberRule rule) {}

  record Write(
      PhysicalSchemaTarget target,
      Map<String, Object> values,
      Consumer<Map<String, Object>> validateScope) {}

  static RecordSqlStatement resolve(
      RecordSqlStatement statement,
      Connection connection,
      ManagedRuntimeDataSource handle,
      RecordExecutionDeadline deadline) {
    var write = statement.serialNumbers();
    if (write == null) {
      return statement;
    }
    var subject = statement.subject();
    var generated = new HashMap<Field, String>();
    // Stable ordering takes namespace-wide Snowflake locks before custom field locks.
    var fields =
        write.values().values().stream()
            .filter(Field.class::isInstance)
            .map(Field.class::cast)
            .sorted(
                java.util.Comparator.comparing((Field field) -> field.rule().mode())
                    .thenComparing(Field::id))
            .toList();
    for (var field : fields) {
      boolean snowflake = field.rule().mode() == SerialNumberRule.Mode.SNOWFLAKE;
      String counterOwner = snowflake ? PLATFORM_ACTOR : subject.tenantId();
      generated.put(
          field,
          SerialNumberFormat.generate(
              field.rule(),
              statement.updatedAt(),
              (period, minimum) -> {
                String key =
                    snowflake
                        ? period
                        : String.join(
                            "\u0000", counterOwner, subject.modelId(), field.id(), period);
                String id = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
                return allocate(
                    connection,
                    handle,
                    write.target(),
                    id,
                    counterOwner,
                    statement.updatedAt(),
                    minimum,
                    deadline);
              }));
    }
    var values = new LinkedHashMap<>(write.values());
    values.replaceAll((code, value) -> value instanceof Field field ? generated.get(field) : value);
    write.validateScope().accept(values);
    return new RecordSqlStatement(
        statement.sql(),
        statement.parameters().stream()
            .map(value -> value instanceof Field field ? generated.get(field) : value)
            .toList(),
        statement.mutationType(),
        statement.recordId(),
        statement.resultVersion(),
        statement.updatedAt(),
        subject);
  }

  private static long allocate(
      Connection connection,
      ManagedRuntimeDataSource handle,
      PhysicalSchemaTarget target,
      String id,
      String tenant,
      Instant at,
      long minimum,
      RecordExecutionDeadline deadline) {
    var core = handle.coreDialect();
    var context = handle.supportContext();
    var runtime = handle.runtimeDialect();
    String table = runtime.recordSerialNumberCounterTable(core, context, target);
    var quote =
        (java.util.function.Function<String, String>) name -> core.quoteIdentifier(name, context);
    String identity = quote.apply("id");
    String value = quote.apply("last_value");
    String updated = quote.apply("updated_at");
    String columns =
        String.join(
            ", ",
            List.of(
                    "id",
                    "tenant_id",
                    "record_version",
                    "created_by",
                    "created_at",
                    "updated_by",
                    "updated_at",
                    "last_value")
                .stream()
                .map(quote)
                .toList());
    boolean postgres =
        switch (runtime.dialectId()) {
          case "postgresql" -> true;
          case "mysql" -> false;
          default ->
              throw new DnaRuntimeException(
                  DnaRuntimeErrorCode.DIALECT_OPERATION_UNSUPPORTED,
                  "This dialect does not support transactional serial numbers");
        };
    String update =
        value
            + " = GREATEST("
            + (postgres ? "serial_counter." : "")
            + value
            + " + 1, ?), "
            + updated
            + " = ?";
    String sql =
        "INSERT INTO "
            + table
            + (postgres ? " AS serial_counter" : "")
            + " ("
            + columns
            + ") VALUES (?, ?, 0, ?, ?, ?, ?, ?) "
            + (postgres
                ? "ON CONFLICT (" + identity + ") DO UPDATE SET " + update
                : "ON DUPLICATE KEY UPDATE " + update);
    Timestamp time = Timestamp.from(at);
    try (var write = prepare(connection, sql, deadline)) {
      write.setString(1, id);
      write.setString(2, tenant);
      write.setString(3, PLATFORM_ACTOR);
      write.setTimestamp(4, time);
      write.setString(5, PLATFORM_ACTOR);
      write.setTimestamp(6, time);
      write.setLong(7, minimum);
      write.setLong(8, minimum);
      write.setTimestamp(9, time);
      write.executeUpdate();
      try (var read =
          prepare(
              connection,
              "SELECT " + value + " FROM " + table + " WHERE " + identity + " = ?",
              deadline)) {
        read.setString(1, id);
        try (var rows = read.executeQuery()) {
          if (rows.next()) {
            return rows.getLong(1);
          }
        }
      }
      throw new DnaRuntimeException(
          DnaRuntimeErrorCode.PERSISTENCE_FAILED, "Serial number counter was unavailable");
    } catch (SQLException failure) {
      throw new DnaRuntimeException(
          DnaRuntimeErrorCode.RECORD_EXECUTION_FAILED,
          "Serial number counter could not be allocated",
          failure);
    }
  }

  private static PreparedStatement prepare(
      Connection connection, String sql, RecordExecutionDeadline deadline) throws SQLException {
    int seconds = (deadline.remainingMillis() + 999) / 1000;
    var statement = connection.prepareStatement(sql);
    try {
      statement.setQueryTimeout(seconds);
      return statement;
    } catch (SQLException failure) {
      statement.close();
      throw failure;
    }
  }
}
