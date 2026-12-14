package org.simplepoint.plugin.oidc.service.service.impl;

import org.simplepoint.plugin.oidc.api.service.AccountSessionControlPort;
import org.simplepoint.plugin.oidc.api.service.AccountSessionService;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.stereotype.Service;

/** Trusted RPC provider exposing user session termination for HR offboarding automation. */
@Service
@RemoteProvider
public class AccountSessionControlPortImpl implements AccountSessionControlPort {

  private final AccountSessionService accountSessionService;

  /** Creates the session-control RPC provider backed by the OIDC account session service. */
  public AccountSessionControlPortImpl(final AccountSessionService accountSessionService) {
    this.accountSessionService = accountSessionService;
  }

  @Override
  public int revokeAllUserSessions(final String userId) {
    if (userId == null || userId.isBlank()) {
      return 0;
    }
    return accountSessionService.revokeOtherSessions(userId.trim(), null, null, null);
  }
}
