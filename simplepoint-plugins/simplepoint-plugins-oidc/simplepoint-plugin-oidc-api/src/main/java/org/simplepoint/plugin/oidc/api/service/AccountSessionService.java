/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.oidc.api.service;

import java.util.List;
import org.simplepoint.plugin.oidc.api.model.OnlineDeviceSessionView;

/**
 * Domain service managing active online device sessions (OAuth2 mobile/client authorizations and
 * browser sessions) strictly scoped to the authenticated account owner.
 */
public interface AccountSessionService {

  /**
   * Lists all active online sessions belonging to {@code userId}, tagging the caller's session.
   *
   * @param userId authenticated local user ID
   * @param currentAccessTokenValue current Bearer JWT raw value, or {@code null} for browser calls
   * @param currentJwtId current Bearer JWT {@code jti} claim, or {@code null}
   * @param currentBrowserSessionId current servlet/Spring session ID, or {@code null}
   * @return active sessions sorted with current session first, then most recently active
   */
  List<OnlineDeviceSessionView> listActiveSessions(
      String userId,
      String currentAccessTokenValue,
      String currentJwtId,
      String currentBrowserSessionId);

  /**
   * Immediately revokes a single online session owned by {@code userId}.
   *
   * @param userId authenticated local user ID
   * @param sessionKey opaque session identifier ({@code oauth:...} or {@code browser:...})
   */
  void revokeSession(String userId, String sessionKey);

  /**
   * Immediately revokes every online session owned by {@code userId} except the caller's current
   * session.
   *
   * @param userId authenticated local user ID
   * @param currentAccessTokenValue current Bearer JWT raw value, or {@code null}
   * @param currentJwtId current Bearer JWT {@code jti} claim, or {@code null}
   * @param currentBrowserSessionId current browser session ID, or {@code null}
   * @return number of terminated sessions
   */
  int revokeOtherSessions(
      String userId,
      String currentAccessTokenValue,
      String currentJwtId,
      String currentBrowserSessionId);
}
