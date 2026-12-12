package org.simplepoint.plugin.dna.runtime.service.schema;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.numbering.SerialNumberRule;
import org.simplepoint.plugin.dna.runtime.api.DnaRuntimeApiVersion;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldDefinition;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldType;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalSchemaDefinition;

class RecordSerialNumberSchemaTest {
  private static PhysicalSchemaDefinition schema(String expression, int start) {
    var rule =
        new SerialNumberRule(
            1,
            SerialNumberRule.Mode.CUSTOM,
            expression,
            SerialNumberRule.Reset.NEVER,
            "UTC",
            start);
    return new PhysicalSchemaDefinition(
        DnaRuntimeApiVersion.CURRENT,
        List.of(
            new LogicalFieldDefinition(
                "number",
                "number",
                "Number",
                LogicalFieldType.STRING,
                true,
                120,
                null,
                null,
                null,
                rule)),
        List.of());
  }

  @Test
  void blocksDelayedCollisionsChangesToStartingValueAndFieldRemoval() {
    var old = schema("2{seq:1}", 1);
    var empty = new PhysicalSchemaDefinition(DnaRuntimeApiVersion.CURRENT, List.of(), List.of());
    RecordSerialNumberSchema.validateEvolution(empty, old);
    RecordSerialNumberSchema.validateEvolution(old, schema("2{seq:1}", 1));
    for (var candidate : List.of(schema("{seq:1}", 1), schema("2{seq:1}", 2), empty)) {
      assertThatThrownBy(() -> RecordSerialNumberSchema.validateEvolution(old, candidate))
          .isInstanceOf(DnaRuntimeException.class);
    }
  }

  @Test
  void modelColumnFlagMatchesInfrastructureTableDefinitions() {
    for (var table : RuntimeInfrastructureTable.values()) {
      boolean declaresModelId =
          table.definition().fields().stream().anyMatch(field -> "model_id".equals(field.code()));
      assertThat(table.hasModelColumn())
          .as("RuntimeInfrastructureTable.%s hasModelColumn()", table.name())
          .isEqualTo(declaresModelId);
    }
    assertThat(RuntimeInfrastructureTable.SERIAL_COUNTERS.hasModelColumn()).isFalse();
  }
}
