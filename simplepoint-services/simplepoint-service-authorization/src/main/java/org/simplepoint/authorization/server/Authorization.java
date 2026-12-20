/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 * You may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * https://www.apache.org/licenses/LICENSE-2.0
 */

package org.simplepoint.authorization.server;

import org.simplepoint.core.ApplicationContextProvider;
import org.simplepoint.core.security.SpringBeanDetailsProviderService;
import org.simplepoint.data.jpa.composition.EnableModulePersistence;
import org.simplepoint.platform.composition.spring.EnablePlatformModules;
import org.simplepoint.security.authentication.AuthenticationSecretCipher;
import org.simplepoint.security.core.configuration.SecurityAutoConfiguration;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Import;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

/** Modular authorization server host selecting the authorization HTTP and domain closure. */
@SpringBootApplication(scanBasePackageClasses = Authorization.class)
@EnablePlatformModules({"authorization-http"})
@EnableModulePersistence
@EnableMethodSecurity
@EnableCaching
@Import({
  SecurityAutoConfiguration.class,
  AuthenticationSecretCipher.class,
  ApplicationContextProvider.class,
  SpringBeanDetailsProviderService.class
})
public class Authorization {

  /** Starts the modular authorization server. */
  public static void main(final String[] args) {
    SpringApplication.run(Authorization.class, args);
  }
}
