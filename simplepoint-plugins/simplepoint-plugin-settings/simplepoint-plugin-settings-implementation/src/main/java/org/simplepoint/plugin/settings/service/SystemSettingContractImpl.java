package org.simplepoint.plugin.settings.service;

import java.util.Map;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingValueView;
import org.simplepoint.plugin.settings.api.service.SystemSettingContract;
import org.simplepoint.plugin.settings.api.service.SystemSettingService;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.stereotype.Service;

/**
 * Sole local and remote provider of {@link SystemSettingContract} inside the {@code settings}
 * module, delegating read-only policy and setting lookups to {@link SystemSettingService}.
 */
@Service
@RemoteProvider
public class SystemSettingContractImpl implements SystemSettingContract {

  private final SystemSettingService systemSettingService;

  /**
   * Creates the trusted remote contract provider backed by the settings domain service.
   *
   * @param systemSettingService owning settings domain service
   */
  public SystemSettingContractImpl(final SystemSettingService systemSettingService) {
    this.systemSettingService = systemSettingService;
  }

  @Override
  public AuthSecurityPolicyView getAuthSecurityPolicy() {
    return systemSettingService.getAuthSecurityPolicy();
  }

  @Override
  public SystemSettingValueView getSetting(final String key) {
    return systemSettingService.getSettingValue(key);
  }

  @Override
  public Map<String, String> getPublicSettings() {
    return systemSettingService.getPublicSettings();
  }
}
