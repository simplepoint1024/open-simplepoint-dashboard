/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.oidc.api.model;

import java.time.Instant;

/**
 * Display-ready snapshot of an active online device or browser session owned by the current user.
 * Never exposes raw access tokens, refresh tokens, or session cookie secrets.
 */
public record OnlineDeviceSessionView(
    String id,
    String sessionType,
    String clientType,
    String clientId,
    String deviceName,
    String osName,
    String appVersion,
    String ipAddress,
    Instant createdAt,
    Instant lastActiveAt,
    Instant expiresAt,
    boolean current) {}
