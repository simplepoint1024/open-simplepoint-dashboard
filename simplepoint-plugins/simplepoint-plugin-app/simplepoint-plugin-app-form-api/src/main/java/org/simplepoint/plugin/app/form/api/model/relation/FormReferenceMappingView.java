package org.simplepoint.plugin.app.form.api.model.relation;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.Map;
import java.util.Objects;
import org.simplepoint.plugin.app.form.api.model.FormRecordReferenceLabel;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;

/** Canonical values by stable destination field ID, separated from editable suggestions. */
public record FormReferenceMappingView(
    FormReferenceMappingObservation observation,
    Map<String, FormValue> snapshots,
    Map<String, FormValue> defaults,
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
        Map<String, FormRecordReferenceLabel> valueLabels) {
  /** Preserves existing 3-argument construction without response-only identity labels. */
  public FormReferenceMappingView(
      FormReferenceMappingObservation observation,
      Map<String, FormValue> snapshots,
      Map<String, FormValue> defaults) {
    this(observation, snapshots, defaults, Map.of());
  }

  /** Preserves numeric precision and Unicode without exposing physical column names. */
  public FormReferenceMappingView {
    Objects.requireNonNull(observation, "observation");
    snapshots = snapshots == null ? Map.of() : Map.copyOf(snapshots);
    defaults = defaults == null ? Map.of() : Map.copyOf(defaults);
    valueLabels = valueLabels == null ? Map.of() : Map.copyOf(valueLabels);
    if (snapshots.size() + defaults.size() > 32
        || valueLabels.size() > 32
        || snapshots.keySet().stream().anyMatch(defaults::containsKey)
        || observation.targetRecordId() == null
            && (java.util.stream.Stream.concat(
                    snapshots.values().stream(), defaults.values().stream())
                .anyMatch(value -> value.kind() != FormValueKind.NULL)
                || !valueLabels.isEmpty())) {
      throw new IllegalArgumentException("Invalid reference mapping output");
    }
    snapshots.keySet().forEach(FormRelationIdentity::require);
    defaults.keySet().forEach(FormRelationIdentity::require);
    valueLabels.keySet().forEach(FormRelationIdentity::require);
  }
}
