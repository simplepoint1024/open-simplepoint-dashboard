package org.simplepoint.plugin.rbac.core.api.pojo.command;

import java.util.Set;
import lombok.Getter;
import lombok.Setter;
import org.simplepoint.security.entity.SystemRole;

/** Explicit write allowlist for SYSTEM workspace identity role assignments. */
@Getter
@Setter
public class SystemAccountCommand {
  private Set<SystemRole> roles;
  private Long revision;
  private String reason;
  private String confirmationPassword;
  private String confirmationCode;
}
