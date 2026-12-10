package org.simplepoint.plugin.rbac.tenant.api.model;

import java.util.List;

/** Paginated slice of managed navigation directories. */
public record ManagedNavigationDirectoryPage(
    List<ManagedNavigationDirectory> content, long totalElements) {
  /** Copies the directory list into an immutable list. */
  public ManagedNavigationDirectoryPage {
    content = List.copyOf(content);
  }
}
