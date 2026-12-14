package org.simplepoint.plugin.oidc.api.service;

import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Trusted cross-module session control contract allowing offboarding or security workflows to
 * immediately terminate a user's active mobile OAuth2 tokens and browser sessions.
 */
@RemoteContract(name = "oidc.session-control", version = "1")
public interface AccountSessionControlPort {

  /** Immediately revokes every active OAuth2 and browser session belonging to {@code userId}. */
  @RemoteOperation(idempotent = true)
  int revokeAllUserSessions(String userId);
}
