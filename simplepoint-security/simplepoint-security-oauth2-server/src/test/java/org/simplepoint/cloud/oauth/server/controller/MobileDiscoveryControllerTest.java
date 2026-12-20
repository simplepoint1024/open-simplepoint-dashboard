/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.cloud.oauth.server.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.cloud.oauth.server.configuration.MobileDiscoveryProperties;
import org.simplepoint.platform.composition.ModulePlan;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.server.authorization.settings.AuthorizationServerSettings;

class MobileDiscoveryControllerTest {

  @SuppressWarnings("unchecked")
  private static <T> ObjectProvider<T> providerOf(final T value) {
    ObjectProvider<T> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(value);
    when(provider.getIfAvailable(org.mockito.ArgumentMatchers.any()))
        .thenAnswer(inv -> value != null ? value : ((java.util.function.Supplier<T>) inv.getArgument(0)).get());
    return provider;
  }

  @Test
  void discoverOmitsAppReleaseWhenNotConfigured() {
    MobileDiscoveryProperties props = new MobileDiscoveryProperties();
    MobileDiscoveryController controller = new MobileDiscoveryController(
        providerOf(props),
        providerOf((AuthorizationServerSettings) null),
        providerOf((ModulePlan) null));
    MockHttpServletRequest request = new MockHttpServletRequest("GET", MobileDiscoveryController.DISCOVERY_PATH);
    request.setScheme("https");
    request.setServerName("app.example.com");
    request.setServerPort(443);

    ResponseEntity<Map<String, Object>> response = controller.discover(request);
    assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
    assertThat(response.getBody()).isNotNull();
    assertThat(response.getBody()).doesNotContainKey("appRelease");
    @SuppressWarnings("unchecked")
    Map<String, Object> endpoints = (Map<String, Object>) response.getBody().get("endpoints");
    assertThat(endpoints)
        .containsEntry("content", "/common/content")
        .containsEntry("globalSearch", "/common/search")
        .containsEntry("aiAssistant", "/ai/assistant")
        .containsEntry("infra", "/auditing/infra");
    @SuppressWarnings("unchecked")
    Map<String, Object> capabilities = (Map<String, Object>) response.getBody().get("capabilities");
    assertThat(capabilities)
        .containsEntry("content", true)
        .containsEntry("aiAssistant", true)
        .containsEntry("globalSearch", true)
        .containsEntry("infra", true);
  }

  @Test
  @SuppressWarnings("unchecked")
  void discoverEmitsAppReleaseMetadataWhenConfigured() {
    MobileDiscoveryProperties props = new MobileDiscoveryProperties();
    props.getRelease().setLatestVersion("1.2.0");
    props.getRelease().setForceUpdate(true);
    props.getRelease().setReleaseNotes("Biometric lock and QR scanner");
    props.getRelease().setAndroidDownloadUrl("https://cdn.example.com/simplepoint-1.2.0.apk");
    props.getRelease().setIosDownloadUrl("https://apps.apple.com/app/id123456");

    MobileDiscoveryController controller = new MobileDiscoveryController(
        providerOf(props),
        providerOf((AuthorizationServerSettings) null),
        providerOf((ModulePlan) null));
    MockHttpServletRequest request = new MockHttpServletRequest("GET", MobileDiscoveryController.DISCOVERY_PATH);
    request.setScheme("https");
    request.setServerName("app.example.com");
    request.setServerPort(443);

    ResponseEntity<Map<String, Object>> response = controller.discover(request);
    assertThat(response.getBody()).containsKey("appRelease");
    Map<String, Object> release = (Map<String, Object>) response.getBody().get("appRelease");
    assertThat(release)
        .containsEntry("latestVersion", "1.2.0")
        .containsEntry("forceUpdate", true)
        .containsEntry("releaseNotes", "Biometric lock and QR scanner")
        .containsEntry("androidDownloadUrl", "https://cdn.example.com/simplepoint-1.2.0.apk")
        .containsEntry("iosDownloadUrl", "https://apps.apple.com/app/id123456");
  }
}
