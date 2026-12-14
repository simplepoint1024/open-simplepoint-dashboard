/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.security.token;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.cache.CacheService;
import org.springframework.util.StringUtils;

/**
 * Tracks active browser login sessions per user and stores immediate revocation markers in shared
 * {@link CacheService} so both PC Web and Mobile clients can inspect and terminate browser sessions
 * across standalone and distributed deployments.
 */
public class BrowserSessionRegistry {

  private static final String USER_SESSIONS_PREFIX = "simplepoint:security:browser-sessions:";
  private static final String REVOKED_SESSION_PREFIX = "simplepoint:security:revoked-browser-session:";
  private static final int MAX_SESSIONS_PER_USER = 50;
  private static final long TOUCH_THROTTLE_SECONDS = 60L;
  private static final long DEFAULT_INDEX_TTL_SECONDS = Duration.ofDays(35).getSeconds();
  private static final long DEFAULT_REVOCATION_TTL_SECONDS = Duration.ofDays(30).getSeconds();
  private static final TypeReference<List<BrowserSessionEntry>> LIST_TYPE = new TypeReference<>() {};

  private final CacheService cacheService;
  private final ObjectMapper objectMapper;

  /**
   * Creates a browser session registry backed by the platform cache.
   *
   * @param cacheService shared cache service (Redis in production, in-memory in tests)
   */
  public BrowserSessionRegistry(final CacheService cacheService) {
    this.cacheService = cacheService;
    this.objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
  }

  /** Serializable snapshot of one authenticated browser session. */
  public record BrowserSessionEntry(
      String sessionId,
      String userId,
      String clientType,
      String deviceName,
      String osName,
      String ipAddress,
      Instant createdAt,
      Instant lastActiveAt,
      Instant expiresAt,
      boolean persistent) {}

  /**
   * Records a newly established or rotated authenticated browser session.
   *
   * @param sessionId servlet/Spring session identifier
   * @param userId authenticated user identifier
   * @param userAgent HTTP User-Agent header
   * @param ipAddress resolved client IP
   * @param createdAt session creation timestamp
   * @param expiresAt session expiration instant
   * @param persistent whether persistent sign-in was selected
   */
  public void recordSession(
      final String sessionId,
      final String userId,
      final String userAgent,
      final String ipAddress,
      final Instant createdAt,
      final Instant expiresAt,
      final boolean persistent) {
    if (cacheService == null || !StringUtils.hasText(sessionId) || !StringUtils.hasText(userId)) {
      return;
    }
    Instant now = Instant.now();
    Instant effectiveCreated = createdAt == null ? now : createdAt;
    Instant effectiveExpiry = expiresAt == null ? now.plus(Duration.ofHours(2)) : expiresAt;
    DeviceMetadataParser.ParsedDeviceMetadata parsed =
        DeviceMetadataParser.parse(null, null, userAgent, ipAddress, "browser");
    Map<String, BrowserSessionEntry> map = loadActiveMap(userId, now);
    BrowserSessionEntry existing = map.get(sessionId);
    map.put(
        sessionId,
        new BrowserSessionEntry(
            sessionId,
            userId,
            parsed.clientType(),
            parsed.deviceName(),
            parsed.osName(),
            parsed.ipAddress() != null
                ? parsed.ipAddress()
                : (existing == null ? null : existing.ipAddress()),
            existing != null && existing.createdAt() != null ? existing.createdAt() : effectiveCreated,
            now,
            effectiveExpiry,
            persistent));
    saveMap(userId, map);
  }

  /**
   * Refreshes {@code lastActiveAt} for an authenticated browser session (throttled to reduce cache
   * write traffic) and registers legacy/pre-existing sessions seamlessly on first seen request.
   *
   * @param sessionId active session ID
   * @param userId authenticated user ID
   * @param userAgent HTTP User-Agent header
   * @param ipAddress resolved client IP
   * @param sessionCreatedAt creation time reported by the servlet session
   * @param expiresAt effective expiration timestamp
   * @param persistent whether persistent sign-in is enabled on this session
   * @param now current instant
   */
  public void touchOrRegister(
      final String sessionId,
      final String userId,
      final String userAgent,
      final String ipAddress,
      final Instant sessionCreatedAt,
      final Instant expiresAt,
      final boolean persistent,
      final Instant now) {
    if (cacheService == null || !StringUtils.hasText(sessionId) || !StringUtils.hasText(userId)) {
      return;
    }
    Instant current = now == null ? Instant.now() : now;
    Map<String, BrowserSessionEntry> map = loadActiveMap(userId, current);
    BrowserSessionEntry existing = map.get(sessionId);
    if (existing != null
        && existing.lastActiveAt() != null
        && Duration.between(existing.lastActiveAt(), current).getSeconds() < TOUCH_THROTTLE_SECONDS) {
      return;
    }
    DeviceMetadataParser.ParsedDeviceMetadata parsed =
        DeviceMetadataParser.parse(null, null, userAgent, ipAddress, "browser");
    Instant effectiveExpiry = expiresAt == null ? current.plus(Duration.ofHours(2)) : expiresAt;
    map.put(
        sessionId,
        new BrowserSessionEntry(
            sessionId,
            userId,
            existing != null && StringUtils.hasText(existing.clientType())
                ? existing.clientType()
                : parsed.clientType(),
            existing != null && StringUtils.hasText(existing.deviceName())
                ? existing.deviceName()
                : parsed.deviceName(),
            existing != null && StringUtils.hasText(existing.osName())
                ? existing.osName()
                : parsed.osName(),
            parsed.ipAddress() != null
                ? parsed.ipAddress()
                : (existing == null ? null : existing.ipAddress()),
            existing != null && existing.createdAt() != null
                ? existing.createdAt()
                : (sessionCreatedAt == null ? current : sessionCreatedAt),
            current,
            effectiveExpiry,
            persistent));
    saveMap(userId, map);
  }

  /**
   * Lists non-expired, non-revoked browser sessions belonging to the user.
   *
   * @param userId authenticated user identifier
   * @return active browser sessions sorted by most recently active first
   */
  public List<BrowserSessionEntry> listActiveSessions(final String userId) {
    if (cacheService == null || !StringUtils.hasText(userId)) {
      return List.of();
    }
    Instant now = Instant.now();
    Map<String, BrowserSessionEntry> active = loadActiveMap(userId, now);
    List<BrowserSessionEntry> result = new ArrayList<>();
    boolean pruned = false;
    for (BrowserSessionEntry entry : active.values()) {
      if (isSessionRevoked(entry.sessionId())) {
        pruned = true;
        continue;
      }
      result.add(entry);
    }
    if (pruned) {
      Map<String, BrowserSessionEntry> cleaned = new LinkedHashMap<>();
      result.forEach(entry -> cleaned.put(entry.sessionId(), entry));
      saveMap(userId, cleaned);
    }
    result.sort(
        Comparator.comparing(
                (BrowserSessionEntry e) -> e.lastActiveAt() != null ? e.lastActiveAt() : Instant.EPOCH)
            .reversed());
    return List.copyOf(result);
  }

  /**
   * Revokes a specific browser session owned by the user so its next HTTP request is rejected
   * immediately.
   *
   * @param userId authenticated user identifier
   * @param sessionId target browser session identifier
   * @return {@code true} if the session existed in the user's active index and was revoked
   */
  public boolean revokeSession(final String userId, final String sessionId) {
    if (cacheService == null || !StringUtils.hasText(userId) || !StringUtils.hasText(sessionId)) {
      return false;
    }
    Instant now = Instant.now();
    Map<String, BrowserSessionEntry> map = loadActiveMap(userId, now);
    BrowserSessionEntry removed = map.remove(sessionId);
    if (removed == null) {
      return false;
    }
    saveMap(userId, map);
    long ttl = DEFAULT_REVOCATION_TTL_SECONDS;
    if (removed.expiresAt() != null) {
      long remaining = Duration.between(now, removed.expiresAt()).getSeconds();
      ttl = Math.max(300L, Math.min(DEFAULT_REVOCATION_TTL_SECONDS, remaining + 60L));
    }
    cacheService.put(REVOKED_SESSION_PREFIX + sessionId, Boolean.TRUE, ttl);
    return true;
  }

  /**
   * Removes a browser session cleanly on voluntary sign-out.
   *
   * @param userId user identifier
   * @param sessionId session identifier
   */
  public void removeSession(final String userId, final String sessionId) {
    if (cacheService == null || !StringUtils.hasText(userId) || !StringUtils.hasText(sessionId)) {
      return;
    }
    Map<String, BrowserSessionEntry> map = loadActiveMap(userId, Instant.now());
    if (map.remove(sessionId) != null) {
      saveMap(userId, map);
    }
  }

  /**
   * Checks whether a browser session has been forcefully terminated.
   *
   * @param sessionId servlet/Spring session identifier
   * @return {@code true} if the session is revoked
   */
  public boolean isSessionRevoked(final String sessionId) {
    if (cacheService == null || !StringUtils.hasText(sessionId)) {
      return false;
    }
    return Boolean.TRUE.equals(cacheService.get(REVOKED_SESSION_PREFIX + sessionId, Boolean.class));
  }

  private Map<String, BrowserSessionEntry> loadActiveMap(final String userId, final Instant now) {
    String raw = cacheService.get(USER_SESSIONS_PREFIX + userId, String.class);
    Map<String, BrowserSessionEntry> active = new LinkedHashMap<>();
    if (!StringUtils.hasText(raw)) {
      return active;
    }
    try {
      List<BrowserSessionEntry> entries = objectMapper.readValue(raw, LIST_TYPE);
      if (entries != null) {
        for (BrowserSessionEntry entry : entries) {
          if (entry == null || !StringUtils.hasText(entry.sessionId())) {
            continue;
          }
          if (entry.expiresAt() != null && !entry.expiresAt().isAfter(now)) {
            continue;
          }
          active.put(entry.sessionId(), entry);
        }
      }
    } catch (Exception ignored) {
      // Ignore corrupt or legacy entries without impacting live authentication.
    }
    return active;
  }

  private void saveMap(final String userId, final Map<String, BrowserSessionEntry> map) {
    String key = USER_SESSIONS_PREFIX + userId;
    if (map.isEmpty()) {
      cacheService.delete(key);
      return;
    }
    List<BrowserSessionEntry> bounded = new ArrayList<>(map.values());
    bounded.sort(
        Comparator.comparing(
                (BrowserSessionEntry e) -> e.lastActiveAt() != null ? e.lastActiveAt() : Instant.EPOCH)
            .reversed());
    if (bounded.size() > MAX_SESSIONS_PER_USER) {
      bounded = bounded.subList(0, MAX_SESSIONS_PER_USER);
    }
    try {
      String serialized = objectMapper.writeValueAsString(bounded);
      cacheService.put(key, serialized, DEFAULT_INDEX_TTL_SECONDS);
    } catch (Exception ignored) {
      // Non-fatal metadata persistence failure must never break sign-in.
    }
  }
}
