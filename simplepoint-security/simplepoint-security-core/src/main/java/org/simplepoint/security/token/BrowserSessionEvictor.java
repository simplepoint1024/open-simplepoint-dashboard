/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.security.token;

/**
 * Optional SPI allowing Spring Session hosts (such as Redis-backed standalone deployments) to
 * physically evict a terminated browser session in addition to cache-based revocation checks.
 */
@FunctionalInterface
public interface BrowserSessionEvictor {

  /**
   * Evicts the underlying server-side session record.
   *
   * @param sessionId target session identifier
   */
  void evict(String sessionId);
}
