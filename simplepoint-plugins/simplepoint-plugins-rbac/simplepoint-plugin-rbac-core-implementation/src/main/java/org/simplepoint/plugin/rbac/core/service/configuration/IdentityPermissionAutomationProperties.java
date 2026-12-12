package org.simplepoint.plugin.rbac.core.service.configuration;

import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/** Trusted service-client allowlist for automated tenant permission mutations. */
@Component
@ConfigurationProperties(prefix = "simplepoint.identity.permission-automation")
public class IdentityPermissionAutomationProperties {

  private Set<String> allowedCallers = new LinkedHashSet<>();

  /** Returns immutable configured service client IDs permitted to invoke permission automation. */
  public Set<String> getAllowedCallers() {
    return Set.copyOf(allowedCallers);
  }

  /** Replaces the configured service client allowlist. */
  public void setAllowedCallers(final Set<String> allowedCallers) {
    this.allowedCallers =
        allowedCallers == null ? new LinkedHashSet<>() : new LinkedHashSet<>(allowedCallers);
  }
}
