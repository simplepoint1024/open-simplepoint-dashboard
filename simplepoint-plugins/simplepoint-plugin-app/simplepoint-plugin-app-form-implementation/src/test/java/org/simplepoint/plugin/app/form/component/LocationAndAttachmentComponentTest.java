package org.simplepoint.plugin.app.form.component;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.FormComponentDefinition;
import org.simplepoint.plugin.app.form.api.model.FormValue;
import org.simplepoint.plugin.app.form.api.model.FormValueKind;
import org.simplepoint.plugin.app.form.service.DefaultFormComponentRegistry;

/** Verifies field.location@1 and field.attachment@1 contracts, defaults, and anti-mock checks. */
class LocationAndAttachmentComponentTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  @Test
  void defaultRegistryExposesLocationAndExtendedAttachmentDescriptors() {
    var registry = new DefaultFormComponentRegistry();
    var location = registry.find("field.location", "1").orElseThrow();
    assertThat(location.propertySchema().keySet())
        .containsExactlyInAnyOrder(
            "allowManualAdjust",
            "maxAdjustRadiusMeters",
            "requireAccuracyMeters",
            "rejectMockLocation");

    var attachment = registry.find("field.attachment", "1").orElseThrow();
    assertThat(attachment.propertySchema().keySet())
        .containsExactlyInAnyOrder("captureOnly", "watermarkPolicy");
  }

  @Test
  void locationContributorRejectsInvalidBoundsAndMockPayloads() throws Exception {
    var contributor = new LocationComponentContributor();
    var invalidRadius =
        component(
            "field.location",
            Map.of(
                "allowManualAdjust", new FormValue(FormValueKind.BOOLEAN, "false"),
                "maxAdjustRadiusMeters", new FormValue(FormValueKind.INTEGER, "100")));
    assertThatThrownBy(() -> contributor.validate(invalidRadius))
        .isInstanceOf(ApplicationFormException.class);

    var strictNode =
        component(
            "field.location",
            Map.of(
                "requireAccuracyMeters", new FormValue(FormValueKind.INTEGER, "50"),
                "rejectMockLocation", new FormValue(FormValueKind.BOOLEAN, "true")));
    contributor.validate(strictNode);

    var validPayload =
        JSON.readTree(
            """
            {
              "latitude": 39.908722,
              "longitude": 116.397499,
              "accuracyMeters": 15.0,
              "coordinateSystem": "GCJ02",
              "source": "FUSED",
              "isMockDetected": false
            }
            """);
    LocationComponentContributor.validatePayload(validPayload, strictNode);

    var mockPayload =
        JSON.readTree(
            """
            {
              "latitude": 39.908722,
              "longitude": 116.397499,
              "accuracyMeters": 10.0,
              "coordinateSystem": "WGS84",
              "source": "GPS",
              "isMockDetected": true
            }
            """);
    assertThatThrownBy(() -> LocationComponentContributor.validatePayload(mockPayload, strictNode))
        .isInstanceOf(ApplicationFormException.class)
        .hasMessageContaining("mock");

    var coarsePayload =
        JSON.readTree(
            """
            {
              "latitude": 39.908722,
              "longitude": 116.397499,
              "accuracyMeters": 120.0,
              "coordinateSystem": "GCJ02",
              "source": "NETWORK",
              "isMockDetected": false
            }
            """);
    assertThatThrownBy(
            () -> LocationComponentContributor.validatePayload(coarsePayload, strictNode))
        .isInstanceOf(ApplicationFormException.class)
        .hasMessageContaining("accuracy");
  }

  @Test
  void attachmentContributorPreservesLegacyEmptyPropertiesAndValidatesWatermarkPolicy() {
    var contributor = new AttachmentComponentContributor();
    var legacyNode = component("field.attachment", Map.of());
    contributor.validate(legacyNode);
    assertThat(AttachmentComponentContributor.captureOnly(legacyNode)).isFalse();
    assertThat(AttachmentComponentContributor.watermarkPolicy(legacyNode)).isEqualTo("NONE");

    var captureNode =
        component(
            "field.attachment",
            Map.of(
                "captureOnly", new FormValue(FormValueKind.BOOLEAN, "true"),
                "watermarkPolicy", new FormValue(FormValueKind.STRING, "TIME_USER_LOCATION")));
    contributor.validate(captureNode);
    assertThat(AttachmentComponentContributor.captureOnly(captureNode)).isTrue();
    assertThat(AttachmentComponentContributor.watermarkPolicy(captureNode))
        .isEqualTo("TIME_USER_LOCATION");

    var badPolicy =
        component(
            "field.attachment",
            Map.of("watermarkPolicy", new FormValue(FormValueKind.STRING, "INVALID_POLICY")));
    assertThatThrownBy(() -> contributor.validate(badPolicy))
        .isInstanceOf(ApplicationFormException.class);
  }

  private static FormComponentDefinition component(
      final String type, final Map<String, FormValue> props) {
    return new FormComponentDefinition(
        "comp-1", type, "1", "f-1", 24, "Field", null, null, null, false, props, List.of());
  }
}
