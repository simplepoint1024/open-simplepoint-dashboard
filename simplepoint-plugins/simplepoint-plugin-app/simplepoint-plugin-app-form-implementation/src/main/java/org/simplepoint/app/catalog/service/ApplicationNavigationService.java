package org.simplepoint.app.catalog.service;

import org.simplepoint.plugin.rbac.tenant.api.service.ManagedTenantResourceService;
import org.springframework.stereotype.Service;

/** Network failures leave a durable pending command; the same configuration safely resumes it. */
@Service
public class ApplicationNavigationService {
  private final ApplicationNavigationState state;
  private final ManagedTenantResourceService resources;

  /** Creates the application navigation coordinator with local state and remote resource client. */
  public ApplicationNavigationService(
      ApplicationNavigationState state, ManagedTenantResourceService resources) {
    this.state = state;
    this.resources = resources;
  }

  /** Returns the current navigation configuration and sync status for an application. */
  public ApplicationNavigationState.View view(String id) {
    return state.view(id);
  }

  /** Persists pending navigation changes and synchronizes them to managed tenant resources. */
  public ApplicationNavigationState.View update(
      String id, ApplicationNavigationState.Update command) {
    var work = state.begin(id, command);
    try {
      resources.applyNavigation(work.command());
    } catch (RuntimeException failure) {
      throw new org.simplepoint.plugin.app.form.api.error.ApplicationFormException(
          org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode
              .NAVIGATION_SYNC_PENDING,
          "Navigation synchronization is pending",
          failure);
    }
    return state.complete(work);
  }

  /** Cancels a pending navigation synchronization or completes it if already applied remotely. */
  public ApplicationNavigationState.View cancel(
      String id, ApplicationNavigationState.Update command) {
    var work = state.begin(id, command);
    return resources.cancelNavigation(work.command())
        ? state.cancelled(work)
        : state.complete(work);
  }

  /** Candidate tenant directory entry available as a parent for application navigation. */
  public record Directory(
      String id,
      String code,
      String name,
      org.simplepoint.api.locale.LocalizedText nameLocalization) {}

  /** Paged directory lookup result for application navigation placement. */
  public record DirectoryPage(java.util.List<Directory> content, long totalElements) {}

  /** Searches available parent navigation directories for the specified application. */
  public DirectoryPage directories(String id, String keyword, int offset, int limit) {
    state.view(
        id); // Revalidate tenant and actual application editing capability before remote reads.
    var page =
        resources.navigationDirectories(
            ApplicationNavigationState.tenant(),
            ApplicationNavigationState.root(id),
            keyword,
            offset,
            limit);
    return new DirectoryPage(
        page.content().stream()
            .map(row -> new Directory(row.id(), row.code(), row.name(), row.nameLocalization()))
            .toList(),
        page.totalElements());
  }
}
