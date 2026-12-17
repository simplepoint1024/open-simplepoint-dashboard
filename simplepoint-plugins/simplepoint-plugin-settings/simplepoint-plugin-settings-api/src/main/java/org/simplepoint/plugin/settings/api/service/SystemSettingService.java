package org.simplepoint.plugin.settings.api.service;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingBatchUpdateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingCreateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingUpdateRequest;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingValueView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingView;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Domain service governing system settings lifecycle, validation, and policy reads. */
public interface SystemSettingService {

  /** Lists active system settings optionally filtered by category and search keyword. */
  List<SystemSettingView> list(String category, String keyword);

  /** Queries active system settings with platform table filters, sorting, and pagination. */
  Page<SystemSettingView> queryPage(Map<String, String> filters, Pageable pageable);

  /** Retrieves a single active system setting by its unique setting key. */
  SystemSettingView getByKey(String settingKey);

  /** Creates a new custom system setting after strict schema and value validation. */
  SystemSettingView create(SystemSettingCreateRequest request);

  /** Updates an existing system setting's metadata and/or validated value. */
  SystemSettingView update(String settingKey, SystemSettingUpdateRequest request);

  /** Updates multiple system setting values atomically within a single transaction. */
  List<SystemSettingView> batchUpdate(SystemSettingBatchUpdateRequest request);

  /** Resets an active system setting back to its declared default value. */
  SystemSettingView resetToDefault(String settingKey);

  /** Soft-deletes a custom system setting; rejects deletion of built-in settings. */
  void delete(String settingKey);

  /** Resolves the effective authentication registration and 2FA security policy. */
  AuthSecurityPolicyView getAuthSecurityPolicy();

  /** Resolves one setting's effective value and metadata for internal service consumption. */
  SystemSettingValueView getSettingValue(String settingKey);

  /** Returns all non-sensitive public-readable settings as a key-to-value map. */
  Map<String, String> getPublicSettings();
}
