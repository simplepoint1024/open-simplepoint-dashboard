package org.simplepoint.plugin.app.form.component;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.simplepoint.plugin.app.form.api.ApplicationFormApiVersion;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormComponentDescriptor;
import org.simplepoint.plugin.app.form.api.model.FormComponentPropertyDescriptor;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.api.service.FormComponentContributor;

/**
 * Standard APP form component {@code field.location@1} storing structured geolocation evidence
 * ({@code latitude}, {@code longitude}, {@code accuracyMeters}, {@code coordinateSystem},
 * {@code address}, {@code poiName}, {@code source}, {@code isMockDetected}) as JSON.
 */
public final class LocationComponentContributor implements FormComponentContributor {

  public static final String LOCATION_TYPE = "field.location";
  public static final int DEFAULT_MAX_ADJUST_RADIUS_METERS = 0;
  public static final int DEFAULT_REQUIRE_ACCURACY_METERS = 100;
  public static final int MIN_ACCURACY_METERS = 10;
  public static final int MAX_ACCURACY_METERS = 500;
  public static final int MAX_ADJUST_RADIUS_METERS = 500;
  private static final Set<String> VALID_COORDINATE_SYSTEMS = Set.of("GCJ02", "WGS84");
  private static final Set<String> VALID_SOURCES = Set.of("GPS", "NETWORK", "FUSED", "MANUAL");

  @Override
  public Collection<FormComponentDescriptor> descriptors() {
    return List.of(
        new FormComponentDescriptor(
            LOCATION_TYPE,
            ApplicationFormApiVersion.RENDERER_V1,
            false,
            true,
            Set.of(FormFieldType.JSON),
            Map.of(
                "allowManualAdjust", optionalBoolean("allowManualAdjust", false),
                "maxAdjustRadiusMeters",
                    optionalInteger("maxAdjustRadiusMeters", DEFAULT_MAX_ADJUST_RADIUS_METERS),
                "requireAccuracyMeters",
                    optionalInteger("requireAccuracyMeters", DEFAULT_REQUIRE_ACCURACY_METERS),
                "rejectMockLocation", optionalBoolean("rejectMockLocation", true)),
            Set.of(),
            Set.of()));
  }

  @Override
  public void validate(final FormComponentDefinition node) {
    if (!LOCATION_TYPE.equals(node.componentType())) {
      return;
    }
    boolean allowManual = allowManualAdjust(node);
    int maxAdjust = maxAdjustRadiusMeters(node);
    if (maxAdjust < 0 || maxAdjust > MAX_ADJUST_RADIUS_METERS) {
      throw invalid("Location maxAdjustRadiusMeters must be between 0 and 500");
    }
    if (!allowManual && maxAdjust > 0) {
      throw invalid("Location maxAdjustRadiusMeters requires allowManualAdjust=true");
    }
    int requireAccuracy = requireAccuracyMeters(node);
    if (requireAccuracy < MIN_ACCURACY_METERS || requireAccuracy > MAX_ACCURACY_METERS) {
      throw invalid("Location requireAccuracyMeters must be between 10 and 500");
    }
    rejectMockLocation(node);
  }

  /**
   * Validates a submitted geolocation JSON payload against component bounds and anti-mock policy.
   */
  public static void validatePayload(
      final JsonNode payload, final FormComponentDefinition node) {
    if (payload == null || payload.isNull()) {
      return;
    }
    if (!payload.isObject()) {
      throw invalid("Location value must be a JSON object");
    }
    JsonNode latNode = payload.get("latitude");
    JsonNode lngNode = payload.get("longitude");
    if (latNode == null || !latNode.isNumber() || lngNode == null || !lngNode.isNumber()) {
      throw invalid("Location payload requires numeric latitude and longitude");
    }
    double lat = latNode.asDouble();
    double lng = lngNode.asDouble();
    if (!Double.isFinite(lat) || lat < -90.0 || lat > 90.0) {
      throw invalid("Location latitude must be within [-90, 90]");
    }
    if (!Double.isFinite(lng) || lng < -180.0 || lng > 180.0) {
      throw invalid("Location longitude must be within [-180, 180]");
    }
    String crs = payload.path("coordinateSystem").asText("").trim().toUpperCase();
    if (!VALID_COORDINATE_SYSTEMS.contains(crs)) {
      throw invalid("Location coordinateSystem must be GCJ02 or WGS84");
    }
    JsonNode accuracyNode = payload.get("accuracyMeters");
    if (accuracyNode == null || !accuracyNode.isNumber() || accuracyNode.asDouble() <= 0.0) {
      throw invalid("Location accuracyMeters must be a positive number");
    }
    int maxAccuracy = node == null ? DEFAULT_REQUIRE_ACCURACY_METERS : requireAccuracyMeters(node);
    if (accuracyNode.asDouble() > maxAccuracy) {
      throw invalid("Location accuracy exceeds required threshold of " + maxAccuracy + "m");
    }
    String source = payload.path("source").asText("FUSED").trim().toUpperCase();
    if (!VALID_SOURCES.contains(source)) {
      throw invalid("Unsupported location source: " + source);
    }
    boolean allowManual = node != null && allowManualAdjust(node);
    if ("MANUAL".equals(source) && !allowManual) {
      throw invalid("Manual location adjustment is disabled for this field");
    }
    boolean rejectMock = node == null || rejectMockLocation(node);
    if (rejectMock && payload.path("isMockDetected").asBoolean(false)) {
      throw invalid("Simulated or mock location is rejected");
    }
  }

  /** Returns whether manual pin adjustment is enabled on this location component. */
  public static boolean allowManualAdjust(final FormComponentDefinition node) {
    return booleanProperty(node, "allowManualAdjust", false);
  }

  /** Returns the configured maximum manual adjustment radius in meters. */
  public static int maxAdjustRadiusMeters(final FormComponentDefinition node) {
    return intProperty(node, "maxAdjustRadiusMeters", DEFAULT_MAX_ADJUST_RADIUS_METERS);
  }

  /** Returns the required maximum accuracy threshold in meters. */
  public static int requireAccuracyMeters(final FormComponentDefinition node) {
    return intProperty(node, "requireAccuracyMeters", DEFAULT_REQUIRE_ACCURACY_METERS);
  }

  /** Returns whether mock or simulated GPS signals must be rejected. */
  public static boolean rejectMockLocation(final FormComponentDefinition node) {
    return booleanProperty(node, "rejectMockLocation", true);
  }

  private static boolean booleanProperty(
      final FormComponentDefinition node, final String key, final boolean fallback) {
    String raw = rawProperty(node, key);
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    if ("true".equalsIgnoreCase(raw.trim())) {
      return true;
    }
    if ("false".equalsIgnoreCase(raw.trim())) {
      return false;
    }
    throw invalid("Invalid boolean value for " + key);
  }

  private static int intProperty(
      final FormComponentDefinition node, final String key, final int fallback) {
    String raw = rawProperty(node, key);
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    try {
      return Integer.parseInt(raw.trim());
    } catch (NumberFormatException error) {
      throw invalid("Invalid integer value for " + key);
    }
  }

  private static String rawProperty(final FormComponentDefinition node, final String key) {
    var prop = node.properties() == null ? null : node.properties().get(key);
    return prop == null || prop.kind() == FormValueKind.NULL ? null : prop.value();
  }

  private static FormComponentPropertyDescriptor optionalBoolean(
      final String name, final boolean defaultValue) {
    return new FormComponentPropertyDescriptor(
        name,
        Set.of(FormValueKind.BOOLEAN),
        false,
        new FormValue(FormValueKind.BOOLEAN, Boolean.toString(defaultValue)));
  }

  private static FormComponentPropertyDescriptor optionalInteger(
      final String name, final int defaultValue) {
    return new FormComponentPropertyDescriptor(
        name,
        Set.of(FormValueKind.INTEGER),
        false,
        new FormValue(FormValueKind.INTEGER, Integer.toString(defaultValue)));
  }

  private static ApplicationFormException invalid(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.DOCUMENT_INVALID, message);
  }
}
