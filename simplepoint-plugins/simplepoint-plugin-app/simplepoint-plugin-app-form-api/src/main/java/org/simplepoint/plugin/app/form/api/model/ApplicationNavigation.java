package org.simplepoint.plugin.app.form.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.util.List;
import org.simplepoint.api.locale.LocalizedText;

/** Authored tenant navigation. IDs remain stable independently from labels and placement. */
public record ApplicationNavigation(
    String tenantParentCode, LocalizedText name, List<Directory> directories, List<Page> pages,
    @JsonInclude(JsonInclude.Include.NON_NULL) String description) {
  public ApplicationNavigation {
    directories = directories == null ? List.of() : List.copyOf(directories);
    pages = pages == null ? List.of() : List.copyOf(pages);
  }

  public ApplicationNavigation(
      String tenantParentCode, LocalizedText name, List<Directory> directories, List<Page> pages) {
    this(tenantParentCode, name, directories, pages, null);
  }

  public record Directory(String id, String parentId, LocalizedText name, String icon,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer sort) {
    public Directory(String id, String parentId, LocalizedText name, String icon) {
      this(id, parentId, name, icon, null);
    }
  }

  public record Page(String id, String directoryId, LocalizedText name,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer sort) {
    public Page(String id, String directoryId, LocalizedText name) {
      this(id, directoryId, name, null);
    }
  }
}
