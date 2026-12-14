/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.security.token;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.Serializable;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.cache.CacheService;

class BrowserSessionRegistryAndTicketTest {

  private static final class InMemoryCacheService implements CacheService {
    private final Map<String, Object> store = new HashMap<>();

    @Override
    public <T extends Serializable> void put(String key, T value, long ttlSeconds) {
      store.put(key, value);
    }

    @Override
    public <T extends Serializable> void put(String key, T value) {
      store.put(key, value);
    }

    @Override
    public <T extends Serializable> T get(String key, Class<T> type) {
      Object v = store.get(key);
      return type.isInstance(v) ? type.cast(v) : null;
    }

    @Override
    public <T extends Serializable> T get(String key, Class<T> type, long ttlSeconds) {
      return get(key, type);
    }

    @Override
    public <T extends Serializable> Collection<T> multipleGet(
        Collection<String> keys, Class<T> type) {
      return List.of();
    }

    @Override
    public <T extends Serializable> Map<String, T> multipleGetAsMap(
        Collection<String> keys, Class<T> type) {
      return Map.of();
    }

    @Override
    public void delete(String key) {
      store.remove(key);
    }

    @Override
    public <T extends Serializable> Collection<T> getAll(String key, Class<T> type) {
      return List.of();
    }
  }

  @Test
  void parsesMobileAndBrowserDeviceMetadata() {
    var android =
        DeviceMetadataParser.parse(
            "mobile/android/1.2.0", "Samsung SM-S9260", "Ktor", "10.0.0.5", "simplepoint-mobile");
    assertThat(android.clientType()).isEqualTo("ANDROID");
    assertThat(android.deviceName()).isEqualTo("Samsung SM-S9260");
    assertThat(android.osName()).isEqualTo("Android");
    assertThat(android.appVersion()).isEqualTo("1.2.0");

    var chrome =
        DeviceMetadataParser.parse(
            null,
            null,
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 Chrome/130.0.0.0 Safari/537.36",
            "192.168.1.20",
            "browser");
    assertThat(chrome.clientType()).isEqualTo("WEB");
    assertThat(chrome.deviceName()).isEqualTo("Chrome · macOS");
    assertThat(chrome.osName()).isEqualTo("macOS");
  }

  @Test
  void recordsListsAndImmediatelyRevokesBrowserSessions() {
    var registry = new BrowserSessionRegistry(new InMemoryCacheService());
    Instant now = Instant.now();
    registry.recordSession(
        "sess-1", "u-1", "Mozilla/5.0 (Windows NT 10.0) Chrome/130.0", "10.0.0.1", now, now.plusSeconds(3600), true);
    registry.recordSession(
        "sess-2", "u-1", "Mozilla/5.0 (Macintosh; Mac OS X) Safari/605.1", "10.0.0.2", now, now.plusSeconds(3600), false);

    assertThat(registry.listActiveSessions("u-1")).hasSize(2);
    assertThat(registry.isSessionRevoked("sess-1")).isFalse();

    // Non-owner cannot revoke another user's session
    assertThat(registry.revokeSession("u-other", "sess-1")).isFalse();
    assertThat(registry.isSessionRevoked("sess-1")).isFalse();

    // Owner revokes sess-1 immediately
    assertThat(registry.revokeSession("u-1", "sess-1")).isTrue();
    assertThat(registry.isSessionRevoked("sess-1")).isTrue();
    assertThat(registry.listActiveSessions("u-1"))
        .extracting(BrowserSessionRegistry.BrowserSessionEntry::sessionId)
        .containsExactly("sess-2");
  }

  @Test
  void externalLinkTicketIsSingleUse() {
    var store = new ExternalIdentityLinkTicketStore(new InMemoryCacheService());
    String ticket = store.issue("u-42", "github");
    assertThat(ticket).isNotBlank();

    var first = store.consume(ticket);
    assertThat(first).isPresent();
    assertThat(first.get().userId()).isEqualTo("u-42");
    assertThat(first.get().registrationId()).isEqualTo("github");

    // Second consumption must fail (strictly single-use)
    assertThat(store.consume(ticket)).isEmpty();
  }
}
