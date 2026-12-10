package org.simplepoint.plugin.dna.runtime.service.record;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.simplepoint.api.numbering.SerialNumberRule;
import org.simplepoint.api.numbering.SerialNumberRule.Mode;
import org.simplepoint.api.numbering.SerialNumberRule.Reset;
import org.simplepoint.data.calcite.core.query.DefaultCalciteQueryEngine;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.api.record.RecordCreateMutation;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldDefinition;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldType;
import org.simplepoint.plugin.dna.runtime.service.schema.RecordJournalProvisioner;

class RecordSerialNumberDatabaseTest {
  @ParameterizedTest
  @ValueSource(booleans = {true, false})
  void allocatesInsideTheWriteTransactionAndReplaysOneAssignment(boolean postgres)
      throws Exception {
    var custom = new SerialNumberRule(1, Mode.CUSTOM, "PO-{seq:4}", Reset.NEVER, "UTC", 7);
    var fields =
        List.of(
            field("serial", custom),
            field("snow", new SerialNumberRule(1, Mode.SNOWFLAKE, null, null, null, null)),
            field("uuid", new SerialNumberRule(1, Mode.UUID, null, null, null, null)));
    try (var fixture =
        new RecordReferenceIntegrityDatabaseTest.Fixture(
            postgres, false, false, new DefaultCalciteQueryEngine(), fields)) {
      var model = fixture.customer;
      new RecordJournalProvisioner(fixture.schemaBackend).prepare(model.target());
      var admission = new RecordWriteAdmission("tenant-a", 0);
      var command = fixture.create(model, Map.of());
      var operation =
          new RecordOperationIdentity(
              UUID.randomUUID().toString(),
              "tenant-a",
              "user",
              model.physicalModelId(),
              "serial-first",
              "a".repeat(64));
      fixture.backend.execute(model, admission, List.of(command), 30_000, operation);
      assertThat(
              fixture
                  .backend
                  .execute(model, admission, List.of(command), 30_000, operation)
                  .replayed())
          .isTrue();
      assertThat(fixture.value(model, command.recordId(), "serial")).isEqualTo("PO-0007");
      assertThat(
              UUID.fromString((String) fixture.value(model, command.recordId(), "uuid")).version())
          .isEqualTo(4);
      long snow = Long.parseLong((String) fixture.value(model, command.recordId(), "snow"));
      assertThat(snow).isPositive();

      assertThatThrownBy(() -> fixture.create(model, Map.of("serial", "client-value")))
          .isInstanceOf(DnaRuntimeException.class);
      assertThatThrownBy(
              () -> fixture.update(model, command.recordId(), 0, Map.of("serial", "replacement")))
          .isInstanceOf(DnaRuntimeException.class);

      // A later duplicate primary key rolls back the earlier insert and its counter advance.
      var rolledBack = fixture.create(model, Map.of());
      var duplicate =
          fixture.compiler.mutation(
              model,
              fixture.access(model),
              new RecordCreateMutation("duplicate", Map.of()),
              Instant.now(),
              command.recordId());
      assertThatThrownBy(() -> fixture.save(model, rolledBack, duplicate))
          .isInstanceOf(DnaRuntimeException.class);
      try (var workers = Executors.newFixedThreadPool(4)) {
        Callable<String> create =
            () -> {
              var insertion = fixture.create(model, Map.of());
              fixture.save(model, insertion);
              return (String) fixture.value(model, insertion.recordId(), "serial");
            };
        var results = workers.invokeAll(List.of(create, create, create, create));
        var numbers = new java.util.ArrayList<String>();
        for (var result : results) {
          numbers.add(result.get());
        }
        assertThat(numbers).containsExactlyInAnyOrder("PO-0008", "PO-0009", "PO-0010", "PO-0011");
      }
      assertThat(fixture.count(model)).isEqualTo(5);
    }
  }

  private static LogicalFieldDefinition field(String code, SerialNumberRule rule) {
    return new LogicalFieldDefinition(
        code, code, code, LogicalFieldType.STRING, true, 120, null, null, null, rule);
  }
}
