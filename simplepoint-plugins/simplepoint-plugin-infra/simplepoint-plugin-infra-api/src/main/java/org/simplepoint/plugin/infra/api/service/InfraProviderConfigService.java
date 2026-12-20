package org.simplepoint.plugin.infra.api.service;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.InfraCapabilitiesView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderAdapterDescriptor;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderCategory;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConfigView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderConnectionTestResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.SaveProviderConfigRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Manages extensible middleware provider configurations and capabilities in {@code SYSTEM} scope. */
public interface InfraProviderConfigService {

  /** Resolves server-derived infrastructure operations capabilities for the active actor. */
  InfraCapabilitiesView capabilities();

  /** Lists all known and pluggable middleware adapters (both implemented and reserved). */
  List<ProviderAdapterDescriptor> listAdapters(@Nullable ProviderCategory category);

  /** Server-paginated provider configuration table query. */
  Page<ProviderConfigView> queryProviders(Map<String, String> filters, Pageable pageable);

  /** Lists enabled provider configurations for a specific category (used by page selectors). */
  List<ProviderConfigView> listEnabledProviders(ProviderCategory category);

  /** Creates a new middleware provider configuration. */
  ProviderConfigView createProvider(SaveProviderConfigRequest request);

  /** Updates an existing middleware provider configuration by ID. */
  ProviderConfigView updateProvider(String id, SaveProviderConfigRequest request);

  /** Deletes a non-system-locked middleware provider configuration by ID. */
  void deleteProvider(String id);

  /** Executes a live connectivity test outside any database transaction. */
  ProviderConnectionTestResult testProvider(String id);
}
