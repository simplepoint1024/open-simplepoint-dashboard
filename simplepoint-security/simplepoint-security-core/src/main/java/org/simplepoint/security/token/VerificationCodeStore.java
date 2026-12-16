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
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import org.simplepoint.cache.CacheService;
import org.springframework.util.StringUtils;

/**
 * Cache-backed single-use 6-digit verification code store supporting salted SHA-256 hashing,
 * resend cooldowns, bounded verification attempts, and purpose/target isolation.
 */
public class VerificationCodeStore {

  private static final String CODE_KEY_PREFIX = "simplepoint:security:verify-code:";
  private static final String COOLDOWN_KEY_PREFIX = "simplepoint:security:verify-cooldown:";
  private static final Duration DEFAULT_TTL = Duration.ofMinutes(5);
  private static final Duration DEFAULT_COOLDOWN = Duration.ofSeconds(60);
  private static final int DEFAULT_MAX_ATTEMPTS = 5;
  private static final int SALT_BYTES = 16;

  private final CacheService cacheService;
  private final Duration ttl;
  private final Duration cooldown;
  private final int maxAttempts;
  private final SecureRandom secureRandom = new SecureRandom();
  private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

  /** Protected no-arg constructor for test doubles. */
  protected VerificationCodeStore() {
    this.cacheService = null;
    this.ttl = DEFAULT_TTL;
    this.cooldown = DEFAULT_COOLDOWN;
    this.maxAttempts = DEFAULT_MAX_ATTEMPTS;
  }

  /** Creates a verification code store with default 5-minute TTL, 60s cooldown, 5 max attempts. */
  public VerificationCodeStore(final CacheService cacheService) {
    this(cacheService, DEFAULT_TTL, DEFAULT_COOLDOWN, DEFAULT_MAX_ATTEMPTS);
  }

  /** Creates a verification code store with custom policy bounds. */
  public VerificationCodeStore(
      final CacheService cacheService,
      final Duration ttl,
      final Duration cooldown,
      final int maxAttempts) {
    this.cacheService = cacheService;
    this.ttl = ttl == null || ttl.isNegative() || ttl.isZero() ? DEFAULT_TTL : ttl;
    this.cooldown = cooldown == null || cooldown.isNegative() ? DEFAULT_COOLDOWN : cooldown;
    this.maxAttempts = Math.max(1, maxAttempts);
  }

  /** Verification code purpose namespace preventing cross-flow replay. */
  public enum Purpose {
    EMAIL_LOGIN,
    REGISTER_EMAIL,
    REGISTER_PHONE,
    USER_EMAIL_VERIFY
  }

  /** Returned when issuing a fresh verification code. */
  public record IssuedCode(
      String code,
      long expiresInSeconds,
      long cooldownSeconds,
      Instant expiresAt) {}

  /** Thrown when a caller requests a new verification code before the resend cooldown expires. */
  public static class CooldownActiveException extends RuntimeException {
    private final long remainingSeconds;

    /** Creates a cooldown exception carrying remaining wait time in seconds. */
    public CooldownActiveException(final long remainingSeconds) {
      super("Verification code resend cooldown is active");
      this.remainingSeconds = Math.max(1L, remainingSeconds);
    }

    /** Returns remaining cooldown wait time in seconds. */
    public long remainingSeconds() {
      return remainingSeconds;
    }
  }

  /** Internal persisted payload; stores only salted SHA-256 hash, never plaintext code. */
  public record StoredCode(
      String salt,
      String codeHash,
      int attempts,
      int maxAttempts,
      Instant expiresAt) {}

  /**
   * Issues a new 6-digit verification code for the given purpose and target, enforcing cooldown.
   */
  public IssuedCode issue(final Purpose purpose, final String target) {
    requireCache();
    String normalized = normalizeTarget(purpose, target);
    String targetDigest = sha256Hex(purpose.name() + ":" + normalized);
    String cooldownKey = COOLDOWN_KEY_PREFIX + targetDigest;
    String cooldownUntilRaw = cacheService.get(cooldownKey, String.class);
    if (StringUtils.hasText(cooldownUntilRaw)) {
      try {
        Instant until = Instant.parse(cooldownUntilRaw);
        long remaining = Duration.between(Instant.now(), until).getSeconds();
        if (remaining > 0L) {
          throw new CooldownActiveException(remaining);
        }
      } catch (CooldownActiveException ex) {
        throw ex;
      } catch (Exception ignored) {
        // Ignore malformed legacy timestamp
      }
    }
    String code = String.format(Locale.ROOT, "%06d", secureRandom.nextInt(1_000_000));
    byte[] saltBytes = new byte[SALT_BYTES];
    secureRandom.nextBytes(saltBytes);
    String salt = Base64.getUrlEncoder().withoutPadding().encodeToString(saltBytes);
    String hash = hashCode(purpose, normalized, salt, code);
    Instant now = Instant.now();
    Instant expiresAt = now.plus(ttl);
    StoredCode stored = new StoredCode(salt, hash, 0, maxAttempts, expiresAt);
    try {
      cacheService.put(
          CODE_KEY_PREFIX + targetDigest,
          objectMapper.writeValueAsString(stored),
          ttl.getSeconds());
      if (!cooldown.isZero()) {
        cacheService.put(
            cooldownKey,
            now.plus(cooldown).toString(),
            cooldown.getSeconds());
      }
      return new IssuedCode(code, ttl.getSeconds(), cooldown.getSeconds(), expiresAt);
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to persist verification code", ex);
    }
  }

  /**
   * Verifies the submitted 6-digit code and consumes it atomically on success, or increments the
   * attempt counter on failure (evicting the code once max attempts are reached).
   */
  public boolean verifyAndConsume(
      final Purpose purpose, final String target, final String submittedCode) {
    if (cacheService == null
        || purpose == null
        || !StringUtils.hasText(target)
        || !StringUtils.hasText(submittedCode)) {
      return false;
    }
    String normalized = normalizeTarget(purpose, target);
    String key = CODE_KEY_PREFIX + sha256Hex(purpose.name() + ":" + normalized);
    String raw = cacheService.get(key, String.class);
    if (!StringUtils.hasText(raw)) {
      return false;
    }
    StoredCode stored;
    try {
      stored = objectMapper.readValue(raw, StoredCode.class);
    } catch (Exception ex) {
      cacheService.delete(key);
      return false;
    }
    if (stored == null
        || stored.expiresAt() == null
        || !stored.expiresAt().isAfter(Instant.now())) {
      cacheService.delete(key);
      return false;
    }
    String expected = stored.codeHash();
    String candidate = hashCode(purpose, normalized, stored.salt(), submittedCode.trim());
    if (MessageDigest.isEqual(
        expected.getBytes(StandardCharsets.UTF_8),
        candidate.getBytes(StandardCharsets.UTF_8))) {
      cacheService.delete(key);
      return true;
    }
    int nextAttempts = stored.attempts() + 1;
    if (nextAttempts >= stored.maxAttempts()) {
      cacheService.delete(key);
    } else {
      long remaining = Math.max(1L, Duration.between(Instant.now(), stored.expiresAt()).getSeconds());
      try {
        StoredCode updated =
            new StoredCode(
                stored.salt(), stored.codeHash(), nextAttempts, stored.maxAttempts(), stored.expiresAt());
        cacheService.put(key, objectMapper.writeValueAsString(updated), remaining);
      } catch (Exception ex) {
        cacheService.delete(key);
      }
    }
    return false;
  }

  /** Clears any active code and cooldown for the given target (e.g., when sending fails). */
  public void clear(final Purpose purpose, final String target) {
    if (cacheService == null || purpose == null || !StringUtils.hasText(target)) {
      return;
    }
    String normalized = normalizeTarget(purpose, target);
    String targetDigest = sha256Hex(purpose.name() + ":" + normalized);
    cacheService.delete(CODE_KEY_PREFIX + targetDigest);
    cacheService.delete(COOLDOWN_KEY_PREFIX + targetDigest);
  }

  /** Masks an email address for UI feedback without revealing the full local part. */
  public static String maskEmail(final String email) {
    if (!StringUtils.hasText(email)) {
      return "";
    }
    String trimmed = email.trim();
    int at = trimmed.indexOf('@');
    if (at <= 1) {
      return "***" + (at >= 0 ? trimmed.substring(at) : "");
    }
    String local = trimmed.substring(0, at);
    String domain = trimmed.substring(at);
    int prefixLen = Math.min(2, local.length() - 1);
    return local.substring(0, prefixLen) + "***" + domain;
  }

  /** Masks a phone number for UI feedback. */
  public static String maskPhone(final String phone) {
    if (!StringUtils.hasText(phone)) {
      return "";
    }
    String trimmed = phone.trim();
    if (trimmed.length() <= 4) {
      return "****";
    }
    return trimmed.substring(0, Math.min(3, trimmed.length() - 2))
        + "****"
        + trimmed.substring(trimmed.length() - 2);
  }

  private void requireCache() {
    if (cacheService == null) {
      throw new IllegalStateException("Verification code cache is not configured");
    }
  }

  private static String normalizeTarget(final Purpose purpose, final String target) {
    if (purpose == null || !StringUtils.hasText(target)) {
      throw new IllegalArgumentException("Verification purpose and target are required");
    }
    String trimmed = target.trim();
    return purpose == Purpose.REGISTER_PHONE ? trimmed : trimmed.toLowerCase(Locale.ROOT);
  }

  private static String hashCode(
      final Purpose purpose, final String normalizedTarget, final String salt, final String code) {
    return sha256Hex(purpose.name() + "|" + normalizedTarget + "|" + salt + "|" + code);
  }

  private static String sha256Hex(final String input) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 is unavailable", ex);
    }
  }
}
