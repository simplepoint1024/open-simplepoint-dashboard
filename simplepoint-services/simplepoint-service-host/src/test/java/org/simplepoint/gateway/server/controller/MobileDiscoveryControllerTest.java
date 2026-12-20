/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.gateway.server.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.simplepoint.gateway.server.config.MobileGatewayProperties;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.security.oauth2.client.registration.ReactiveClientRegistrationRepository;

class MobileDiscoveryControllerTest {

  @Test
  @SuppressWarnings("unchecked")
  void discoverEmitsAppReleaseMetadataWhenConfigured() {
    MobileGatewayProperties props = new MobileGatewayProperties();
    props.getRelease().setLatestVersion("2.0.1");
    props.getRelease().setForceUpdate(false);
    props.getRelease().setReleaseNotes("Offline cache and global search");
    props.getRelease().setAndroidDownloadUrl("https://cdn.example.com/app.apk");

    ObjectProvider<ReactiveClientRegistrationRepository> registrations = mock(ObjectProvider.class);
    when(registrations.getIfAvailable()).thenReturn(null);

    MobileDiscoveryController controller = new MobileDiscoveryController(props, registrations);
    MockServerHttpRequest request = MockServerHttpRequest
        .get("https://gateway.example.com/.well-known/simplepoint-mobile")
        .build();

    ResponseEntity<Map<String, Object>> response = controller.discover(request).block();
    assertThat(response).isNotNull();
    assertThat(response.getBody()).containsKey("appRelease");
    Map<String, Object> release = (Map<String, Object>) response.getBody().get("appRelease");
    assertThat(release)
        .containsEntry("latestVersion", "2.0.1")
        .containsEntry("forceUpdate", false)
        .containsEntry("releaseNotes", "Offline cache and global search")
        .containsEntry("androidDownloadUrl", "https://cdn.example.com/app.apk")
        .doesNotContainKey("iosDownloadUrl");
    Map<String, Object> capabilities = (Map<String, Object>) response.getBody().get("capabilities");
    assertThat(capabilities)
        .containsEntry("plugins", true)
        .containsEntry("content", true)
        .containsEntry("aiAssistant", true)
        .containsEntry("globalSearch", true)
        .containsEntry("infra", true);
    Map<String, Object> endpoints = (Map<String, Object>) response.getBody().get("endpoints");
    assertThat(endpoints)
        .containsEntry("content", "/common/content")
        .containsEntry("globalSearch", "/common/search")
        .containsEntry("aiAssistant", "/ai/assistant")
        .containsEntry("infra", "/auditing/infra");
  }

  @Test
  @SuppressWarnings("unchecked")
  void discoverRespectsConfigurablePluginsCapability() {
    MobileGatewayProperties props = new MobileGatewayProperties();
    assertThat(props.getCapabilities().isPlugins()).isTrue();
    props.getCapabilities().setPlugins(false);

    ObjectProvider<ReactiveClientRegistrationRepository> registrations = mock(ObjectProvider.class);
    when(registrations.getIfAvailable()).thenReturn(null);

    MobileDiscoveryController controller = new MobileDiscoveryController(props, registrations);
    MockServerHttpRequest request = MockServerHttpRequest
        .get("https://gateway.example.com/.well-known/simplepoint-mobile")
        .build();

    ResponseEntity<Map<String, Object>> response = controller.discover(request).block();
    assertThat(response).isNotNull();
    Map<String, Object> capabilities = (Map<String, Object>) response.getBody().get("capabilities");
    assertThat(capabilities).containsEntry("plugins", false);
  }
}
