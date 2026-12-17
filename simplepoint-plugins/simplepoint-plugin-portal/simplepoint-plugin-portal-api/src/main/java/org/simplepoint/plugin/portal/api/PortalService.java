package org.simplepoint.plugin.portal.api;

import java.util.List;
import java.util.Map;
import org.simplepoint.plugin.portal.api.PortalModels.ActivePortalBundleView;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.CreatePortalCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PagedResult;
import org.simplepoint.plugin.portal.api.PortalModels.PortalAudienceOrgOptionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalCapabilitiesView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDefinitionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalNavigationView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalParentDirectoryPage;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPersonalOverlayView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewCommand;
import org.simplepoint.plugin.portal.api.PortalModels.PortalPreviewResultView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalRevisionView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalStatus;
import org.simplepoint.plugin.portal.api.PortalModels.PortalSummaryView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalTemplateView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetDefinition;
import org.simplepoint.plugin.portal.api.PortalModels.SavePersonalOverlayCommand;
import org.simplepoint.plugin.portal.api.PortalModels.SavePortalNavigationCommand;
import org.simplepoint.plugin.portal.api.PortalModels.UpdatePortalCommand;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

/** Domain service governing enterprise portal lifecycle, runtime resolution, and personal overlays. */
public interface PortalService {

  /** Returns server-derived fine-grained portal runtime and management capabilities. */
  PortalCapabilitiesView capabilities();

  /**
   * Resolves the active portal bundle for the current authenticated user in the active workspace,
   * returning all eligible published portals ordered by {@code priority DESC, code ASC} and
   * merging the user's personal overlay strictly onto non-locked widgets.
   */
  ActivePortalBundleView activePortal(ClientType clientType, String requestedPortalId);

  /** Resolves one specific published portal for standalone menu route rendering (`/portal/view/:id`). */
  ActivePortalBundleView viewPortal(ClientType clientType, String portalId);

  /** Persists the current user's preferred portal selection for the active workspace. */
  ActivePortalBundleView savePreferredPortal(ClientType clientType, String preferredPortalId);

  /** Saves personal layout/visibility overrides for unlocked widgets of one portal. */
  PortalPersonalOverlayView savePersonalOverlay(
      String portalId, SavePersonalOverlayCommand command);

  /** Deletes the current user's personal overlay for one portal, restoring the published default. */
  void resetPersonalOverlay(String portalId);

  /** Lists all registered built-in and plugin portal widget catalog definitions. */
  List<PortalWidgetDefinition> widgetCatalog();

  /** Lists standardized enterprise portal starter templates. */
  List<PortalTemplateView> templates();

  /** Lists enabled organization nodes in the active tenant for portal audience targeting. */
  List<PortalAudienceOrgOptionView> audienceOrganizations();

  /** Lists non-deleted portal definitions in the active tenant for administration. */
  PagedResult<PortalSummaryView> listDefinitions(
      PortalStatus status, String keyword, int page, int size);

  /**
   * Queries non-deleted portal definitions in the active workspace using the standard platform
   * table query contract (column filters, dynamic sorting, and bounded pagination).
   */
  Page<PortalSummaryView> queryDefinitionsPage(Map<String, String> filters, Pageable pageable);

  /** Reads one portal definition (draft + published documents) for administration. */
  PortalDefinitionView getDefinition(String id);

  /** Creates a new portal definition in DRAFT status. */
  PortalDefinitionView createDefinition(CreatePortalCommand command);

  /** Updates a portal definition's metadata, audience, priority, or draft layout. */
  PortalDefinitionView updateDefinition(String id, UpdatePortalCommand command);

  /** Publishes the current draft document as an immutable published snapshot. */
  PortalDefinitionView publishDefinition(String id);

  /** Publishes the current draft document with an optional audit summary note. */
  default PortalDefinitionView publishDefinition(final String id, final String summary) {
    return publishDefinition(id);
  }

  /** Lists immutable published revision snapshots for a portal ordered newest first. */
  List<PortalRevisionView> listRevisions(String portalId);

  /** Restores a historical revision into the portal draft (and optionally publishes immediately). */
  PortalDefinitionView rollbackRevision(String portalId, String revisionId, boolean publish);

  /** Simulates how a portal renders for a specified role/department/client perspective. */
  PortalPreviewResultView previewDefinition(String portalId, PortalPreviewCommand command);

  /** Archives a portal definition so it is no longer served at runtime. */
  PortalDefinitionView archiveDefinition(String id);

  /** Duplicates an existing portal definition as a new DRAFT copy. */
  PortalDefinitionView duplicateDefinition(String id);

  /** Soft-deletes a portal definition and clears references to it. */
  void deleteDefinition(String id);

  /** Reads custom portal directory hierarchy and portal menu placements for the active tenant. */
  PortalNavigationView getNavigation();

  /** Persists custom portal directory tree & placements and syncs them to managed tenant resources. */
  PortalNavigationView saveNavigation(SavePortalNavigationCommand command);

  /** Searches eligible existing tenant directories usable as the parent mount for portal menus. */
  PortalParentDirectoryPage searchParentDirectories(String keyword, int offset, int limit);
}
