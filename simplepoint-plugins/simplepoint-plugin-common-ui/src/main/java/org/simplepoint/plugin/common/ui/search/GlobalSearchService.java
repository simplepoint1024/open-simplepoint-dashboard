package org.simplepoint.plugin.common.ui.search;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchCommand;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchHit;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.ScopedSearchResult;
import org.simplepoint.plugin.common.ui.search.GlobalSearchModels.GlobalSearchCategory;
import org.simplepoint.plugin.common.ui.search.GlobalSearchModels.GlobalSearchItem;
import org.simplepoint.plugin.common.ui.search.GlobalSearchModels.GlobalSearchResponse;
import org.simplepoint.plugin.common.ui.search.GlobalSearchModels.SearchCategoryType;
import org.simplepoint.plugin.contacts.api.ContactsModels.ContactMemberView;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactView;
import org.simplepoint.plugin.contacts.api.ContactsModels.PagedResult;
import org.simplepoint.plugin.contacts.api.ContactsService;
import org.simplepoint.plugin.content.api.model.ContentModels.AnnouncementView;
import org.simplepoint.plugin.content.api.model.ContentModels.ContentPageView;
import org.simplepoint.plugin.content.api.model.ContentModels.NewsView;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.simplepoint.plugin.content.api.service.ContentAnnouncementService;
import org.simplepoint.plugin.content.api.service.ContentNewsService;
import org.simplepoint.plugin.content.api.service.ContentPolicyService;
import org.simplepoint.plugin.workflow.api.service.WorkflowAiToolPort;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * Coordinates cross-domain global unified search strictly outside any database transaction,
 * enforcing the active caller's tenant, workspace scope, privacy masking, and module permissions
 * with per-category graceful degradation.
 */
@Slf4j
@Service
public class GlobalSearchService {

  static final int DEFAULT_LIMIT = 6;
  static final int MIN_LIMIT = 1;
  static final int MAX_LIMIT = 10;
  private static final int MAX_QUERY_LENGTH = 120;
  private static final int MAX_SNIPPET_LENGTH = 180;
  private static final int MAX_WORKFLOW_FETCH = 50;

  private final ObjectProvider<ContentPolicyService> policyServiceProvider;
  private final ObjectProvider<ContentAnnouncementService> announcementServiceProvider;
  private final ObjectProvider<ContentNewsService> newsServiceProvider;
  private final ObjectProvider<ContactsService> contactsServiceProvider;
  private final ObjectProvider<WorkflowAiToolPort> workflowPortProvider;
  private final ObjectProvider<AiKnowledgeSyncPort> knowledgePortProvider;

  /** Creates the unified search orchestrator backed by local services and optional RPC ports. */
  @Autowired
  public GlobalSearchService(
      final ObjectProvider<ContentPolicyService> policyServiceProvider,
      final ObjectProvider<ContentAnnouncementService> announcementServiceProvider,
      final ObjectProvider<ContentNewsService> newsServiceProvider,
      final ObjectProvider<ContactsService> contactsServiceProvider,
      final ObjectProvider<WorkflowAiToolPort> workflowPortProvider,
      final ObjectProvider<AiKnowledgeSyncPort> knowledgePortProvider) {
    this.policyServiceProvider = policyServiceProvider;
    this.announcementServiceProvider = announcementServiceProvider;
    this.newsServiceProvider = newsServiceProvider;
    this.contactsServiceProvider = contactsServiceProvider;
    this.workflowPortProvider = workflowPortProvider;
    this.knowledgePortProvider = knowledgePortProvider;
  }

  /**
   * Executes bounded cross-domain search across authorized categories for the active caller.
   *
   * @param rawQuery search keyword
   * @param rawTypes optional comma-separated category filter
   * @param rawLimit optional per-category result limit clamped to {@code [1, 10]}
   * @return grouped authorized search hits and degraded-category diagnostics
   */
  public GlobalSearchResponse search(
      final @Nullable String rawQuery,
      final @Nullable String rawTypes,
      final @Nullable Integer rawLimit) {
    ActorSnapshot actor = requireAuthenticatedActor();
    int limit = clampLimit(rawLimit);
    List<SearchCategoryType> requestedTypes = resolveRequestedTypes(rawTypes);
    String query = normalizeQuery(rawQuery);
    if (query.isEmpty() || requestedTypes.isEmpty()) {
      return new GlobalSearchResponse(
          query,
          limit,
          0,
          requestedTypes.stream().map(Enum::name).toList(),
          List.of(),
          List.of());
    }

    List<String> searchedTypes = new ArrayList<>();
    List<String> degradedTypes = new ArrayList<>();
    List<GlobalSearchCategory> categories = new ArrayList<>();
    int totalHits = 0;

    for (SearchCategoryType type : requestedTypes) {
      if (!isCategoryAuthorized(actor, type)) {
        continue;
      }
      searchedTypes.add(type.name());
      try {
        List<GlobalSearchItem> items = searchCategory(actor, type, query, limit);
        if (!items.isEmpty()) {
          categories.add(new GlobalSearchCategory(type.uiKey(), type.name(), items.size(), items));
          totalHits += items.size();
        }
      } catch (AccessDeniedException denied) {
        log.debug("Skipping unauthorized search category={} for user={}", type, actor.userId());
      } catch (RuntimeException ex) {
        log.warn(
            "Degrading search category={} due to provider error: {}",
            type,
            ex.getClass().getSimpleName());
        degradedTypes.add(type.name());
      }
    }

    return new GlobalSearchResponse(
        query,
        limit,
        totalHits,
        List.copyOf(searchedTypes),
        List.copyOf(degradedTypes),
        List.copyOf(categories));
  }

  private List<GlobalSearchItem> searchCategory(
      final ActorSnapshot actor,
      final SearchCategoryType type,
      final String query,
      final int limit) {
    return switch (type) {
      case POLICY -> searchPolicies(query, limit);
      case ANNOUNCEMENT -> searchAnnouncements(query, limit);
      case NEWS -> searchNews(query, limit);
      case CONTACT -> searchContacts(actor, query, limit);
      case WORKFLOW -> searchWorkflowTasks(actor, query, limit);
      case KNOWLEDGE -> searchKnowledge(actor, query, limit);
    };
  }

  private List<GlobalSearchItem> searchPolicies(final String query, final int limit) {
    ContentPolicyService service = available(policyServiceProvider);
    if (service == null) {
      return List.of();
    }
    PageRequest pageable = PageRequest.of(0, limit);
    ContentPageView<PolicyView> page =
        service.page(Map.of("title", query, "status", "EFFECTIVE"), pageable);
    List<PolicyView> rows = page == null || page.content() == null ? List.of() : page.content();
    if (rows.isEmpty() && !containsWhitespace(query)) {
      ContentPageView<PolicyView> byDocNo =
          service.page(Map.of("documentNumber", query, "status", "EFFECTIVE"), pageable);
      if (byDocNo != null && byDocNo.content() != null) {
        rows = byDocNo.content();
      }
    }
    List<GlobalSearchItem> items = new ArrayList<>(rows.size());
    for (PolicyView row : rows) {
      if (row == null || isBlank(row.id()) || isBlank(row.title())) {
        continue;
      }
      if (!"EFFECTIVE".equalsIgnoreCase(row.status())) {
        continue;
      }
      String snippet =
          firstNonBlank(
              trimSnippet(row.summary()),
              joinParts(row.documentNumber(), row.issuingDepartmentName()));
      String badge = firstNonBlank(row.versionLabel(), row.category());
      items.add(
          new GlobalSearchItem(
              row.id(),
              SearchCategoryType.POLICY.name(),
              SearchCategoryType.POLICY.uiKey(),
              row.title().trim(),
              snippet,
              "/content/policies?id=" + encodeQueryValue(row.id()),
              badge,
              formatInstant(firstNonNull(row.updatedAt(), row.publishedAt(), row.createdAt()))));
      if (items.size() >= limit) {
        break;
      }
    }
    return List.copyOf(items);
  }

  private List<GlobalSearchItem> searchAnnouncements(final String query, final int limit) {
    ContentAnnouncementService service = available(announcementServiceProvider);
    if (service == null) {
      return List.of();
    }
    PageRequest pageable = PageRequest.of(0, limit);
    ContentPageView<AnnouncementView> page =
        service.page(Map.of("title", query, "status", "PUBLISHED"), pageable);
    List<AnnouncementView> rows =
        page == null || page.content() == null ? List.of() : page.content();
    if (rows.isEmpty() && !containsWhitespace(query)) {
      ContentPageView<AnnouncementView> byCode =
          service.page(Map.of("code", query, "status", "PUBLISHED"), pageable);
      if (byCode != null && byCode.content() != null) {
        rows = byCode.content();
      }
    }
    List<GlobalSearchItem> items = new ArrayList<>(rows.size());
    for (AnnouncementView row : rows) {
      if (row == null || isBlank(row.id()) || isBlank(row.title())) {
        continue;
      }
      if (!"PUBLISHED".equalsIgnoreCase(row.status())) {
        continue;
      }
      String snippet =
          firstNonBlank(trimSnippet(row.summary()), joinParts(row.code(), row.publishedByName()));
      String badge = firstNonBlank(row.priority(), row.category());
      items.add(
          new GlobalSearchItem(
              row.id(),
              SearchCategoryType.ANNOUNCEMENT.name(),
              SearchCategoryType.ANNOUNCEMENT.uiKey(),
              row.title().trim(),
              snippet,
              "/content/announcements?id=" + encodeQueryValue(row.id()),
              badge,
              formatInstant(firstNonNull(row.publishAt(), row.updatedAt(), row.createdAt()))));
      if (items.size() >= limit) {
        break;
      }
    }
    return List.copyOf(items);
  }

  private List<GlobalSearchItem> searchNews(final String query, final int limit) {
    ContentNewsService service = available(newsServiceProvider);
    if (service == null) {
      return List.of();
    }
    ContentPageView<NewsView> page =
        service.page(Map.of("title", query, "status", "PUBLISHED"), PageRequest.of(0, limit));
    List<NewsView> rows = page == null || page.content() == null ? List.of() : page.content();
    List<GlobalSearchItem> items = new ArrayList<>(rows.size());
    for (NewsView row : rows) {
      if (row == null || isBlank(row.id()) || isBlank(row.title())) {
        continue;
      }
      if (!"PUBLISHED".equalsIgnoreCase(row.status())) {
        continue;
      }
      String snippet =
          firstNonBlank(
              trimSnippet(row.summary()), joinParts(row.sourceDepartmentName(), row.authorName()));
      items.add(
          new GlobalSearchItem(
              row.id(),
              SearchCategoryType.NEWS.name(),
              SearchCategoryType.NEWS.uiKey(),
              row.title().trim(),
              snippet,
              "/content/news?id=" + encodeQueryValue(row.id()),
              trimToNull(row.channel()),
              formatInstant(firstNonNull(row.publishAt(), row.updatedAt(), row.createdAt()))));
      if (items.size() >= limit) {
        break;
      }
    }
    return List.copyOf(items);
  }

  private List<GlobalSearchItem> searchContacts(
      final ActorSnapshot actor, final String query, final int limit) {
    ContactsService service = available(contactsServiceProvider);
    if (service == null) {
      return List.of();
    }
    List<GlobalSearchItem> items = new ArrayList<>(limit);
    Set<String> seenIds = new LinkedHashSet<>();

    boolean canSearchDirectory =
        actor.scopeType() == AuthorizationScopeType.TENANT
            && !isBlank(actor.tenantId())
            && actor.hasAuthority("contacts.directory.view");
    if (canSearchDirectory) {
      PagedResult<ContactMemberView> members =
          service.members(null, true, query, false, 0, limit);
      if (members != null && members.content() != null) {
        for (ContactMemberView member : members.content()) {
          if (member == null || isBlank(member.name())) {
            continue;
          }
          String memberId = firstNonBlank(member.userId(), member.name());
          if (!seenIds.add("member:" + memberId)) {
            continue;
          }
          String displayTitle = formatMemberTitle(member.name(), member.nickname());
          // Rely exclusively on non-sensitive organization metadata; phone/email stay privacy-masked.
          String snippet =
              joinParts(member.orgName(), member.jobTitle(), member.workLocation());
          String badge = member.departmentLeader() ? "部门负责人" : trimToNull(member.orgName());
          items.add(
              new GlobalSearchItem(
                  memberId,
                  SearchCategoryType.CONTACT.name(),
                  SearchCategoryType.CONTACT.uiKey(),
                  displayTitle,
                  snippet,
                  "/contacts/directory",
                  badge,
                  null));
          if (items.size() >= limit) {
            return List.copyOf(items);
          }
        }
      }
    }

    int remaining = limit - items.size();
    boolean canSearchExternal =
        remaining > 0
            && (actor.scopeType() == AuthorizationScopeType.TENANT
                || actor.scopeType() == AuthorizationScopeType.PERSONAL)
            && actor.hasAuthority("contacts.external.view");
    if (canSearchExternal) {
      PagedResult<ExternalContactView> externals =
          service.externalContacts(query, null, null, false, 0, remaining);
      if (externals != null && externals.content() != null) {
        for (ExternalContactView external : externals.content()) {
          if (external == null || isBlank(external.name())) {
            continue;
          }
          String extId = firstNonBlank(external.id(), external.name());
          if (!seenIds.add("external:" + extId)) {
            continue;
          }
          String snippet =
              joinParts(external.company(), external.department(), external.jobTitle());
          String badge =
              firstNonBlank(
                  external.groupName(),
                  external.scopeType() == null ? null : external.scopeType().name());
          String url =
              actor.scopeType() == AuthorizationScopeType.PERSONAL
                  ? "/contacts/external"
                  : "/contacts/directory";
          items.add(
              new GlobalSearchItem(
                  extId,
                  SearchCategoryType.CONTACT.name(),
                  SearchCategoryType.CONTACT.uiKey(),
                  external.name().trim(),
                  snippet,
                  url,
                  badge,
                  null));
          if (items.size() >= limit) {
            break;
          }
        }
      }
    }
    return List.copyOf(items);
  }

  private List<GlobalSearchItem> searchWorkflowTasks(
      final ActorSnapshot actor, final String query, final int limit) {
    WorkflowAiToolPort port = available(workflowPortProvider);
    if (port == null || isBlank(actor.tenantId()) || isBlank(actor.userId())) {
      return List.of();
    }
    int fetchSize = Math.min(MAX_WORKFLOW_FETCH, Math.max(20, limit * 4));
    List<Map<String, Object>> tasks =
        port.listMyPendingTasks(actor.tenantId(), actor.userId(), fetchSize);
    if (tasks == null || tasks.isEmpty()) {
      return List.of();
    }
    String needle = query.toLowerCase(Locale.ROOT);
    List<GlobalSearchItem> items = new ArrayList<>(limit);
    for (Map<String, Object> task : tasks) {
      if (task == null) {
        continue;
      }
      String title =
          firstNonBlank(
              stringValue(task.get("title")),
              stringValue(task.get("taskName")),
              stringValue(task.get("definitionName")));
      String taskName = stringValue(task.get("taskName"));
      String definitionName = stringValue(task.get("definitionName"));
      String definitionKey = stringValue(task.get("definitionKey"));
      String businessKey = stringValue(task.get("businessKey"));
      if (isBlank(title)
          || !matchesQuery(needle, title, taskName, definitionName, definitionKey, businessKey)) {
        continue;
      }
      String taskId =
          firstNonBlank(
              stringValue(task.get("taskId")),
              stringValue(task.get("processInstanceId")),
              "task-" + items.size());
      String snippet = joinParts(definitionName, taskName, businessKey);
      items.add(
          new GlobalSearchItem(
              taskId,
              SearchCategoryType.WORKFLOW.name(),
              SearchCategoryType.WORKFLOW.uiKey(),
              title,
              snippet,
              "/workflow/inbox",
              firstNonBlank(definitionName, "PENDING"),
              formatObjectInstant(task.get("createdAt"))));
      if (items.size() >= limit) {
        break;
      }
    }
    return List.copyOf(items);
  }

  private List<GlobalSearchItem> searchKnowledge(
      final ActorSnapshot actor, final String query, final int limit) {
    AiKnowledgeSyncPort port = available(knowledgePortProvider);
    if (port == null) {
      return List.of();
    }
    String scopeTenant =
        actor.scopeType() == AuthorizationScopeType.TENANT ? actor.tenantId() : null;
    ScopedSearchResult result =
        port.searchScoped(new ScopedSearchCommand(scopeTenant, null, null, query, limit));
    if (result == null || result.hits() == null || result.hits().isEmpty()) {
      return List.of();
    }
    List<GlobalSearchItem> items = new ArrayList<>(limit);
    Set<String> seenKeys = new LinkedHashSet<>();
    for (ScopedSearchHit hit : result.hits()) {
      if (hit == null || isBlank(hit.documentName())) {
        continue;
      }
      String hitId =
          (isBlank(hit.documentId()) ? hit.documentName().trim() : hit.documentId().trim())
              + ":"
              + hit.chunkIndex();
      if (!seenKeys.add(hitId)) {
        continue;
      }
      items.add(
          new GlobalSearchItem(
              hitId,
              SearchCategoryType.KNOWLEDGE.name(),
              SearchCategoryType.KNOWLEDGE.uiKey(),
              hit.documentName().trim(),
              trimSnippet(hit.content()),
              "/ai/workbench/knowledge-bases",
              trimToNull(hit.knowledgeBaseName()),
              null));
      if (items.size() >= limit) {
        break;
      }
    }
    return List.copyOf(items);
  }

  private static boolean isCategoryAuthorized(
      final ActorSnapshot actor, final SearchCategoryType type) {
    AuthorizationScopeType scope = actor.scopeType();
    return switch (type) {
      case POLICY ->
          scope != AuthorizationScopeType.PERSONAL && actor.hasAuthority("content.policies.view");
      case ANNOUNCEMENT ->
          scope != AuthorizationScopeType.PERSONAL
              && actor.hasAuthority("content.announcements.view");
      case NEWS ->
          scope != AuthorizationScopeType.PERSONAL && actor.hasAuthority("content.news.view");
      case CONTACT ->
          (scope == AuthorizationScopeType.TENANT
                  && !isBlank(actor.tenantId())
                  && actor.hasAnyAuthority("contacts.directory.view", "contacts.external.view"))
              || (scope == AuthorizationScopeType.PERSONAL
                  && actor.hasAuthority("contacts.external.view"));
      case WORKFLOW ->
          scope == AuthorizationScopeType.TENANT
              && !isBlank(actor.tenantId())
              && !isBlank(actor.userId())
              && actor.hasAnyAuthority(
                  "personal.todos.view", "workflow.center.view", "workflow.tasks.view");
      case KNOWLEDGE ->
          scope != AuthorizationScopeType.PERSONAL
              && actor.hasAnyAuthority(
                  "ai.workbench.knowledge-bases.view", "ai.workbench.knowledge-bases.retrieve");
    };
  }

  private static ActorSnapshot requireAuthenticatedActor() {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    String userId = ctx != null ? trimToNull(ctx.getUserId()) : null;
    if (userId == null && auth != null && auth.isAuthenticated()) {
      String principalName = trimToNull(auth.getName());
      if (principalName != null && !"anonymousUser".equalsIgnoreCase(principalName)) {
        userId = principalName;
      }
    }
    if (userId == null) {
      throw new AccessDeniedException("请先登录后使用全局搜索");
    }
    AuthorizationScopeType scopeType =
        ctx != null && ctx.getScopeType() != null
            ? ctx.getScopeType()
            : AuthorizationScopeType.TENANT;
    String tenantId = ctx != null ? trimToNull(ctx.getAttribute("X-Tenant-Id")) : null;
    if (scopeType == AuthorizationScopeType.SYSTEM
        || scopeType == AuthorizationScopeType.PLATFORM) {
      tenantId = null;
    }
    Set<String> authorities = new LinkedHashSet<>();
    if (ctx != null && ctx.getResources() != null) {
      authorities.addAll(ctx.getResources());
    }
    if (auth != null && auth.getAuthorities() != null) {
      for (GrantedAuthority authority : auth.getAuthorities()) {
        if (authority != null && !isBlank(authority.getAuthority())) {
          authorities.add(authority.getAuthority().trim());
        }
      }
    }
    boolean administrator =
        (ctx != null && AuthorizationScopeGuards.isGlobalAdministrator(ctx))
            || authorities.contains("ROLE_Administrator");
    return new ActorSnapshot(userId, scopeType, tenantId, administrator, Set.copyOf(authorities));
  }

  private static List<SearchCategoryType> resolveRequestedTypes(final @Nullable String rawTypes) {
    if (rawTypes == null || rawTypes.isBlank()) {
      return List.of(SearchCategoryType.values());
    }
    Set<SearchCategoryType> selected = new LinkedHashSet<>();
    for (String part : rawTypes.split(",")) {
      SearchCategoryType.parse(part).ifPresent(selected::add);
    }
    return List.copyOf(selected);
  }

  private static int clampLimit(final @Nullable Integer rawLimit) {
    if (rawLimit == null) {
      return DEFAULT_LIMIT;
    }
    return Math.max(MIN_LIMIT, Math.min(MAX_LIMIT, rawLimit));
  }

  private static String normalizeQuery(final @Nullable String rawQuery) {
    if (rawQuery == null || rawQuery.isBlank()) {
      return "";
    }
    String trimmed = rawQuery.trim();
    return trimmed.length() <= MAX_QUERY_LENGTH ? trimmed : trimmed.substring(0, MAX_QUERY_LENGTH);
  }

  private static <T> @Nullable T available(final @Nullable ObjectProvider<T> provider) {
    return provider == null ? null : provider.getIfAvailable();
  }

  private static boolean matchesQuery(final String lowerNeedle, final @Nullable String... fields) {
    if (lowerNeedle.isEmpty()) {
      return true;
    }
    StringBuilder haystack = new StringBuilder();
    for (String field : fields) {
      if (!isBlank(field)) {
        String lower = field.toLowerCase(Locale.ROOT);
        if (lower.contains(lowerNeedle)) {
          return true;
        }
        haystack.append(lower).append(' ');
      }
    }
    String combined = haystack.toString();
    if (combined.isEmpty()) {
      return false;
    }
    String[] tokens = lowerNeedle.split("[\\s,，、;；]+");
    if (tokens.length <= 1) {
      return false;
    }
    int meaningful = 0;
    for (String token : tokens) {
      if (token.isEmpty()) {
        continue;
      }
      meaningful++;
      if (!combined.contains(token)) {
        return false;
      }
    }
    return meaningful > 0;
  }

  private static String formatMemberTitle(
      final String name, final @Nullable String nickname) {
    String cleanName = name.trim();
    String cleanNick = trimToNull(nickname);
    if (cleanNick == null || cleanNick.equals(cleanName)) {
      return cleanName;
    }
    return cleanName + " (" + cleanNick + ")";
  }

  private static @Nullable String joinParts(final @Nullable String... parts) {
    StringJoiner joiner = new StringJoiner(" · ");
    for (String part : parts) {
      String trimmed = trimToNull(part);
      if (trimmed != null) {
        joiner.add(trimmed);
      }
    }
    return joiner.length() == 0 ? null : joiner.toString();
  }

  private static @Nullable String trimSnippet(final @Nullable String text) {
    String cleaned = trimToNull(text);
    if (cleaned == null) {
      return null;
    }
    String singleLine = cleaned.replaceAll("\\s+", " ");
    return singleLine.length() <= MAX_SNIPPET_LENGTH
        ? singleLine
        : singleLine.substring(0, MAX_SNIPPET_LENGTH) + "...";
  }

  private static String encodeQueryValue(final String value) {
    return URLEncoder.encode(value.trim(), StandardCharsets.UTF_8);
  }

  private static @Nullable String formatInstant(final @Nullable Instant instant) {
    return instant == null ? null : instant.toString();
  }

  private static @Nullable String formatObjectInstant(final @Nullable Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof Instant instant) {
      return instant.toString();
    }
    return trimToNull(Objects.toString(value, null));
  }

  private static @Nullable String stringValue(final @Nullable Object value) {
    return value == null ? null : trimToNull(String.valueOf(value));
  }

  private static @Nullable Instant firstNonNull(final @Nullable Instant... candidates) {
    for (Instant candidate : candidates) {
      if (candidate != null) {
        return candidate;
      }
    }
    return null;
  }

  private static @Nullable String firstNonBlank(final @Nullable String... candidates) {
    for (String candidate : candidates) {
      String trimmed = trimToNull(candidate);
      if (trimmed != null) {
        return trimmed;
      }
    }
    return null;
  }

  private static boolean containsWhitespace(final String value) {
    for (int i = 0; i < value.length(); i++) {
      if (Character.isWhitespace(value.charAt(i))) {
        return true;
      }
    }
    return false;
  }

  private static boolean isBlank(final @Nullable String value) {
    return value == null || value.isBlank();
  }

  private static @Nullable String trimToNull(final @Nullable String value) {
    return isBlank(value) ? null : value.trim();
  }

  private record ActorSnapshot(
      String userId,
      AuthorizationScopeType scopeType,
      @Nullable String tenantId,
      boolean administrator,
      Set<String> authorities) {

    boolean hasAuthority(final String authority) {
      return administrator || authorities.contains(authority);
    }

    boolean hasAnyAuthority(final String... candidates) {
      if (administrator) {
        return true;
      }
      for (String candidate : candidates) {
        if (authorities.contains(candidate)) {
          return true;
        }
      }
      return false;
    }
  }
}
