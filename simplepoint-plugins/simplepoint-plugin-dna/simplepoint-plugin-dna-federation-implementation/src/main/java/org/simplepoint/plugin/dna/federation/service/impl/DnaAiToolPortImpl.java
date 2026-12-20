package org.simplepoint.plugin.dna.federation.service.impl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.dna.federation.api.entity.DataAsset;
import org.simplepoint.plugin.dna.federation.api.entity.DataQualityRule;
import org.simplepoint.plugin.dna.federation.api.entity.FederationCatalog;
import org.simplepoint.plugin.dna.federation.api.entity.FederationView;
import org.simplepoint.plugin.dna.federation.api.service.DataAssetService;
import org.simplepoint.plugin.dna.federation.api.service.DataQualityRuleService;
import org.simplepoint.plugin.dna.federation.api.service.DnaAiToolPort;
import org.simplepoint.plugin.dna.federation.api.service.FederationCatalogService;
import org.simplepoint.plugin.dna.federation.api.service.FederationSqlConsoleService;
import org.simplepoint.plugin.dna.federation.api.service.FederationViewService;
import org.simplepoint.plugin.dna.federation.api.vo.FederationQueryModels.SqlConsoleRequest;
import org.simplepoint.plugin.dna.federation.api.vo.FederationQueryModels.SqlExplainResult;
import org.simplepoint.plugin.dna.federation.api.vo.FederationQueryModels.SqlQueryResult;
import org.simplepoint.remoting.RemoteProvider;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;

/**
 * RBAC-enforcing cross-service AI tool provider for DNA Federation, SQL Console, Data Assets, and
 * Data Quality. Strictly enforces read-only SQL execution and caller authorization rehydration.
 */
@Service
@RemoteProvider
public class DnaAiToolPortImpl implements DnaAiToolPort {

  private static final Pattern MUTATING_SQL =
      Pattern.compile(
          "\\b(INSERT|UPDATE|DELETE|MERGE|UPSERT|DROP|ALTER|CREATE|TRUNCATE|GRANT|REVOKE|COPY|EXECUTE|CALL)\\b",
          Pattern.CASE_INSENSITIVE);

  private final FederationCatalogService catalogService;
  private final FederationViewService viewService;
  private final DataAssetService assetService;
  private final DataQualityRuleService qualityRuleService;
  private final FederationSqlConsoleService sqlConsoleService;
  private final AuthorizationContextService authorizationContextService;

  /** Creates the DNA AI tool port with federation catalog, view, asset, quality, SQL console, and auth services. */
  public DnaAiToolPortImpl(
      final FederationCatalogService catalogService,
      final FederationViewService viewService,
      final DataAssetService assetService,
      final DataQualityRuleService qualityRuleService,
      final FederationSqlConsoleService sqlConsoleService,
      final AuthorizationContextService authorizationContextService) {
    this.catalogService = catalogService;
    this.viewService = viewService;
    this.assetService = assetService;
    this.qualityRuleService = qualityRuleService;
    this.sqlConsoleService = sqlConsoleService;
    this.authorizationContextService = authorizationContextService;
  }

  @Override
  public List<Map<String, Object>> listCatalogs(
      final @Nullable String tenantId,
      final String userId,
      final @Nullable String contextId,
      final @Nullable String keyword) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        "dna.federation.catalogs.view",
        () -> {
          String needle = normalizeNeedle(keyword);
          List<FederationCatalog> items =
              catalogService.limit(Map.of(), PageRequest.of(0, 50)).getContent();
          return items.stream()
              .filter(c -> Boolean.TRUE.equals(c.getEnabled()))
              .filter(c -> matches(needle, c.getName(), c.getCode(), c.getDescription()))
              .map(
                  c -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", c.getId());
                    row.put("code", c.getCode());
                    row.put("name", c.getName());
                    row.put("description", c.getDescription());
                    return row;
                  })
              .toList();
        });
  }

  @Override
  public List<Map<String, Object>> listViews(
      final @Nullable String tenantId,
      final String userId,
      final @Nullable String contextId,
      final @Nullable String keyword,
      final int limit) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        "dna.federation.views.view",
        () -> {
          int safeLimit = Math.max(1, Math.min(30, limit));
          String needle = normalizeNeedle(keyword);
          List<FederationView> items =
              viewService.limit(Map.of(), PageRequest.of(0, 60)).getContent();
          return items.stream()
              .filter(v -> Boolean.TRUE.equals(v.getEnabled()))
              .filter(v -> matches(needle, v.getName(), v.getCode(), v.getSchemaCode(), v.getDescription()))
              .limit(safeLimit)
              .map(
                  v -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", v.getId());
                    row.put("code", v.getCode());
                    row.put("name", v.getName());
                    row.put("schemaCode", v.getSchemaCode());
                    row.put("definitionSql", v.getDefinitionSql());
                    row.put("description", v.getDescription());
                    return row;
                  })
              .toList();
        });
  }

  @Override
  public List<Map<String, Object>> searchDataAssets(
      final @Nullable String tenantId,
      final String userId,
      final @Nullable String contextId,
      final @Nullable String keyword,
      final int limit) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        "dna.data-assets.view",
        () -> {
          int safeLimit = Math.max(1, Math.min(30, limit));
          String needle = normalizeNeedle(keyword);
          List<DataAsset> items = assetService.limit(Map.of(), PageRequest.of(0, 60)).getContent();
          return items.stream()
              .filter(a -> Boolean.TRUE.equals(a.getEnabled()))
              .filter(
                  a ->
                      matches(
                          needle,
                          a.getName(),
                          a.getCode(),
                          a.getCatalogCode(),
                          a.getTablePattern(),
                          a.getTags(),
                          a.getDescription()))
              .limit(safeLimit)
              .map(
                  a -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", a.getId());
                    row.put("code", a.getCode());
                    row.put("name", a.getName());
                    row.put("catalogCode", a.getCatalogCode());
                    row.put("schemaPattern", a.getSchemaPattern());
                    row.put("tablePattern", a.getTablePattern());
                    row.put("assetType", a.getAssetType());
                    row.put("owner", a.getOwner());
                    row.put("tags", a.getTags());
                    row.put("description", a.getDescription());
                    return row;
                  })
              .toList();
        });
  }

  @Override
  public List<Map<String, Object>> listQualityRules(
      final @Nullable String tenantId,
      final String userId,
      final @Nullable String contextId,
      final @Nullable String keyword,
      final int limit) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        "dna.data-quality.view",
        () -> {
          int safeLimit = Math.max(1, Math.min(30, limit));
          String needle = normalizeNeedle(keyword);
          List<DataQualityRule> items =
              qualityRuleService.limit(Map.of(), PageRequest.of(0, 60)).getContent();
          return items.stream()
              .filter(
                  r ->
                      matches(
                          needle,
                          r.getName(),
                          r.getCode(),
                          r.getTargetTable(),
                          r.getRuleType(),
                          r.getDescription()))
              .limit(safeLimit)
              .map(
                  r -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", r.getId());
                    row.put("code", r.getCode());
                    row.put("name", r.getName());
                    row.put("catalogName", r.getCatalogName());
                    row.put("ruleType", r.getRuleType());
                    row.put("targetTable", r.getTargetTable());
                    row.put("targetColumn", r.getTargetColumn());
                    row.put("severity", r.getSeverity());
                    row.put("lastRunStatus", r.getLastRunStatus());
                    row.put("lastRunMessage", r.getLastRunMessage());
                    row.put("lastRunAt", r.getLastRunAt());
                    row.put("enabled", r.getEnabled());
                    return row;
                  })
              .toList();
        });
  }

  @Override
  public Map<String, Object> previewReadonlySql(
      final @Nullable String tenantId,
      final String userId,
      final @Nullable String contextId,
      final String catalogCode,
      final String sql,
      final @Nullable String defaultSchema,
      final int maxRows) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        "dna.federation.sql-console.execute",
        () -> {
          if (catalogCode == null || catalogCode.isBlank()) {
            throw new IllegalArgumentException("必须指定目标数据目录编码 (catalogCode)");
          }
          String cleanSql = validateReadonlySql(sql);
          int safeMaxRows = Math.max(1, Math.min(50, maxRows <= 0 ? 20 : maxRows));
          SqlConsoleRequest req =
              new SqlConsoleRequest(catalogCode.trim(), cleanSql, defaultSchema, null, safeMaxRows);

          if (cleanSql.toUpperCase(Locale.ROOT).startsWith("EXPLAIN")) {
            SqlExplainResult explain = sqlConsoleService.explain(req);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("mode", "EXPLAIN");
            out.put("catalogCode", explain.catalogCode());
            out.put("dataSources", explain.dataSources());
            out.put("planText", explain.planText());
            out.put("pushedSqls", explain.pushedSqls());
            out.put("pushdownSummary", explain.pushdownSummary());
            return out;
          }

          SqlQueryResult res = sqlConsoleService.execute(req);
          List<String> colNames =
              res.columns() == null
                  ? List.of()
                  : res.columns().stream().map(c -> c.name()).toList();
          List<Map<String, Object>> rowMaps = new ArrayList<>();
          if (res.rows() != null) {
            for (List<Object> row : res.rows()) {
              Map<String, Object> m = new LinkedHashMap<>();
              for (int i = 0; i < colNames.size() && i < row.size(); i++) {
                m.put(colNames.get(i), row.get(i));
              }
              rowMaps.add(m);
            }
          }
          Map<String, Object> out = new LinkedHashMap<>();
          out.put("mode", "QUERY");
          out.put("catalogCode", res.catalogCode());
          out.put("sql", cleanSql);
          out.put("columns", colNames);
          out.put("rows", rowMaps);
          out.put("returnedRows", res.returnedRows());
          out.put("truncated", res.truncated());
          out.put("executionTimeMs", res.executionTimeMs());
          return out;
        });
  }

  @Override
  public Map<String, Object> createQualityRuleDraft(
      final @Nullable String tenantId,
      final String userId,
      final @Nullable String contextId,
      final Map<String, Object> payload) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        "dna.data-quality.create",
        () -> {
          if (payload == null) {
            throw new IllegalArgumentException("数据质量规则参数不能为空");
          }
          DataQualityRule rule = new DataQualityRule();
          String name = stringVal(payload.get("name"));
          if (name == null) {
            throw new IllegalArgumentException("规则名称不能为空");
          }
          String code = stringVal(payload.get("code"));
          rule.setName(name);
          rule.setCode(
              code != null
                  ? code
                  : "dq_ai_" + UUID.randomUUID().toString().substring(0, 8));
          rule.setCatalogId(stringVal(payload.get("catalogId")));
          rule.setRuleType(
              stringVal(payload.get("ruleType")) != null
                  ? stringVal(payload.get("ruleType"))
                  : "CUSTOM_SQL");
          rule.setTargetTable(stringVal(payload.get("targetTable")));
          rule.setTargetColumn(stringVal(payload.get("targetColumn")));
          String checkSql = stringVal(payload.get("checkSql"));
          if (checkSql != null) {
            rule.setCheckSql(validateReadonlySql(checkSql));
          }
          rule.setExpectedValue(stringVal(payload.get("expectedValue")));
          rule.setSeverity(
              stringVal(payload.get("severity")) != null
                  ? stringVal(payload.get("severity"))
                  : "WARNING");
          rule.setDescription(stringVal(payload.get("description")));
          // AI-generated quality rules start disabled for safe human review.
          rule.setEnabled(Boolean.FALSE);
          DataQualityRule saved = qualityRuleService.create(rule);
          Map<String, Object> out = new LinkedHashMap<>();
          out.put("id", saved.getId());
          out.put("code", saved.getCode());
          out.put("name", saved.getName());
          out.put("enabled", saved.getEnabled());
          return out;
        });
  }

  private <T> T withCallerContext(
      final @Nullable String tenantId,
      final String userId,
      final @Nullable String contextId,
      final String requiredAuthority,
      final Supplier<T> action) {
    AuthorizationContext existing = AuthorizationContextHolder.getContext();
    boolean reuse =
        existing != null
            && Objects.equals(existing.getUserId(), userId)
            && Objects.equals(existing.getAttribute("X-Tenant-Id"), tenantId);
    AuthorizationContext active = existing;
    if (!reuse) {
      if (userId == null || userId.isBlank()) {
        throw new AccessDeniedException("缺少有效的认证上下文");
      }
      Map<String, String> attrs = new LinkedHashMap<>();
      if (tenantId != null && !tenantId.isBlank()) {
        attrs.put("X-Tenant-Id", tenantId);
      }
      if (contextId != null && !contextId.isBlank()) {
        attrs.put("X-Context-Id", contextId);
      }
      active = authorizationContextService.calculate(tenantId, userId, contextId, attrs);
      if (active == null) {
        throw new AccessDeniedException("无法验证当前用户的 DNA 权限上下文");
      }
      RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, active);
    }
    try {
      boolean admin =
          Boolean.TRUE.equals(active.getIsAdministrator())
              || AuthorizationScopeGuards.isGlobalAdministrator(active);
      if (!admin
          && (active.getResources() == null || !active.getResources().contains(requiredAuthority))) {
        throw new AccessDeniedException("当前用户缺少 DNA 权限: " + requiredAuthority);
      }
      return action.get();
    } finally {
      if (!reuse) {
        if (existing != null) {
          RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, existing);
        } else {
          RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
        }
      }
    }
  }

  private static String validateReadonlySql(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      throw new IllegalArgumentException("SQL 语句不能为空");
    }
    String trimmed = raw.trim();
    while (trimmed.endsWith(";")) {
      trimmed = trimmed.substring(0, trimmed.length() - 1).trim();
    }
    if (trimmed.contains(";")) {
      throw new IllegalArgumentException("AI 只读查询仅允许单条 SQL 语句，禁止分号堆叠");
    }
    String upper = trimmed.toUpperCase(Locale.ROOT);
    if (!upper.startsWith("SELECT") && !upper.startsWith("WITH") && !upper.startsWith("EXPLAIN")) {
      throw new IllegalArgumentException("AI SQL 预览仅允许 SELECT / WITH / EXPLAIN 只读语句");
    }
    if (MUTATING_SQL.matcher(trimmed).find()) {
      throw new IllegalArgumentException("检测到潜在写操作关键字，AI SQL 预览已强制拦截");
    }
    return trimmed;
  }

  private static String normalizeNeedle(final @Nullable String keyword) {
    return keyword == null || keyword.isBlank() ? "" : keyword.trim().toLowerCase(Locale.ROOT);
  }

  private static boolean matches(final String needle, final String... fields) {
    if (needle.isEmpty()) {
      return true;
    }
    for (String f : fields) {
      if (f != null && f.toLowerCase(Locale.ROOT).contains(needle)) {
        return true;
      }
    }
    return false;
  }

  private static @Nullable String stringVal(final Object v) {
    return v == null || String.valueOf(v).isBlank() ? null : String.valueOf(v).trim();
  }
}
