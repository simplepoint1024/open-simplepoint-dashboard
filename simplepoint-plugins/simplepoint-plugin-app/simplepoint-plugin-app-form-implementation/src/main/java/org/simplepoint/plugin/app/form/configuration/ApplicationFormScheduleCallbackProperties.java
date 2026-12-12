package org.simplepoint.plugin.app.form.configuration;

import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Explicit service-client allowlist for trusted scheduler callbacks into APP form execution. */
@ConfigurationProperties(prefix = "simplepoint.app.form.schedule-callback")
public class ApplicationFormScheduleCallbackProperties {

  private Set<String> allowedCallers = new LinkedHashSet<>();

  /** Returns configured OAuth2 client IDs permitted to invoke {@code AppFormScheduleCallbackPort}. */
  public Set<String> getAllowedCallers() {
    return Set.copyOf(allowedCallers);
  }

  /** Replaces the configured service client allowlist. */
  public void setAllowedCallers(final Set<String> allowedCallers) {
    this.allowedCallers =
        allowedCallers == null ? new LinkedHashSet<>() : new LinkedHashSet<>(allowedCallers);
  }
}
