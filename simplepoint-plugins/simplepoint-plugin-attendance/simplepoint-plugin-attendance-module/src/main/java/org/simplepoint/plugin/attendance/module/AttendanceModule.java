package org.simplepoint.plugin.attendance.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.platform.dictionary.registration.DictionaryModuleInitializer;
import org.simplepoint.plugin.attendance.api.AttendanceAutomationPort;
import org.simplepoint.plugin.attendance.api.initialization.AttendanceDictionaries;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.service.WorkCalendarDirectory;

/** Declares the attendance module and its deployment-independent ownership. */
@ModuleMigrations
@ModuleDictionaries(AttendanceDictionaries.class)
@PlatformModule(
    id = "attendance",
    packages = {
      "org.simplepoint.plugin.attendance.api",
      "org.simplepoint.plugin.attendance.service",
      "org.simplepoint.plugin.attendance.repository",
      "org.simplepoint.plugin.attendance.module"
    },
    initializers = DictionaryModuleInitializer.class,
    provides = AttendanceAutomationPort.class,
    consumes = {
      WorkCalendarDirectory.class,
      ContactsDirectory.class,
      NotificationDeliveryService.class
    })
public final class AttendanceModule {
  private AttendanceModule() {}
}
