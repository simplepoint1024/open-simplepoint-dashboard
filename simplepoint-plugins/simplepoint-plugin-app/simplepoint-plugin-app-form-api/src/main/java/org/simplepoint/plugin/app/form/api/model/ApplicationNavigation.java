package org.simplepoint.plugin.app.form.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.simplepoint.api.locale.LocalizedText;

/** Authored tenant navigation. IDs remain stable independently from labels and placement. */
public record ApplicationNavigation(
    String tenantParentCode,
    LocalizedText name,
    List<Directory> directories,
    List<Page> pages,
    @JsonInclude(JsonInclude.Include.NON_NULL) String description) {
  /** Normalizes directory and page lists into immutable copies. */
  public ApplicationNavigation {
    directories = directories == null ? List.of() : List.copyOf(directories);
    pages = pages == null ? List.of() : List.copyOf(pages);
  }

  /** Creates navigation metadata without a description. */
  public ApplicationNavigation(
      String tenantParentCode, LocalizedText name, List<Directory> directories, List<Page> pages) {
    this(tenantParentCode, name, directories, pages, null);
  }

  /** Authored directory node within application navigation. */
  public record Directory(
      String id,
      String parentId,
      LocalizedText name,
      String icon,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer sort) {
    /** Creates a directory node without an explicit sort order. */
    public Directory(String id, String parentId, LocalizedText name, String icon) {
      this(id, parentId, name, icon, null);
    }
  }

  /** Authored page placement within application navigation. */
  public record Page(
      String id,
      String directoryId,
      LocalizedText name,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer sort) {
    /** Creates a page placement without an explicit sort order. */
    public Page(String id, String directoryId, LocalizedText name) {
      this(id, directoryId, name, null);
    }
  }
}
