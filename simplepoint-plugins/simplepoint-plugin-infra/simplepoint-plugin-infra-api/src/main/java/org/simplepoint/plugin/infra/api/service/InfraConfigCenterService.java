package org.simplepoint.plugin.infra.api.service;

import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigDiffView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigItemDetailView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigItemSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigRevisionView;
import org.simplepoint.plugin.infra.api.model.InfraModels.RefreshConfigRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.RefreshConfigResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.RollbackConfigRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.SaveConfigItemRequest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/**
 * Unified 3-dimensional ({@code namespace / group / dataId}) configuration center governance
 * service supporting syntax validation, secret masking, Diff, version history, and audited rollback.
 */
public interface InfraConfigCenterService {

  /** Server-paginated config item list for the selected provider and optional namespace/group. */
  Page<ConfigItemSummaryView> queryItems(
      @Nullable String providerCode,
      @Nullable String namespace,
      @Nullable String groupName,
      Map<String, String> filters,
      Pageable pageable);

  /** Reads a config entry detail (masking sensitive keys unless explicitly revealed with edit perm). */
  ConfigItemDetailView getItem(
      @Nullable String providerCode,
      String namespace,
      String groupName,
      String dataId,
      boolean revealSecrets);

  /** Creates or updates a config entry after syntax validation and persists a new revision. */
  ConfigItemDetailView saveItem(SaveConfigItemRequest request);

  /** Deletes a config entry and records a deletion revision in the immutable history ledger. */
  void deleteItem(
      @Nullable String providerCode,
      String namespace,
      String groupName,
      String dataId,
      String reason);

  /** Lists historical versions of a config entry descending by version number. */
  List<ConfigRevisionView> listRevisions(
      @Nullable String providerCode, String namespace, String groupName, String dataId);

  /** Computes a line-by-line diff between two historical versions of a config entry. */
  ConfigDiffView diffRevisions(
      @Nullable String providerCode,
      String namespace,
      String groupName,
      String dataId,
      long fromVersion,
      long toVersion);

  /** Rolls back a config entry to a target historical version and records an audited revision. */
  ConfigItemDetailView rollbackItem(RollbackConfigRequest request);

  /** Triggers a controlled configuration refresh notification. */
  RefreshConfigResult triggerRefresh(RefreshConfigRequest request);
}
