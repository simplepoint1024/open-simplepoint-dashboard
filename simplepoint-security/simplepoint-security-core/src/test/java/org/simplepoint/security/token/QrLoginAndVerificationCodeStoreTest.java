/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.security.token;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.Serializable;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;
import org.simplepoint.cache.CacheService;

class QrLoginAndVerificationCodeStoreTest {

  @Test
  void qrSvgGeneratorProducesValidBoundedSvgAndRejectsBlank() {
    String svg = QrCodeSvgGenerator.generateSvg("simplepoint://qr-login?ticket=abc123");
    assertTrue(svg.startsWith("<svg "));
    assertTrue(svg.contains("width=\"220\""));
    assertTrue(svg.contains("<path d=\""));

    String clamped = QrCodeSvgGenerator.generateSvg("otpauth://totp/SimplePoint:alice", 999);
    assertTrue(clamped.contains("width=\"512\""));

    String minClamped = QrCodeSvgGenerator.generateSvg("otpauth://totp/SimplePoint:alice", 10);
    assertTrue(minClamped.contains("width=\"120\""));

    assertThrows(IllegalArgumentException.class, () -> QrCodeSvgGenerator.generateSvg("  "));
  }

  @Test
  void qrLoginTicketLifecycleEnforcesSecretsAndSingleUseConsume() {
    var cache = new InMemoryCacheService();
    var store = new QrLoginTicketStore(cache, Duration.ofSeconds(180));

    var created = store.create("10.0.0.1", "Mozilla/5.0 Chrome", "Chrome on Linux", true);
    assertNotNull(created.ticket());
    assertNotNull(created.pollSecret());
    assertEquals(180L, created.expiresInSeconds());

    var pending = store.poll(created.ticket(), created.pollSecret());
    assertEquals(QrLoginTicketStore.Status.PENDING, pending.status());
    assertNull(pending.exchangeToken());

    // Wrong poll secret appears expired
    assertEquals(
        QrLoginTicketStore.Status.EXPIRED,
        store.poll(created.ticket(), "wrong-secret").status());

    // Mobile scans QR code
    var scanned = store.markScanned(created.ticket(), "user-1", "Alice").orElseThrow();
    assertEquals(QrLoginTicketStore.Status.SCANNED, scanned.status());
    assertEquals("10.0.0.1", scanned.clientIp());
    assertEquals("Chrome on Linux", scanned.deviceSummary());

    // Same user re-scan is idempotent; another user cannot hijack
    assertTrue(store.markScanned(created.ticket(), "user-1", "Alice").isPresent());
    assertTrue(store.markScanned(created.ticket(), "user-2", "Mallory").isEmpty());
    assertTrue(store.confirm(created.ticket(), "user-2", "Mallory").isEmpty());
    assertTrue(store.reject(created.ticket(), "user-2").isEmpty());

    var polledScanned = store.poll(created.ticket(), created.pollSecret());
    assertEquals(QrLoginTicketStore.Status.SCANNED, polledScanned.status());
    assertEquals("Alice", polledScanned.displayName());
    assertNull(polledScanned.exchangeToken());

    // Mobile confirms
    var confirmed = store.confirm(created.ticket(), "user-1", "Alice").orElseThrow();
    assertEquals(QrLoginTicketStore.Status.CONFIRMED, confirmed.status());
    assertNotNull(confirmed.exchangeToken());

    var polledConfirmed = store.poll(created.ticket(), created.pollSecret());
    assertEquals(QrLoginTicketStore.Status.CONFIRMED, polledConfirmed.status());
    assertEquals(confirmed.exchangeToken(), polledConfirmed.exchangeToken());

    // Wrong exchange token or poll secret cannot consume
    assertTrue(store.consumeConfirmed(created.ticket(), "wrong", confirmed.exchangeToken()).isEmpty());
    assertTrue(store.consumeConfirmed(created.ticket(), created.pollSecret(), "wrong").isEmpty());

    // Valid consume succeeds once and deletes ticket
    var consumed =
        store.consumeConfirmed(created.ticket(), created.pollSecret(), confirmed.exchangeToken());
    assertTrue(consumed.isPresent());
    assertEquals("user-1", consumed.get().confirmedByUserId());
    assertTrue(consumed.get().rememberMe());

    // Replay fails
    assertTrue(
        store.consumeConfirmed(created.ticket(), created.pollSecret(), confirmed.exchangeToken())
            .isEmpty());
  }

  @Test
  void qrLoginTicketRejectionTransitionsCleanly() {
    var cache = new InMemoryCacheService();
    var store = new QrLoginTicketStore(cache);
    var created = store.create("10.0.0.2", "Safari", "Safari on macOS", false);
    var rejected = store.reject(created.ticket(), "user-1").orElseThrow();
    assertEquals(QrLoginTicketStore.Status.REJECTED, rejected.status());
    assertEquals(
        QrLoginTicketStore.Status.REJECTED,
        store.poll(created.ticket(), created.pollSecret()).status());
    assertTrue(store.confirm(created.ticket(), "user-1", "Alice").isEmpty());
  }

  @Test
  void verificationCodeStoreEnforcesHashingCooldownAttemptsAndSingleUse() {
    var cache = new InMemoryCacheService();
    var store = new VerificationCodeStore(cache, Duration.ofMinutes(5), Duration.ofSeconds(60), 3);

    var issued = store.issue(VerificationCodeStore.Purpose.EMAIL_LOGIN, "Alice@Example.com");
    assertEquals(6, issued.code().length());
    assertTrue(issued.code().matches("\\d{6}"));

    // Cooldown prevents immediate re-issue
    var cooldownEx =
        assertThrows(
            VerificationCodeStore.CooldownActiveException.class,
            () -> store.issue(VerificationCodeStore.Purpose.EMAIL_LOGIN, "alice@example.com"));
    assertTrue(cooldownEx.remainingSeconds() > 0L);

    // Purpose isolation: code for EMAIL_LOGIN cannot validate REGISTER_EMAIL
    assertFalse(
        store.verifyAndConsume(
            VerificationCodeStore.Purpose.REGISTER_EMAIL, "alice@example.com", issued.code()));

    // Wrong code increments attempts; 2 wrong attempts still allow valid code on 3rd try
    assertFalse(
        store.verifyAndConsume(
            VerificationCodeStore.Purpose.EMAIL_LOGIN, "alice@example.com", "000000"));
    assertFalse(
        store.verifyAndConsume(
            VerificationCodeStore.Purpose.EMAIL_LOGIN, "alice@example.com", "111111"));
    assertTrue(
        store.verifyAndConsume(
            VerificationCodeStore.Purpose.EMAIL_LOGIN, "ALICE@example.com", issued.code()));

    // Single-use: second verification fails
    assertFalse(
        store.verifyAndConsume(
            VerificationCodeStore.Purpose.EMAIL_LOGIN, "alice@example.com", issued.code()));

    // Clear resets cooldown and allows immediate re-issue
    store.clear(VerificationCodeStore.Purpose.EMAIL_LOGIN, "alice@example.com");
    final var second = store.issue(VerificationCodeStore.Purpose.EMAIL_LOGIN, "alice@example.com");
    // 3 wrong attempts evict the code
    assertFalse(
        store.verifyAndConsume(
            VerificationCodeStore.Purpose.EMAIL_LOGIN, "alice@example.com", "999999"));
    assertFalse(
        store.verifyAndConsume(
            VerificationCodeStore.Purpose.EMAIL_LOGIN, "alice@example.com", "999998"));
    assertFalse(
        store.verifyAndConsume(
            VerificationCodeStore.Purpose.EMAIL_LOGIN, "alice@example.com", "999997"));
    assertFalse(
        store.verifyAndConsume(
            VerificationCodeStore.Purpose.EMAIL_LOGIN, "alice@example.com", second.code()));

    assertEquals("al***@example.com", VerificationCodeStore.maskEmail("alice@example.com"));
    assertEquals("***@a.co", VerificationCodeStore.maskEmail("a@a.co"));
    assertEquals("138****78", VerificationCodeStore.maskPhone("13800135678"));
    assertEquals("****", VerificationCodeStore.maskPhone("1234"));
  }

  private static final class InMemoryCacheService implements CacheService {
    private final Map<String, Object> entries = new ConcurrentHashMap<>();

    @Override
    public <T extends Serializable> void put(final String key, final T value, final long ttl) {
      entries.put(key, value);
    }

    @Override
    public <T extends Serializable> void put(final String key, final T value) {
      entries.put(key, value);
    }

    @Override
    public <T extends Serializable> T get(final String key, final Class<T> type) {
      Object value = entries.get(key);
      return type.isInstance(value) ? type.cast(value) : null;
    }

    @Override
    public <T extends Serializable> T get(
        final String key, final Class<T> type, final long ttlSeconds) {
      return get(key, type);
    }

    @Override
    public <T extends Serializable> Collection<T> multipleGet(
        final Collection<String> keys, final Class<T> type) {
      return List.of();
    }

    @Override
    public <T extends Serializable> Map<String, T> multipleGetAsMap(
        final Collection<String> keys, final Class<T> type) {
      return Map.of();
    }

    @Override
    public void delete(final String key) {
      entries.remove(key);
    }

    @Override
    public <T extends Serializable> Collection<T> getAll(final String key, final Class<T> type) {
      return List.of();
    }
  }
}
