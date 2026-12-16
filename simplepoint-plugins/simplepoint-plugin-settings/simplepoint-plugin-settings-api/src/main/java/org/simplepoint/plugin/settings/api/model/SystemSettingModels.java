package org.simplepoint.plugin.settings.api.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.io.Serializable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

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
  public record SystemSettingView(
      String id,
      String settingKey,
      String category,
      String name,
      String description,
      String valueType,
      String value,
      boolean hasValue,
      String defaultValue,
      String optionsJson,
      boolean sensitive,
      boolean builtIn,
      boolean publicReadable,
      int sortOrder,
      Instant updatedAt,
      String updatedBy,
      String updatedByName,
      Long version)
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
