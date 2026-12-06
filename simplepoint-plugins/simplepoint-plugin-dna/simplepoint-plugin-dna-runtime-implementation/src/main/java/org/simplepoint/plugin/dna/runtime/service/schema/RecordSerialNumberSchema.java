package org.simplepoint.plugin.dna.runtime.service.schema;

import java.util.List;
import org.simplepoint.plugin.dna.runtime.api.DnaRuntimeApiVersion;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeErrorCode;
import org.simplepoint.plugin.dna.runtime.api.error.DnaRuntimeException;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldDefinition;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldType;
import org.simplepoint.plugin.dna.runtime.api.schema.PhysicalSchemaDefinition;

/** Namespace-local counters in the same database as generated business numbers. */
final class RecordSerialNumberSchema {
  static final String TABLE = "simpoint_dna_record_serial_counters_v1";

  private RecordSerialNumberSchema() {}

  static PhysicalSchemaDefinition definition() {
    return new PhysicalSchemaDefinition(DnaRuntimeApiVersion.CURRENT,
        List.of(new LogicalFieldDefinition("last_value", "last_value", "Last allocated value",
            LogicalFieldType.INT64, false, null, null, null, null)), List.of());
  }

  static void validateEvolution(PhysicalSchemaDefinition current, PhysicalSchemaDefinition target) {
    var targetFields = target.fields().stream().collect(java.util.stream.Collectors.toMap(
        LogicalFieldDefinition::fieldId, java.util.function.Function.identity()));
    for (var field : current.fields()) {
      var replacement = targetFields.get(field.fieldId());
      if (!java.util.Objects.equals(field.serialNumber(), replacement == null ? null : replacement.serialNumber())) {
        throw new DnaRuntimeException(DnaRuntimeErrorCode.SCHEMA_INVALID,
            "A published serial number rule and its field identity must be retained");
      }
    }
  }
}
