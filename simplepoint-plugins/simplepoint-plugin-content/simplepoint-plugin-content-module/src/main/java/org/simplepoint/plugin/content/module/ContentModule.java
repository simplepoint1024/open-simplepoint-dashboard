package org.simplepoint.plugin.content.module;

import org.simplepoint.platform.composition.ModuleMigrations;
import org.simplepoint.platform.composition.PlatformModule;
import org.simplepoint.platform.dictionary.ModuleDictionaries;
import org.simplepoint.platform.dictionary.registration.DictionaryModuleInitializer;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.content.api.initialization.ContentDictionaries;
import org.simplepoint.plugin.content.api.service.ContentAiToolPort;
import org.simplepoint.plugin.content.api.service.ContentLifecycleCallbackPort;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.scheduler.api.service.SchedulerControlPort;
import org.simplepoint.plugin.workflow.api.service.WorkflowAiToolPort;

/**
 * Declares the Enterprise Content & Policy Center module ({@code content}) covering Announcements,
 * Policies & Regulations (with multi-versioning & AI RAG sync), and Company News.
 */
@ModuleMigrations
@ModuleDictionaries(ContentDictionaries.class)
@PlatformModule(
    id = "content",
    packages = {
      "org.simplepoint.plugin.content.api",
      "org.simplepoint.plugin.content.service",
      "org.simplepoint.plugin.content.repository",
      "org.simplepoint.plugin.content.module"
    },
    initializers = DictionaryModuleInitializer.class,
    provides = {ContentAiToolPort.class, ContentLifecycleCallbackPort.class},
    consumes = {
      ContactsDirectory.class,
      NotificationDeliveryService.class,
      AiKnowledgeSyncPort.class,
      SchedulerControlPort.class,
      WorkflowAiToolPort.class
    })
public final class ContentModule {

  private ContentModule() {}
}
