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
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import org.simplepoint.cache.CacheService;
import org.springframework.util.StringUtils;

/**
 * Shared short-lived ticket store powering mobile QR-code login across authorization server and
 * common/OIDC mobile endpoints.
 */
public class QrLoginTicketStore {

  private static final String KEY_PREFIX = "simplepoint:security:qr-login:";
  private static final Duration DEFAULT_TTL = Duration.ofSeconds(180);
  private static final int TOKEN_BYTES = 32;

  private final CacheService cacheService;
  private final Duration ttl;
  private final SecureRandom secureRandom = new SecureRandom();
  private final ObjectMapper objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());

  /** Protected no-arg constructor for test doubles. */
  protected QrLoginTicketStore() {
    this.cacheService = null;
    this.ttl = DEFAULT_TTL;
  }

  /** Creates a QR login ticket store with the default 180-second lifetime. */
  public QrLoginTicketStore(final CacheService cacheService) {
    this(cacheService, DEFAULT_TTL);
  }

  /** Creates a QR login ticket store with an explicit ticket TTL. */
  public QrLoginTicketStore(final CacheService cacheService, final Duration ttl) {
    this.cacheService = cacheService;
    this.ttl = ttl == null || ttl.isNegative() || ttl.isZero() ? DEFAULT_TTL : ttl;
  }

  /** Lifecycle status of a browser QR-code login ticket. */
  public enum Status {
    PENDING,
    SCANNED,
    CONFIRMED,
    REJECTED,
    EXPIRED
  }

  /** Stored QR login ticket state serialized to the shared cache. */
  public record QrLoginTicketRecord(
      String ticket,
      String pollSecret,
      String exchangeToken,
      Status status,
      String clientIp,
      String userAgent,
      String deviceSummary,
      boolean rememberMe,
      String scannedByUserId,
      String confirmedByUserId,
      String displayName,
      Instant createdAt,
      Instant expiresAt) {}

  /** Returned when creating a fresh QR login session for the browser login page. */
  public record CreatedQrLogin(
      String ticket,
      String pollSecret,
      Instant expiresAt,
      long expiresInSeconds) {}

  /** Browser polling response bound to the originating session's poll secret. */
  public record QrLoginPollResult(
      Status status,
      long expiresInSeconds,
      String displayName,
      String exchangeToken) {}

  /** Creates a new {@code PENDING} QR login ticket. */
  public CreatedQrLogin create(
      final String clientIp,
      final String userAgent,
      final String deviceSummary,
      final boolean rememberMe) {
    requireCache();
    String ticket = randomToken();
    String pollSecret = randomToken();
    Instant now = Instant.now();
    Instant expiresAt = now.plus(ttl);
    QrLoginTicketRecord record =
        new QrLoginTicketRecord(
            ticket,
            pollSecret,
            null,
            Status.PENDING,
            trimOrNull(clientIp, 64),
            trimOrNull(userAgent, 256),
            trimOrNull(deviceSummary, 160),
            rememberMe,
            null,
            null,
            null,
            now,
            expiresAt);
    write(record, ttl.getSeconds());
    return new CreatedQrLogin(ticket, pollSecret, expiresAt, ttl.getSeconds());
  }

  /**
   * Polls current ticket status on behalf of the browser session that created the ticket.
   *
   * @param ticket opaque QR ticket
   * @param pollSecret browser session secret
   * @return status snapshot (returns {@code EXPIRED} when missing, expired, or secret mismatches)
   */
  public QrLoginPollResult poll(final String ticket, final String pollSecret) {
    QrLoginTicketRecord record = loadActive(ticket);
    if (record == null || !constantTimeEquals(record.pollSecret(), pollSecret)) {
      return new QrLoginPollResult(Status.EXPIRED, 0L, null, null);
    }
    long remaining = remainingSeconds(record.expiresAt());
    if (remaining <= 0L) {
      delete(record.ticket());
      return new QrLoginPollResult(Status.EXPIRED, 0L, null, null);
    }
    String exchange = record.status() == Status.CONFIRMED ? record.exchangeToken() : null;
    String display =
        (record.status() == Status.SCANNED || record.status() == Status.CONFIRMED)
            ? record.displayName()
            : null;
    return new QrLoginPollResult(record.status(), remaining, display, exchange);
  }

  /**
   * Marks a ticket as scanned by an authenticated mobile user so the browser updates immediately
   * and the mobile app displays login device details for confirmation.
   */
  public Optional<QrLoginTicketRecord> markScanned(
      final String ticket, final String userId, final String displayName) {
    if (!StringUtils.hasText(userId)) {
      return Optional.empty();
    }
    QrLoginTicketRecord record = loadActive(ticket);
    if (record == null) {
      return Optional.empty();
    }
    long remaining = remainingSeconds(record.expiresAt());
    if (remaining <= 0L) {
      delete(record.ticket());
      return Optional.empty();
    }
    String normalizedUser = userId.trim();
    if (record.status() == Status.SCANNED && normalizedUser.equals(record.scannedByUserId())) {
      return Optional.of(record);
    }
    if (record.status() != Status.PENDING) {
      return Optional.empty();
    }
    QrLoginTicketRecord updated =
        new QrLoginTicketRecord(
            record.ticket(),
            record.pollSecret(),
            null,
            Status.SCANNED,
            record.clientIp(),
            record.userAgent(),
            record.deviceSummary(),
            record.rememberMe(),
            normalizedUser,
            null,
            trimOrNull(displayName, 120),
            record.createdAt(),
            record.expiresAt());
    write(updated, remaining);
    return Optional.of(updated);
  }

  /**
   * Confirms a scanned or pending QR login ticket for the authenticated mobile user and issues a
   * single-use exchange token for the waiting browser.
   */
  public Optional<QrLoginTicketRecord> confirm(
      final String ticket, final String userId, final String displayName) {
    if (!StringUtils.hasText(userId)) {
      return Optional.empty();
    }
    QrLoginTicketRecord record = loadActive(ticket);
    if (record == null) {
      return Optional.empty();
    }
    long remaining = remainingSeconds(record.expiresAt());
    if (remaining <= 0L) {
      delete(record.ticket());
      return Optional.empty();
    }
    String normalizedUser = userId.trim();
    if (record.status() == Status.SCANNED && !normalizedUser.equals(record.scannedByUserId())) {
      return Optional.empty();
    }
    if (record.status() != Status.PENDING && record.status() != Status.SCANNED) {
      return Optional.empty();
    }
    QrLoginTicketRecord updated =
        new QrLoginTicketRecord(
            record.ticket(),
            record.pollSecret(),
            randomToken(),
            Status.CONFIRMED,
            record.clientIp(),
            record.userAgent(),
            record.deviceSummary(),
            record.rememberMe(),
            normalizedUser,
            normalizedUser,
            trimOrNull(displayName, 120),
            record.createdAt(),
            record.expiresAt());
    write(updated, remaining);
    return Optional.of(updated);
  }

  /** Rejects a pending or scanned QR login ticket from the mobile client. */
  public Optional<QrLoginTicketRecord> reject(final String ticket, final String userId) {
    if (!StringUtils.hasText(userId)) {
      return Optional.empty();
    }
    QrLoginTicketRecord record = loadActive(ticket);
    if (record == null) {
      return Optional.empty();
    }
    long remaining = remainingSeconds(record.expiresAt());
    if (remaining <= 0L) {
      delete(record.ticket());
      return Optional.empty();
    }
    String normalizedUser = userId.trim();
    if (record.status() == Status.SCANNED && !normalizedUser.equals(record.scannedByUserId())) {
      return Optional.empty();
    }
    if (record.status() != Status.PENDING && record.status() != Status.SCANNED) {
      return Optional.empty();
    }
    QrLoginTicketRecord updated =
        new QrLoginTicketRecord(
            record.ticket(),
            record.pollSecret(),
            null,
            Status.REJECTED,
            record.clientIp(),
            record.userAgent(),
            record.deviceSummary(),
            record.rememberMe(),
            record.scannedByUserId(),
            null,
            record.displayName(),
            record.createdAt(),
            record.expiresAt());
    write(updated, Math.min(remaining, 30L));
    return Optional.of(updated);
  }

  /**
   * Atomically consumes a confirmed QR login ticket after verifying both browser {@code pollSecret}
   * and mobile-issued {@code exchangeToken}.
   */
  public Optional<QrLoginTicketRecord> consumeConfirmed(
      final String ticket, final String pollSecret, final String exchangeToken) {
    QrLoginTicketRecord record = loadActive(ticket);
    if (record == null) {
      return Optional.empty();
    }
    if (record.status() != Status.CONFIRMED
        || !StringUtils.hasText(record.confirmedByUserId())
        || remainingSeconds(record.expiresAt()) <= 0L
        || !constantTimeEquals(record.pollSecret(), pollSecret)
        || !constantTimeEquals(record.exchangeToken(), exchangeToken)) {
      return Optional.empty();
    }
    delete(record.ticket());
    return Optional.of(record);
  }

  private QrLoginTicketRecord loadActive(final String ticket) {
    if (cacheService == null || !StringUtils.hasText(ticket)) {
      return null;
    }
    String raw = cacheService.get(KEY_PREFIX + ticket.trim(), String.class);
    if (!StringUtils.hasText(raw)) {
      return null;
    }
    try {
      return objectMapper.readValue(raw, QrLoginTicketRecord.class);
    } catch (Exception ex) {
      return null;
    }
  }

  private void write(final QrLoginTicketRecord record, final long ttlSeconds) {
    requireCache();
    try {
      cacheService.put(
          KEY_PREFIX + record.ticket(),
          objectMapper.writeValueAsString(record),
          Math.max(1L, ttlSeconds));
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to persist QR login ticket", ex);
    }
  }

  private void delete(final String ticket) {
    if (cacheService != null && StringUtils.hasText(ticket)) {
      cacheService.delete(KEY_PREFIX + ticket.trim());
    }
  }

  private void requireCache() {
    if (cacheService == null) {
      throw new IllegalStateException("QR login ticket cache is not configured");
    }
  }

  private String randomToken() {
    byte[] bytes = new byte[TOKEN_BYTES];
    secureRandom.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private static long remainingSeconds(final Instant expiresAt) {
    if (expiresAt == null) {
      return 0L;
    }
    return Math.max(0L, Duration.between(Instant.now(), expiresAt).getSeconds());
  }

  private static boolean constantTimeEquals(final String expected, final String actual) {
    if (!StringUtils.hasText(expected) || !StringUtils.hasText(actual)) {
      return false;
    }
    return MessageDigest.isEqual(
        expected.trim().getBytes(StandardCharsets.UTF_8),
        actual.trim().getBytes(StandardCharsets.UTF_8));
  }

  private static String trimOrNull(final String value, final int maxLength) {
    if (!StringUtils.hasText(value)) {
      return null;
    }
    String trimmed = value.trim();
    return trimmed.length() <= maxLength ? trimmed : trimmed.substring(0, maxLength);
  }
}
