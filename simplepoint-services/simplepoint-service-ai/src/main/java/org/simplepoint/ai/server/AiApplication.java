/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.ai.server;

import org.simplepoint.core.ApplicationContextProvider;
import org.simplepoint.core.security.SpringBeanDetailsProviderService;
import org.simplepoint.data.jpa.composition.EnableModulePersistence;
import org.simplepoint.platform.composition.spring.EnablePlatformModules;
import org.simplepoint.security.core.configuration.SecurityAutoConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Import;
import org.springframework.data.web.config.EnableSpringDataWebSupport;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

/** Modular AI platform service selecting ai-http and its domain closure. */
@SpringBootApplication(scanBasePackageClasses = AiApplication.class)
@EnablePlatformModules({"ai-http"})
@EnableModulePersistence
@EnableCaching
@EnableMethodSecurity
@Import({
  SecurityAutoConfiguration.class,
  ApplicationContextProvider.class,
  SpringBeanDetailsProviderService.class
})
@EnableSpringDataWebSupport(
    pageSerializationMode = EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO)
public class AiApplication {

  /** Starts the modular AI service. */
  public static void main(final String[] args) {
    SpringApplication.run(AiApplication.class, args);
  }
}
