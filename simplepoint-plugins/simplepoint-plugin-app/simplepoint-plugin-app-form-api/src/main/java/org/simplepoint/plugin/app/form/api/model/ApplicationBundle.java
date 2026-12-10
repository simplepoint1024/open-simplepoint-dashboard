package org.simplepoint.plugin.app.form.api.model;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.List;
import org.simplepoint.api.locale.LocalizedText;

/**
 * Versioned, business-agnostic export/import bundle protocol for workspace applications.
 *
 * <p>Bundles carry only portable authoring definitions (application metadata, localized labels,
 * logical pages, logical navigation structure, form documents, and read-only rebind advisories).
 * Tenant identifiers, actor identities, database UUIDs, published resource IDs, physical models,
 * business data, and OAuth client subscriptions are never included.
 */
public final class ApplicationBundle {

  /** Canonical bundle protocol version identifier. */
  public static final String FORMAT_VERSION = "simplepoint.app.bundle/v1";

  /** Maximum serialized bundle payload size accepted by export and import (16 MiB). */
  public static final int MAX_BUNDLE_BYTES = 16 * 1024 * 1024;

  /** Maximum number of pages permitted in one application bundle. */
  public static final int MAX_PAGES = 100;

  /** Maximum number of forms permitted in one application bundle. */
  public static final int MAX_FORMS = 100;

  /** Maximum number of navigation directories permitted in one application bundle. */
  public static final int MAX_DIRECTORIES = 99;

  /** Maximum number of read-only rebind advisory items carried in a bundle. */
  public static final int MAX_REBIND_ITEMS = 500;

  private ApplicationBundle() {}

  /** Authoring source selected when exporting an application bundle. */
  public enum ExportSource {
    DRAFT,
    PUBLISHED
  }

  /** Kind of runtime-bound dependency that must be rebound manually after publishing. */
  public enum RebindKind {
    FORM_RELATION,
    INVERSE_VIEW,
    RELATED_CALCULATION,
    EXECUTION_RULE,
    NAVIGATION_DIRECTORY
  }

  /** Scope of the target referenced by a non-portable dependency. */
  public enum TargetScope {
    SAME_APPLICATION,
    EXTERNAL_APPLICATION,
    WORKFLOW_OR_EXTERNAL
  }

  /** Complete portable application bundle envelope with canonical SHA-256 checksum. */
  public record Bundle(
      String formatVersion,
      ExportSource source,
      Instant exportedAt,
      String checksum,
      Application application,
      List<Page> pages,
      @JsonInclude(JsonInclude.Include.NON_NULL) Navigation navigation,
      List<Form> forms,
      List<RebindItem> rebindItems) {

    /** Normalizes bundle collections into immutable copies. */
    public Bundle {
      pages = pages == null ? List.of() : List.copyOf(pages);
      forms = forms == null ? List.of() : List.copyOf(forms);
      rebindItems = rebindItems == null ? List.of() : List.copyOf(rebindItems);
    }
  }

  /** Portable application header metadata stripped of tenant and runtime identifiers. */
  public record Application(
      String name,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText nameLocalization,
      @JsonInclude(JsonInclude.Include.NON_NULL) String description,
      @JsonInclude(JsonInclude.Include.NON_NULL) String icon,
      boolean navigationGroup) {}

  /** Portable logical page definition identified by a stable key instead of a database UUID. */
  public record Page(
      String pageKey,
      String kind,
      String name,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText nameLocalization,
      @JsonInclude(JsonInclude.Include.NON_NULL) String description,
      int sortOrder,
      @JsonInclude(JsonInclude.Include.NON_NULL) String formCode) {}

  /** Portable logical navigation directory tree without tenant-specific parent codes. */
  public record Navigation(List<Directory> directories, List<PagePlacement> pages) {

    /** Normalizes navigation directory and page placement lists into immutable copies. */
    public Navigation {
      directories = directories == null ? List.of() : List.copyOf(directories);
      pages = pages == null ? List.of() : List.copyOf(pages);
    }
  }

  /** Portable navigation directory node within an application bundle. */
  public record Directory(
      String key,
      @JsonInclude(JsonInclude.Include.NON_NULL) String parentKey,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText name,
      @JsonInclude(JsonInclude.Include.NON_NULL) String icon,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer sort) {}

  /** Portable placement of a logical page inside an application navigation directory. */
  public record PagePlacement(
      String pageKey,
      @JsonInclude(JsonInclude.Include.NON_NULL) String directoryKey,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText name,
      @JsonInclude(JsonInclude.Include.NON_NULL) Integer sort) {}

  /** Portable form definition carrying a sanitized, self-validating form document. */
  public record Form(
      String code,
      String name,
      @JsonInclude(JsonInclude.Include.NON_NULL) String description,
      ApplicationFormDocument document) {}

  /** Read-only portability advisory describing a runtime-bound reference requiring rebinding. */
  public record RebindItem(
      RebindKind kind,
      TargetScope scope,
      @JsonInclude(JsonInclude.Include.NON_NULL) String formCode,
      @JsonInclude(JsonInclude.Include.NON_NULL) String pageKey,
      @JsonInclude(JsonInclude.Include.NON_NULL) String itemId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String fieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String detailId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String targetFormCode,
      @JsonInclude(JsonInclude.Include.NON_NULL) String summary) {}

  /** Optional destination overrides supplied when previewing or importing a bundle. */
  public record ImportOverrides(
      @JsonInclude(JsonInclude.Include.NON_NULL) String name,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText nameLocalization,
      @JsonInclude(JsonInclude.Include.NON_NULL) String description,
      @JsonInclude(JsonInclude.Include.NON_NULL) Boolean navigationGroup) {}

  /** Command wrapping a bundle envelope and optional import overrides. */
  public record ImportCommand(
      Bundle bundle,
      @JsonInclude(JsonInclude.Include.NON_NULL) ImportOverrides overrides) {}

  /** Server-validated dry-run preview returned prior to committing an application import. */
  public record Preview(
      String formatVersion,
      ExportSource source,
      boolean checksumValid,
      String applicationName,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText applicationNameLocalization,
      int pageCount,
      int formCount,
      int navigationDirectoryCount,
      List<String> formCodes,
      List<RebindItem> rebindItems) {

    /** Normalizes preview lists into immutable copies. */
    public Preview {
      formCodes = formCodes == null ? List.of() : List.copyOf(formCodes);
      rebindItems = rebindItems == null ? List.of() : List.copyOf(rebindItems);
    }
  }

  /** Summary returned after atomically importing a bundle as a fresh draft application. */
  public record ImportResult(
      String applicationId,
      String name,
      @JsonInclude(JsonInclude.Include.NON_NULL) LocalizedText nameLocalization,
      String status,
      int pageCount,
      int formCount,
      List<RebindItem> rebindItems) {

    /** Normalizes result advisory list into an immutable copy. */
    public ImportResult {
      rebindItems = rebindItems == null ? List.of() : List.copyOf(rebindItems);
    }
  }

  /** Readiness state of one rebind item against the target imported application. */
  public enum RebindStatus {
    READY,
    ALREADY_BOUND,
    WAITING_TARGET_PUBLISH,
    MANUAL_REQUIRED
  }

  /** Request payload supplying the original portable bundle for same-application auto-rebind. */
  public record RebindCommand(Bundle bundle) {}

  /** Evaluated status of one rebind item against the target application. */
  public record RebindEntry(
      RebindKind kind,
      TargetScope scope,
      RebindStatus status,
      @JsonInclude(JsonInclude.Include.NON_NULL) String formCode,
      @JsonInclude(JsonInclude.Include.NON_NULL) String pageKey,
      @JsonInclude(JsonInclude.Include.NON_NULL) String itemId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String fieldId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String detailId,
      @JsonInclude(JsonInclude.Include.NON_NULL) String targetFormCode,
      @JsonInclude(JsonInclude.Include.NON_NULL) String summary) {}

  /** Dry-run evaluation of which bundle dependencies can be automatically rebound right now. */
  public record RebindPreview(
      String applicationId,
      int readyCount,
      int waitingCount,
      int alreadyBoundCount,
      int manualCount,
      List<RebindEntry> items) {

    /** Normalizes preview entries into an immutable copy. */
    public RebindPreview {
      items = items == null ? List.of() : List.copyOf(items);
    }
  }

  /** Summary returned after executing automatic same-application rebind operations. */
  public record RebindResult(
      String applicationId,
      int appliedCount,
      int navigationRestored,
      int relationsRestored,
      List<RebindEntry> remainingItems) {

    /** Normalizes remaining entries into an immutable copy. */
    public RebindResult {
      remainingItems = remainingItems == null ? List.of() : List.copyOf(remainingItems);
    }
  }
}
