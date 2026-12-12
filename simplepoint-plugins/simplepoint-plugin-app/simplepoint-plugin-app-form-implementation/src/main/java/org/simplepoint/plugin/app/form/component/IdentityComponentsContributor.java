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
 * Declarative identity picker contracts for {@code field.user} and {@code field.role}.
 *
 * <p>All optional properties retain backward compatibility with existing forms whose property maps
 * are empty.
 */
public final class IdentityComponentsContributor implements FormComponentContributor {

  public static final String USER_TYPE = "field.user";
  public static final String ROLE_TYPE = "field.role";
  public static final String DIR_TENANT = "tenant";
  public static final String DIR_ACCOUNTS = "accounts";
  public static final String DIR_ROLE_IDS = "tenant-ids";
  public static final String DIR_ROLE_AUTHORITIES = "tenant-authorities";

  @Override
  public Collection<FormComponentDescriptor> descriptors() {
    return List.of(
        new FormComponentDescriptor(
            USER_TYPE,
            ApplicationFormApiVersion.RENDERER_V1,
            false,
            true,
            Set.of(FormFieldType.STRING),
            Map.of("directory", optionalString("directory", DIR_TENANT)),
            Set.of(),
            Set.of()),
        new FormComponentDescriptor(
            ROLE_TYPE,
            ApplicationFormApiVersion.RENDERER_V1,
            false,
            true,
            Set.of(FormFieldType.STRING, FormFieldType.JSON),
            Map.of(
                "multiple", optionalBoolean("multiple", false),
                "directory", optionalString("directory", DIR_ROLE_AUTHORITIES),
                "excludeAdminRoles", optionalBoolean("excludeAdminRoles", true),
                "maxCount", optionalInteger("maxCount", 20)),
            Set.of(),
            Set.of()));
  }

  @Override
  public void validate(final FormComponentDefinition node) {
    if (USER_TYPE.equals(node.componentType())) {
      String dir = userDirectory(node);
      if (!Set.of(DIR_TENANT, DIR_ACCOUNTS).contains(dir)) {
        fail("Unsupported user selector directory: " + dir);
      }
      return;
    }
    if (ROLE_TYPE.equals(node.componentType())) {
      String dir = roleDirectory(node);
      if (!Set.of(DIR_ROLE_IDS, DIR_ROLE_AUTHORITIES).contains(dir)) {
        fail("Unsupported role selector directory: " + dir);
      }
      int maxCount = roleMaxCount(node);
      if (maxCount < 1 || maxCount > 50) {
        fail("Role selector maxCount must be between 1 and 50");
      }
    }
  }

  /** Returns the configured user directory mode ({@code tenant} or {@code accounts}). */
  public static String userDirectory(final FormComponentDefinition node) {
    String raw = stringValue(node, "directory");
    return raw == null || raw.isBlank() ? DIR_TENANT : raw.trim();
  }

  /** Returns true when a {@code field.role} component is configured for multi-role selection. */
  public static boolean roleMultiple(final FormComponentDefinition node) {
    return boolValue(node, "multiple", false);
  }

  /** Returns the configured role directory mode ({@code tenant-ids} or {@code tenant-authorities}). */
  public static String roleDirectory(final FormComponentDefinition node) {
    String raw = stringValue(node, "directory");
    return raw == null || raw.isBlank() ? DIR_ROLE_AUTHORITIES : raw.trim();
  }

  /** Returns true when a {@code field.role} component excludes protected admin roles. */
  public static boolean roleExcludeAdmin(final FormComponentDefinition node) {
    return boolValue(node, "excludeAdminRoles", true);
  }

  /** Returns the configured max selected role count (default 20, bounded 1..50). */
  public static int roleMaxCount(final FormComponentDefinition node) {
    String raw = stringValue(node, "maxCount");
    if (raw == null || raw.isBlank()) {
      return 20;
    }
    try {
      return Integer.parseInt(raw.trim());
    } catch (NumberFormatException error) {
      throw invalid("Role selector maxCount must be an integer");
    }
  }

  private static String stringValue(final FormComponentDefinition node, final String key) {
    var prop = node.properties() == null ? null : node.properties().get(key);
    return prop == null || prop.kind() == FormValueKind.NULL ? null : prop.value();
  }

  private static boolean boolValue(
      final FormComponentDefinition node, final String key, final boolean fallback) {
    String raw = stringValue(node, key);
    if (raw == null || raw.isBlank()) {
      return fallback;
    }
    if ("true".equalsIgnoreCase(raw.trim())) {
      return true;
    }
    if ("false".equalsIgnoreCase(raw.trim())) {
      return false;
    }
    throw invalid("Boolean component property has invalid value: " + key);
  }

  private static FormComponentPropertyDescriptor optionalString(
      final String name, final String defaultValue) {
    return new FormComponentPropertyDescriptor(
        name, Set.of(FormValueKind.STRING), false, new FormValue(FormValueKind.STRING, defaultValue));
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

  private static void fail(final String message) {
    throw invalid(message);
  }

  private static ApplicationFormException invalid(final String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.DOCUMENT_INVALID, message);
  }
}
