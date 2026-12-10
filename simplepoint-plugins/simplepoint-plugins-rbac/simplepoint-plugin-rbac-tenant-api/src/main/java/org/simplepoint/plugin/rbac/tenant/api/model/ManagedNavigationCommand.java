package org.simplepoint.plugin.rbac.tenant.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.simplepoint.api.locale.LocalizedText;

/** Complete, version-fenced navigation metadata. Never changes resource lifecycle or grants. */
public record ManagedNavigationCommand(
    String tenantId,
    String rootKey,
    long revision,
    String tenantParentCode,
    List<Directory> directories,
    List<Page> pages) {
  /** Normalizes null directory and page lists to immutable empty lists. */
  public ManagedNavigationCommand {
    directories = directories == null ? List.of() : List.copyOf(directories);
    pages = pages == null ? List.of() : List.copyOf(pages);
  }

  /** Managed navigation directory entry within a navigation sync command. */
  public record Directory(
      String managedKey,
      String resourceCode,
      String parentKey,
      String name,
      LocalizedText nameLocalization,
      String icon,
      int sort) {}

  /** Managed navigation page placement within a navigation sync command. */
  public record Page(
      String managedKey,
      String parentKey,
      String name,
      LocalizedText nameLocalization,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer sort) {
    /** Creates a managed navigation page without an explicit sort order. */
    public Page(String managedKey, String parentKey, String name, LocalizedText nameLocalization) {
      this(managedKey, parentKey, name, nameLocalization, null);
    }
  }
}
