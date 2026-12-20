package org.simplepoint.scheduler.server;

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
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;

/** Modular unified scheduler center service selecting scheduler-http and its domain closure. */
@SpringBootApplication(scanBasePackageClasses = SchedulerApplication.class)
@EnablePlatformModules({"scheduler-http"})
@EnableModulePersistence
@EnableScheduling
@EnableCaching
@EnableMethodSecurity
@Import({
  SecurityAutoConfiguration.class,
  ApplicationContextProvider.class,
  SpringBeanDetailsProviderService.class
})
@EnableSpringDataWebSupport(
    pageSerializationMode = EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO)
public class SchedulerApplication {

  /** Starts the modular scheduler center. */
  public static void main(final String[] args) {
    SpringApplication.run(SchedulerApplication.class, args);
  }
}
