package org.simplepoint.plugin.settings.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * Persistent global system configuration entry owned by the {@code settings} module.
 */
@Entity
@Table(
    name = "simpoint_system_settings",
    uniqueConstraints = {
      @UniqueConstraint(
          name = "uk_system_settings_key",
          columnNames = {"setting_key"})
    },
    indexes = {
      @Index(
          name = "idx_system_settings_category_sort",
          columnList = "category, sort_order, setting_key"),
      @Index(
          name = "idx_system_settings_public",
          columnList = "public_readable, deleted_at")
    })
public class SystemSettingEntity {

  @Id
  @Column(name = "id", length = 64, nullable = false)
  private String id;

  @Column(name = "setting_key", length = 128, nullable = false)
  private String settingKey;

  @Column(name = "category", length = 32, nullable = false)
  private String category;

  @Column(name = "name", length = 160, nullable = false)
  private String name;

  @Column(name = "description", length = 500)
  private String description;

  @Column(name = "value_type", length = 24, nullable = false)
  private String valueType;

  @Column(name = "setting_value", columnDefinition = "text")
  private String settingValue;

  @Column(name = "default_value", columnDefinition = "text")
  private String defaultValue;

  @Column(name = "options_json", columnDefinition = "text")
  private String optionsJson;

  @Column(name = "sensitive", nullable = false)
  private boolean sensitive = false;

  @Column(name = "built_in", nullable = false)
  private boolean builtIn = false;

  @Column(name = "public_readable", nullable = false)
  private boolean publicReadable = false;

  @Column(name = "sort_order", nullable = false)
  private int sortOrder = 100;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  @Column(name = "created_by", length = 128)
  private String createdBy;

  @Column(name = "updated_by", length = 128)
  private String updatedBy;

  @Column(name = "updated_by_name", length = 128)
  private String updatedByName;

  @Version
  @Column(name = "version")
  private Long version;

  public String getId() {
    return id;
  }

  public void setId(final String id) {
    this.id = id;
  }

  public String getSettingKey() {
    return settingKey;
  }

  public void setSettingKey(final String settingKey) {
    this.settingKey = settingKey;
  }

  public String getCategory() {
    return category;
  }

  public void setCategory(final String category) {
    this.category = category;
  }

  public String getName() {
    return name;
  }

  public void setName(final String name) {
    this.name = name;
  }

  public String getDescription() {
    return description;
  }

  public void setDescription(final String description) {
    this.description = description;
  }

  public String getValueType() {
    return valueType;
  }

  public void setValueType(final String valueType) {
    this.valueType = valueType;
  }

  public String getSettingValue() {
    return settingValue;
  }

  public void setSettingValue(final String settingValue) {
    this.settingValue = settingValue;
  }

  public String getDefaultValue() {
    return defaultValue;
  }

  public void setDefaultValue(final String defaultValue) {
    this.defaultValue = defaultValue;
  }

  public String getOptionsJson() {
    return optionsJson;
  }

  public void setOptionsJson(final String optionsJson) {
    this.optionsJson = optionsJson;
  }

  public boolean isSensitive() {
    return sensitive;
  }

  public void setSensitive(final boolean sensitive) {
    this.sensitive = sensitive;
  }

  public boolean isBuiltIn() {
    return builtIn;
  }

  public void setBuiltIn(final boolean builtIn) {
    this.builtIn = builtIn;
  }

  public boolean isPublicReadable() {
    return publicReadable;
  }

  public void setPublicReadable(final boolean publicReadable) {
    this.publicReadable = publicReadable;
  }

  public int getSortOrder() {
    return sortOrder;
  }

  public void setSortOrder(final int sortOrder) {
    this.sortOrder = sortOrder;
  }

  public Instant getCreatedAt() {
    return createdAt;
  }

  public void setCreatedAt(final Instant createdAt) {
    this.createdAt = createdAt;
  }

  public Instant getUpdatedAt() {
    return updatedAt;
  }

  public void setUpdatedAt(final Instant updatedAt) {
    this.updatedAt = updatedAt;
  }

  public Instant getDeletedAt() {
    return deletedAt;
  }

  public void setDeletedAt(final Instant deletedAt) {
    this.deletedAt = deletedAt;
  }

  public String getCreatedBy() {
    return createdBy;
  }

  public void setCreatedBy(final String createdBy) {
    this.createdBy = createdBy;
  }

  public String getUpdatedBy() {
    return updatedBy;
  }

  public void setUpdatedBy(final String updatedBy) {
    this.updatedBy = updatedBy;
  }

  public String getUpdatedByName() {
    return updatedByName;
  }

  public void setUpdatedByName(final String updatedByName) {
    this.updatedByName = updatedByName;
  }

  public Long getVersion() {
    return version;
  }

  public void setVersion(final Long version) {
    this.version = version;
  }
}
