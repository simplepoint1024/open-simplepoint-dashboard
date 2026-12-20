package org.simplepoint.plugin.scheduler.config;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.platform.dictionary.registration.DictionaryModuleInitializer;
import org.simplepoint.plugin.app.form.api.service.AppFormScheduleCallbackPort;
import org.simplepoint.plugin.content.api.service.ContentLifecycleCallbackPort;
import org.simplepoint.plugin.invoice.api.service.InvoicePatrolCallbackPort;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.rbac.tenant.api.service.AuditIdentityDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;
import org.simplepoint.plugin.scheduler.api.initialization.SchedulerDictionaries;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

/** Declares the independent unified scheduler module, owned storage migrations, and contracts. */
@ModuleMigrations
@ModuleDictionaries(SchedulerDictionaries.class)
@PlatformModule(
    id = "scheduler",
    packages = "org.simplepoint.plugin.scheduler",
    initializers = DictionaryModuleInitializer.class,
    provides = SchedulerControlPort.class,
    consumes = {
      WorkCalendarDirectory.class,
      NotificationDeliveryService.class,
      AppFormScheduleCallbackPort.class,
      InvoicePatrolCallbackPort.class,
      ContentLifecycleCallbackPort.class,
      AuditIdentityDirectory.class
    })
@EnableConfigurationProperties(SchedulerProperties.class)
@Configuration(proxyBeanMethods = false)
public class SchedulerModuleConfiguration {}
