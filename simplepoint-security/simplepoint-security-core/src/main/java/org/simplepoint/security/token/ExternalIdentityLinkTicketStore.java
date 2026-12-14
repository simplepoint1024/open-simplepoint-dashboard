/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.security.token;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import org.simplepoint.cache.CacheService;
import org.springframework.util.StringUtils;

/**
 * Single-use, short-lived handoff ticket store bridging Bearer-authenticated mobile/API callers
 * into browser-based interactive external identity provider linking without sharing long-lived
 * credentials or JWTs in URLs.
 */
public class ExternalIdentityLinkTicketStore {

  private static final String KEY_PREFIX = "simplepoint:security:external-link-ticket:";
  private static final Duration TICKET_TTL = Duration.ofSeconds(120);
  private static final int TICKET_BYTES = 32;

  private final CacheService cacheService;
  private final SecureRandom secureRandom = new SecureRandom();
  private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

  /** Protected no-arg constructor for lightweight test doubles without cache dependencies. */
  protected ExternalIdentityLinkTicketStore() {
    this.cacheService = null;
  }

  /**
   * Creates a ticket store backed by the shared cache.
   *
   * @param cacheService shared cache service
   */
  public ExternalIdentityLinkTicketStore(final CacheService cacheService) {
    this.cacheService = cacheService;
  }

  /** Immutable single-use payload bound to one user and one provider registration ID. */
  public record LinkTicketPayload(
      String userId,
      String registrationId,
      Instant expiresAt) {}

  /**
   * Issues a cryptographically random, single-use handoff ticket valid for 120 seconds.
   *
   * @param userId authenticated local user ID
   * @param registrationId external identity provider registration ID
   * @return issued opaque URL-safe ticket string
   */
  public String issue(final String userId, final String registrationId) {
    if (cacheService == null || !StringUtils.hasText(userId) || !StringUtils.hasText(registrationId)) {
      throw new IllegalArgumentException("Invalid external link ticket arguments");
    }
    byte[] bytes = new byte[TICKET_BYTES];
    secureRandom.nextBytes(bytes);
    String ticket = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    LinkTicketPayload payload =
        new LinkTicketPayload(userId.trim(), registrationId.trim(), Instant.now().plus(TICKET_TTL));
    try {
      cacheService.put(
          KEY_PREFIX + ticket,
          objectMapper.writeValueAsString(payload),
          TICKET_TTL.getSeconds());
      return ticket;
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to issue external identity link ticket", ex);
    }
  }

  /**
   * Atomically retrieves and deletes a single-use ticket, returning empty if missing or expired.
   *
   * @param ticket opaque ticket string from query parameter
   * @return validated ticket payload when valid and unexpired
   */
  public Optional<LinkTicketPayload> consume(final String ticket) {
    if (cacheService == null || !StringUtils.hasText(ticket)) {
      return Optional.empty();
    }
    String key = KEY_PREFIX + ticket.trim();
    String raw = cacheService.get(key, String.class);
    cacheService.delete(key);
    if (!StringUtils.hasText(raw)) {
      return Optional.empty();
    }
    try {
      LinkTicketPayload payload = objectMapper.readValue(raw, LinkTicketPayload.class);
      if (payload == null
          || !StringUtils.hasText(payload.userId())
          || !StringUtils.hasText(payload.registrationId())
          || (payload.expiresAt() != null && !payload.expiresAt().isAfter(Instant.now()))) {
        return Optional.empty();
      }
      return Optional.of(payload);
    } catch (Exception ex) {
      return Optional.empty();
    }
  }
}
