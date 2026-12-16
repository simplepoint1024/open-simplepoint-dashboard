package org.simplepoint.plugin.settings.api.service;

import java.util.Map;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.AuthSecurityPolicyView;
import org.simplepoint.plugin.settings.api.model.SystemSettingModels.SystemSettingValueView;
import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Transport-neutral remote contract exposing read-only system settings and authentication security
 * policy queries to trusted platform services.
 */
@RemoteContract(name = "settings.system", version = "1")
public interface SystemSettingContract {

  /** Returns the effective authentication registration and 2FA enforcement policy. */
  @RemoteOperation(idempotent = true)
  AuthSecurityPolicyView getAuthSecurityPolicy();

  /** Returns the resolved value metadata for one system setting key. */
  @RemoteOperation(idempotent = true)
  SystemSettingValueView getSetting(String key);

  /** Returns all safe public-readable system settings as a key-value map. */
  @RemoteOperation(idempotent = true)
  Map<String, String> getPublicSettings();
}
