/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.plugin.oidc.api.model;

/**
 * Short-lived, single-use handoff link issued to a Bearer-authenticated client to initiate
 * interactive external identity linking in a system browser tab.
 */
public record ExternalIdentityLinkTicketView(
    String registrationId,
    String ticket,
    String linkPath,
    long expiresInSeconds) {}
