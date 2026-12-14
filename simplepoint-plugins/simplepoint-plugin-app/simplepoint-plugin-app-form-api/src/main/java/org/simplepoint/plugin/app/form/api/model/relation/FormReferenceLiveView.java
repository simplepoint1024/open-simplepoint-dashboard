package org.simplepoint.plugin.app.form.api.model.relation;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Map;
import java.util.UUID;
import org.simplepoint.plugin.app.form.api.model.FormRecordReferenceLabel;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;

/** Current authorized canonical values; not a write confirmation or an immutable snapshot. */
public record FormReferenceLiveView(
    String targetRecordId,
    Long targetVersion,
    Map<String, FormValue> values,
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
        Map<String, FormRecordReferenceLabel> valueLabels) {
  /** Preserves existing 3-argument construction without response-only identity labels. */
  public FormReferenceLiveView(
      String targetRecordId, Long targetVersion, Map<String, FormValue> values) {
    this(targetRecordId, targetVersion, values, Map.of());
  }

  /** Missing fields stay missing, so revoked grants cannot be replaced by stale display values. */
  public FormReferenceLiveView {
    values = values == null ? Map.of() : Map.copyOf(values);
    valueLabels = valueLabels == null ? Map.of() : Map.copyOf(valueLabels);
    if (values.size() > 32
        || valueLabels.size() > 32
        || targetVersion != null && targetVersion < 0
        || targetRecordId == null
            && (targetVersion != null
                || values.values().stream().anyMatch(value -> value.kind() != FormValueKind.NULL)
                || !valueLabels.isEmpty())
        || targetRecordId != null
            && (!UUID.fromString(targetRecordId).toString().equals(targetRecordId)
                || targetVersion == null && (!values.isEmpty() || !valueLabels.isEmpty()))) {
      throw new IllegalArgumentException("Invalid live reference projection");
    }
    values.keySet().forEach(FormRelationIdentity::require);
    valueLabels.keySet().forEach(FormRelationIdentity::require);
  }
}
