package org.simplepoint.plugin.settings.api.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.io.Serializable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.constants.PublicButtonKeys;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.springframework.core.annotation.Order;

/**
 * Pure transportable DTO contracts for system settings administration, batch updates, and
 * cross-module authentication security policy reads.
 */
public final class SystemSettingModels {

  /** Mask value returned in management views for non-empty sensitive settings. */
  public static final String SENSITIVE_MASK = "******";

  private SystemSettingModels() {}

  /** Single selectable option for ENUM-typed system settings. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record SystemSettingOption(String label, String value) implements Serializable {}

  /** Management view of a system setting with sensitive value masking applied. */
  @Schema(title = "i18n:systemSettings.title")
  @ButtonDeclarations({
    @ButtonDeclaration(
        title = PublicButtonKeys.ADD_TITLE,
        key = PublicButtonKeys.ADD_KEY,
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = 1,
        authority = "system.settings.manage"),
    @ButtonDeclaration(
        title = PublicButtonKeys.EDIT_TITLE,
        key = PublicButtonKeys.EDIT_KEY,
        color = "orange",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "system.settings.manage"),
    @ButtonDeclaration(
        title = "i18n:systemSettings.action.reset",
        key = "reset",
        icon = "ReloadOutlined",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "system.settings.manage"),
    @ButtonDeclaration(
        title = PublicButtonKeys.DELETE_TITLE,
        key = PublicButtonKeys.DELETE_KEY,
        color = "danger",
        icon = Icons.MINUS_CIRCLE,
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        danger = true,
        authority = "system.settings.manage")
  })
  @TableQuery(
      value = {
        @QueryField("settingKey"),
        @QueryField("category"),
        @QueryField("name"),
        @QueryField("description"),
        @QueryField("valueType"),
        @QueryField("value"),
        @QueryField("sensitive"),
        @QueryField("builtIn"),
        @QueryField("publicReadable"),
        @QueryField("sortOrder"),
        @QueryField("updatedAt"),
        @QueryField("updatedBy")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  public record SystemSettingView(
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY) String id,
      @Order(0)
          @Schema(
              title = "i18n:systemSettings.field.key",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String settingKey,
      @Order(2)
          @Schema(
              title = "i18n:systemSettings.field.category",
              allowableValues = {"AUTH", "SECURITY", "GENERAL", "NOTIFICATION", "MOBILE"},
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String category,
      @Order(1)
          @Schema(
              title = "i18n:systemSettings.field.name",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Order(8)
          @Schema(
              title = "i18n:systemSettings.field.description",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String description,
      @Order(3)
          @Schema(
              title = "i18n:systemSettings.field.valueType",
              allowableValues = {
                "BOOLEAN", "STRING", "INTEGER", "DECIMAL", "ENUM", "JSON", "SECRET"
              },
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String valueType,
      @Order(4)
          @Schema(
              title = "i18n:systemSettings.field.value",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String value,
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY) boolean hasValue,
      @Order(9)
          @Schema(
              title = "i18n:systemSettings.field.defaultValue",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String defaultValue,
      @Order(10)
          @Schema(
              title = "i18n:systemSettings.field.optionsJson",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          String optionsJson,
      @Order(11)
          @Schema(
              title = "i18n:systemSettings.field.sensitive",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          boolean sensitive,
      @Order(5)
          @Schema(
              title = "i18n:systemSettings.field.source",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean builtIn,
      @Order(6)
          @Schema(
              title = "i18n:systemSettings.field.publicReadable",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean publicReadable,
      @Order(12)
          @Schema(
              title = "i18n:systemSettings.field.sortOrder",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "false")))
          int sortOrder,
      @Order(7)
          @Schema(
              title = "i18n:systemSettings.field.updatedAt",
              format = "date-time",
              accessMode = Schema.AccessMode.READ_ONLY,
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant updatedAt,
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY) String updatedBy,
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY) String updatedByName,
      @Schema(hidden = true, accessMode = Schema.AccessMode.READ_ONLY) Long version)
      implements Serializable {}

  /** Request payload to create a new custom system setting. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record SystemSettingCreateRequest(
      String settingKey,
      String category,
      String name,
      String description,
      String valueType,
      String value,
      String defaultValue,
      String optionsJson,
      Boolean sensitive,
      Boolean publicReadable,
      Integer sortOrder)
      implements Serializable {}

  /** Request payload to update an existing system setting's metadata or value. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record SystemSettingUpdateRequest(
      String name,
      String description,
      String category,
      String value,
      String optionsJson,
      Boolean publicReadable,
      Integer sortOrder)
      implements Serializable {}

  /** Single key-value entry inside a batch update request. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record SystemSettingBatchUpdateItem(String settingKey, String value)
      implements Serializable {}

  /** Request payload to update multiple system setting values atomically. */
  @JsonIgnoreProperties(ignoreUnknown = true)
  public record SystemSettingBatchUpdateRequest(List<SystemSettingBatchUpdateItem> items)
      implements Serializable {
    /** Defensively copies the item list while preserving null items for explicit validation. */
    public SystemSettingBatchUpdateRequest {
      items =
          items == null
              ? List.of()
              : Collections.unmodifiableList(new ArrayList<>(items));
    }
  }

  /** Resolved setting value view for trusted cross-module contract lookups. */
  public record SystemSettingValueView(
      String settingKey,
      String valueType,
      String value,
      String defaultValue,
      boolean found)
      implements Serializable {}

  /** Effective authentication registration and 2FA enforcement policy flags. */
  public record AuthSecurityPolicyView(
      boolean requireEmailVerificationOnRegister,
      boolean requirePhoneVerificationOnRegister,
      boolean enforceTwoFactor)
      implements Serializable {}
}
