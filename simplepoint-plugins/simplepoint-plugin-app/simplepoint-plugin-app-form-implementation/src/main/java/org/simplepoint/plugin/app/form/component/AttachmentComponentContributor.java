package org.simplepoint.plugin.app.form.component;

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
 * Standard APP form component {@code field.attachment@1} with optional mobile anti-recapture
 * camera enforcement ({@code captureOnly}) and watermark policy ({@code watermarkPolicy}).
 * Legacy snapshots without these optional properties retain full backward compatibility.
 */
public final class AttachmentComponentContributor implements FormComponentContributor {

  public static final String ATTACHMENT_TYPE = "field.attachment";
  public static final String DEFAULT_WATERMARK_POLICY = "NONE";
  private static final Set<String> VALID_WATERMARK_POLICIES =
      Set.of("NONE", "TIME_LOCATION", "TIME_USER_LOCATION");

  @Override
  public Collection<FormComponentDescriptor> descriptors() {
    return List.of(
        new FormComponentDescriptor(
            ATTACHMENT_TYPE,
            ApplicationFormApiVersion.RENDERER_V1,
            false,
            true,
            Set.of(FormFieldType.JSON),
            Map.of(
                "captureOnly",
                    new FormComponentPropertyDescriptor(
                        "captureOnly",
                        Set.of(FormValueKind.BOOLEAN),
                        false,
                        new FormValue(FormValueKind.BOOLEAN, "false")),
                "watermarkPolicy",
                    new FormComponentPropertyDescriptor(
                        "watermarkPolicy",
                        Set.of(FormValueKind.STRING),
                        false,
                        new FormValue(FormValueKind.STRING, DEFAULT_WATERMARK_POLICY))),
            Set.of(),
            Set.of()));
  }

  @Override
  public void validate(final FormComponentDefinition node) {
    if (!ATTACHMENT_TYPE.equals(node.componentType())) {
      return;
    }
    captureOnly(node);
    watermarkPolicy(node);
  }

  /** Returns whether uploads must come from live camera capture rather than album pickers. */
  public static boolean captureOnly(final FormComponentDefinition node) {
    String raw = rawProperty(node, "captureOnly");
    if (raw == null || raw.isBlank()) {
      return false;
    }
    if ("true".equalsIgnoreCase(raw.trim())) {
      return true;
    }
    if ("false".equalsIgnoreCase(raw.trim())) {
      return false;
    }
    throw invalid("Invalid boolean value for captureOnly");
  }

  /** Returns the declared watermark policy for captured field-service / attendance photos. */
  public static String watermarkPolicy(final FormComponentDefinition node) {
    String raw = rawProperty(node, "watermarkPolicy");
    if (raw == null || raw.isBlank()) {
      return DEFAULT_WATERMARK_POLICY;
    }
    String normalized = raw.trim().toUpperCase();
    if (!VALID_WATERMARK_POLICIES.contains(normalized)) {
      throw invalid("Unsupported watermarkPolicy: " + normalized);
    }
    return normalized;
  }

  private static String rawProperty(final FormComponentDefinition node, final String key) {
    var prop = node.properties() == null ? null : node.properties().get(key);
    return prop == null || prop.kind() == FormValueKind.NULL ? null : prop.value();
  }

  private static ApplicationFormException invalid(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.DOCUMENT_INVALID, message);
  }
}
