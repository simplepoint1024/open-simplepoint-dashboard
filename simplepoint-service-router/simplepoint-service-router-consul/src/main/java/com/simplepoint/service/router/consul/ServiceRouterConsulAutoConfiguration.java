package com.simplepoint.service.router.consul;

import com.simplepoint.service.router.metadata.RoutedServiceMetadata;
import com.simplepoint.service.router.registry.CapabilityRegistry;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.cloud.consul.serviceregistry.ConsulRegistration;
import org.springframework.cloud.consul.serviceregistry.ConsulRegistrationCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;

/**
 * Consul integration for Service Router.
 */
@AutoConfiguration
@Configuration(proxyBeanMethods = false)
@ConditionalOnClass(ConsulRegistration.class)
public class ServiceRouterConsulAutoConfiguration {

  /** Consul limits each service metadata value to 512 bytes; chunk conservatively below that. */
  static final int MAX_METADATA_VALUE_LENGTH = 480;

  /**
   * Registers routed service -> version/application mapping into Consul metadata.
   *
   * @param applicationName spring.application.name
   * @param registryProvider local capability registry provider
   * @return consul registration customizer
   */
  @Bean
  public ConsulRegistrationCustomizer serviceRouterConsulRegistrationCustomizer(
      @Value("${spring.application.name:application}") final String applicationName,
      final ObjectProvider<CapabilityRegistry> registryProvider
  ) {
    return registration -> {
      // The actual registry is authoritative, including when exports are disabled or absent.
      clearChunkedMetadata(registration.getMetadata(), ServiceRouterDiscoveryMetadata.CAPABILITIES);
      clearChunkedMetadata(registration.getMetadata(), ServiceRouterDiscoveryMetadata.MAPPINGS);
      CapabilityRegistry registry = registryProvider.getIfAvailable();
      if (registry == null) {
        return;
      }
      List<RoutedServiceMetadata> capabilities = registry.capabilities();
      putChunkedMetadata(
          registration.getMetadata(),
          ServiceRouterDiscoveryMetadata.CAPABILITIES,
          collectCapabilities(capabilities));
      putChunkedMetadata(
          registration.getMetadata(),
          ServiceRouterDiscoveryMetadata.MAPPINGS,
          collectMappings(capabilities, applicationName));
    };
  }

  private static void clearChunkedMetadata(final Map<String, String> metadata, final String baseKey) {
    String prefix = baseKey + "-";
    metadata.keySet().removeIf(key -> baseKey.equals(key) || key.startsWith(prefix));
  }

  private static void putChunkedMetadata(
      final Map<String, String> metadata,
      final String baseKey,
      final Set<String> entries
  ) {
    if (entries.isEmpty()) {
      return;
    }
    List<String> chunks = chunkEntries(entries);
    for (int index = 0; index < chunks.size(); index++) {
      String key = index == 0 ? baseKey : baseKey + "-" + index;
      metadata.put(key, chunks.get(index));
    }
  }

  private static List<String> chunkEntries(final Set<String> entries) {
    List<String> chunks = new ArrayList<>();
    StringBuilder current = new StringBuilder();
    for (String entry : entries) {
      if (current.length() > 0 && current.length() + 1 + entry.length() > MAX_METADATA_VALUE_LENGTH) {
        chunks.add(current.toString());
        current.setLength(0);
      }
      if (current.length() > 0) {
        current.append(',');
      }
      current.append(entry);
    }
    if (current.length() > 0) {
      chunks.add(current.toString());
    }
    return chunks;
  }

  private static Set<String> collectCapabilities(final List<RoutedServiceMetadata> capabilities) {
    LinkedHashSet<String> capabilityList = new LinkedHashSet<>();
    for (RoutedServiceMetadata capability : capabilities) {
      if (StringUtils.hasText(capability.name()) && StringUtils.hasText(capability.version())) {
        capabilityList.add(capability.name() + ":" + capability.version());
      }
    }
    return capabilityList;
  }

  private static Set<String> collectMappings(
      final List<RoutedServiceMetadata> capabilities,
      final String applicationName
  ) {
    LinkedHashSet<String> mappingEntries = new LinkedHashSet<>();
    for (RoutedServiceMetadata capability : capabilities) {
      if (StringUtils.hasText(capability.name()) && StringUtils.hasText(capability.version())) {
        mappingEntries.add(capability.name() + ":" + capability.version() + "=" + applicationName);
      }
    }
    return mappingEntries;
  }
}
