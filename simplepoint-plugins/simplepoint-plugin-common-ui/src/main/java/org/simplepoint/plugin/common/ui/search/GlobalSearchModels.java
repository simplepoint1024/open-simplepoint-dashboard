package org.simplepoint.plugin.common.ui.search;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** Request/response DTOs for the platform global unified search endpoint ({@code /common/search}). */
public final class GlobalSearchModels {

  private GlobalSearchModels() {}

  /** Supported domain categories for global unified search. */
  public enum SearchCategoryType {
    POLICY("policy"),
    ANNOUNCEMENT("announcement"),
    NEWS("news"),
    CONTACT("contact"),
    WORKFLOW("approval"),
    KNOWLEDGE("knowledge");

    private final String uiKey;

    SearchCategoryType(final String uiKey) {
      this.uiKey = uiKey;
    }

    /** Returns the canonical frontend section key expected by {@code GlobalCommandPalette}. */
    public String uiKey() {
      return uiKey;
    }

    /** Parses a case-insensitive category token or frontend alias into a canonical category type. */
    public static Optional<SearchCategoryType> parse(final @Nullable String raw) {
      if (raw == null || raw.isBlank()) {
        return Optional.empty();
      }
      String token = raw.trim().toUpperCase(Locale.ROOT);
      return switch (token) {
        case "POLICY", "POLICIES", "REGULATION", "REGULATIONS" -> Optional.of(POLICY);
        case "ANNOUNCEMENT", "ANNOUNCEMENTS", "NOTICE", "NOTICES" -> Optional.of(ANNOUNCEMENT);
        case "NEWS", "ARTICLE", "ARTICLES" -> Optional.of(NEWS);
        case "CONTACT", "CONTACTS", "MEMBER", "MEMBERS" -> Optional.of(CONTACT);
        case "WORKFLOW", "WORKFLOWS", "APPROVAL", "APPROVALS", "TODO", "TODOS", "TASK", "TASKS" ->
            Optional.of(WORKFLOW);
        case "KNOWLEDGE", "KB", "KNOWLEDGE_BASE", "KNOWLEDGE_BASES" -> Optional.of(KNOWLEDGE);
        default -> Optional.empty();
      };
    }
  }

  /** One authorized search hit returned in a category section. */
  @Schema(description = "全局统一搜索单条命中结果")
  public record GlobalSearchItem(
      String id,
      String type,
      String category,
      String title,
      @Nullable String snippet,
      String url,
      @Nullable String badge,
      @Nullable String updatedAt) {}

  /** Grouped hits for one authorized search category. */
  @Schema(description = "全局统一搜索分类分组结果")
  public record GlobalSearchCategory(
      String key, String type, int count, List<GlobalSearchItem> items) {}

  /** Top-level response returned by {@code GET /common/search}. */
  @Schema(description = "全局统一搜索聚合响应")
  public record GlobalSearchResponse(
      String query,
      int limit,
      int totalHits,
      List<String> searchedTypes,
      List<String> degradedTypes,
      List<GlobalSearchCategory> categories) {}
}
