package org.simplepoint.plugin.app.form.service;

import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDraftView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordMutationView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageQuery;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeView;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormFieldAccess;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.service.AppAiToolPort;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormRecordService;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormRuntimeService;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormService;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplication;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplicationPage;
import org.simplepoint.remoting.RemoteProvider;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * RBAC-enforcing cross-service AI tool provider for the APP module. Always re-evaluates the
 * caller's exact {@link AuthorizationContext} and strips HIDDEN/MASKED fields before returning
 * records to an LLM.
 */
@Service
@RemoteProvider
public class AppAiToolPortImpl implements AppAiToolPort {

  private final EntityManager em;
  private final ApplicationFormRuntimeService runtimeService;
  private final ApplicationFormRecordService recordService;
  private final ApplicationFormService formService;
  private final AuthorizationContextService authorizationContextService;

  public AppAiToolPortImpl(
      final EntityManager em,
      final ApplicationFormRuntimeService runtimeService,
      final ApplicationFormRecordService recordService,
      final ApplicationFormService formService,
      final AuthorizationContextService authorizationContextService) {
    this.em = em;
    this.runtimeService = runtimeService;
    this.recordService = recordService;
    this.formService = formService;
    this.authorizationContextService = authorizationContextService;
  }

  @Override
  @Transactional(readOnly = true)
  public List<Map<String, Object>> listAuthorizedPages(
      final String tenantId,
      final String userId,
      final @Nullable String contextId,
      final @Nullable String keyword,
      final int limit) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        () -> {
          AuthorizationContext ctx = requireCtx();
          int safeLimit = Math.max(1, Math.min(30, limit));
          String needle = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
          List<WorkspaceApplication> apps =
              em.createQuery(
                      "select a from WorkspaceApplication a where a.tenantId = :tid order by a.updatedAt desc",
                      WorkspaceApplication.class)
                  .setParameter("tid", tenantId)
                  .setMaxResults(100)
                  .getResultList();
          Map<String, WorkspaceApplication> appById =
              apps.stream().collect(Collectors.toMap(WorkspaceApplication::getId, a -> a, (a, b) -> a));

          List<WorkspaceApplicationPage> pages =
              em.createQuery(
                      "select p from WorkspaceApplicationPage p "
                          + "where p.tenantId = :tid and p.formId is not null and p.formVersion is not null "
                          + "order by p.updatedAt desc",
                      WorkspaceApplicationPage.class)
                  .setParameter("tid", tenantId)
                  .setMaxResults(200)
                  .getResultList();

          boolean isAdmin =
              Boolean.TRUE.equals(ctx.getIsAdministrator())
                  || AuthorizationScopeGuards.isGlobalAdministrator(ctx);

          List<Map<String, Object>> out = new ArrayList<>();
          for (WorkspaceApplicationPage page : pages) {
            if (!"PUBLISHED".equalsIgnoreCase(page.getStatus()) && !isAdmin) {
              continue;
            }
            if (!isAdmin && page.getResourceCode() != null && !page.getResourceCode().isBlank()) {
              if (ctx.getResources() == null || !ctx.getResources().contains(page.getResourceCode())) {
                continue;
              }
            }
            WorkspaceApplication app = appById.get(page.getApplicationId());
            String appName = app == null ? "" : app.getName();
            if (!needle.isEmpty()
                && !page.getName().toLowerCase(Locale.ROOT).contains(needle)
                && !appName.toLowerCase(Locale.ROOT).contains(needle)) {
              continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("applicationId", page.getApplicationId());
            item.put("applicationName", appName);
            item.put("pageId", page.getId());
            item.put("pageName", page.getName());
            item.put("formId", page.getFormId());
            item.put("formVersion", page.getFormVersion());
            item.put("status", page.getStatus());
            item.put("resourceCode", page.getResourceCode());
            out.add(item);
            if (out.size() >= safeLimit) {
              break;
            }
          }
          return out;
        });
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Object> getPageFormSchema(
      final String tenantId,
      final String userId,
      final @Nullable String contextId,
      final String applicationId,
      final String pageId) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        () -> {
          ApplicationFormRuntimeView view = runtimeService.page(applicationId, pageId);
          List<Map<String, Object>> fields = new ArrayList<>();
          if (view.document() != null && view.document().fields() != null) {
            for (ApplicationFormRuntimeFieldDefinition field : view.document().fields()) {
              if (isHiddenForRead(field)) {
                continue;
              }
              Map<String, Object> f = new LinkedHashMap<>();
              f.put("fieldId", field.fieldId());
              f.put("label", field.label());
              f.put("type", field.type() == null ? "TEXT" : field.type().name());
              f.put("required", field.submitRequired());
              if (field.choices() != null && !field.choices().isEmpty()) {
                f.put(
                    "choices",
                    field.choices().stream()
                        .map(c -> Map.of("value", c.value(), "label", c.label()))
                        .toList());
              }
              f.put(
                  "creatable",
                  field.access() == null
                      || field.access().create() != FormFieldAccess.CreateMode.HIDDEN);
              fields.add(f);
            }
          }
          Map<String, Object> result = new LinkedHashMap<>();
          result.put("applicationId", view.applicationId());
          result.put("pageId", view.pageId());
          result.put("pageName", view.pageName());
          result.put("formId", view.formId());
          result.put("formName", view.formName());
          result.put("formVersion", view.formVersion());
          result.put("fields", fields);
          return result;
        });
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Object> queryRecords(
      final String tenantId,
      final String userId,
      final @Nullable String contextId,
      final String applicationId,
      final String pageId,
      final @Nullable String keyword,
      final int limit) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        () -> {
          ApplicationFormRuntimeView runtime = runtimeService.page(applicationId, pageId);
          Map<String, String> fieldLabels = new LinkedHashMap<>();
          List<String> allowedFieldIds = new ArrayList<>();
          if (runtime.document() != null && runtime.document().fields() != null) {
            for (ApplicationFormRuntimeFieldDefinition field : runtime.document().fields()) {
              if (!isHiddenForRead(field)) {
                allowedFieldIds.add(field.fieldId());
                fieldLabels.put(field.fieldId(), field.label());
              }
            }
          }
          int safeLimit = Math.max(1, Math.min(50, limit));
          ApplicationFormRecordPageView page =
              recordService.page(
                  applicationId,
                  pageId,
                  new ApplicationFormRecordPageQuery(0, safeLimit, allowedFieldIds, null, List.of()));
          String needle = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
          List<Map<String, Object>> sanitizedRows = new ArrayList<>();
          for (ApplicationFormRecordView row : page.records()) {
            Map<String, Object> cleanValues = sanitizeRowValues(row, allowedFieldIds, fieldLabels);
            if (!needle.isEmpty()
                && !cleanValues.toString().toLowerCase(Locale.ROOT).contains(needle)) {
              continue;
            }
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("recordId", row.id());
            item.put("state", row.state() == null ? null : row.state().name());
            item.put("values", cleanValues);
            sanitizedRows.add(item);
          }
          Map<String, Object> out = new LinkedHashMap<>();
          out.put("pageName", runtime.pageName());
          out.put("formName", runtime.formName());
          out.put("total", page.total());
          out.put("returned", sanitizedRows.size());
          out.put("fieldLabels", fieldLabels);
          out.put("records", sanitizedRows);
          return out;
        });
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Object> aggregateRecords(
      final String tenantId,
      final String userId,
      final @Nullable String contextId,
      final String applicationId,
      final String pageId,
      final @Nullable String groupByFieldId,
      final @Nullable String metricFieldId) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        () -> {
          ApplicationFormRuntimeView runtime = runtimeService.page(applicationId, pageId);
          List<String> allowedFieldIds = new ArrayList<>();
          Map<String, String> labels = new LinkedHashMap<>();
          if (runtime.document() != null && runtime.document().fields() != null) {
            for (ApplicationFormRuntimeFieldDefinition field : runtime.document().fields()) {
              if (!isHiddenForRead(field)) {
                allowedFieldIds.add(field.fieldId());
                labels.put(field.fieldId(), field.label());
              }
            }
          }
          ApplicationFormRecordPageView page =
              recordService.page(
                  applicationId,
                  pageId,
                  new ApplicationFormRecordPageQuery(0, 200, allowedFieldIds, null, List.of()));

          String resolvedGroup = resolveFieldKey(groupByFieldId, labels);
          String resolvedMetric = resolveFieldKey(metricFieldId, labels);

          Map<String, Long> groupCounts = new LinkedHashMap<>();
          Map<String, BigDecimal> groupSums = new LinkedHashMap<>();
          BigDecimal grandSum = BigDecimal.ZERO;
          int numericCount = 0;

          for (ApplicationFormRecordView row : page.records()) {
            Map<String, Object> vals = row.values() == null ? Map.of() : row.values();
            String bucket = "全部";
            if (resolvedGroup != null) {
              Object raw = vals.get(resolvedGroup);
              if (row.valueLabels() != null && row.valueLabels().containsKey(resolvedGroup)) {
                bucket = row.valueLabels().get(resolvedGroup).label();
              } else {
                bucket = raw == null || String.valueOf(raw).isBlank() ? "(空)" : String.valueOf(raw);
              }
            }
            groupCounts.merge(bucket, 1L, Long::sum);
            if (resolvedMetric != null && vals.get(resolvedMetric) != null) {
              BigDecimal num = parseNumber(vals.get(resolvedMetric));
              if (num != null) {
                grandSum = grandSum.add(num);
                numericCount++;
                groupSums.merge(bucket, num, BigDecimal::add);
              }
            }
          }

          List<Map<String, Object>> buckets = new ArrayList<>();
          for (Map.Entry<String, Long> e : groupCounts.entrySet()) {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("group", e.getKey());
            b.put("count", e.getValue());
            if (groupSums.containsKey(e.getKey())) {
              BigDecimal sum = groupSums.get(e.getKey());
              b.put("sum", sum);
              b.put("avg", sum.divide(BigDecimal.valueOf(e.getValue()), 2, RoundingMode.HALF_UP));
            }
            buckets.add(b);
          }

          Map<String, Object> out = new LinkedHashMap<>();
          out.put("pageName", runtime.pageName());
          out.put("totalRecords", page.total());
          out.put("sampledRecords", page.records().size());
          out.put("groupBy", resolvedGroup == null ? null : labels.getOrDefault(resolvedGroup, resolvedGroup));
          out.put("metric", resolvedMetric == null ? null : labels.getOrDefault(resolvedMetric, resolvedMetric));
          if (numericCount > 0) {
            out.put("totalSum", grandSum);
            out.put("average", grandSum.divide(BigDecimal.valueOf(numericCount), 2, RoundingMode.HALF_UP));
          }
          out.put("buckets", buckets);
          return out;
        });
  }

  @Override
  public Map<String, Object> submitRecord(
      final String tenantId,
      final String userId,
      final @Nullable String contextId,
      final String applicationId,
      final String pageId,
      final Map<String, Object> values,
      final boolean asDraft) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        () -> {
          ApplicationFormRuntimeView runtime = runtimeService.page(applicationId, pageId);
          Map<String, Object> mappedValues = new LinkedHashMap<>();
          Map<String, String> labelToFieldId = new LinkedHashMap<>();
          if (runtime.document() != null && runtime.document().fields() != null) {
            for (ApplicationFormRuntimeFieldDefinition field : runtime.document().fields()) {
              labelToFieldId.put(field.fieldId(), field.fieldId());
              if (field.label() != null) {
                labelToFieldId.put(field.label().trim().toLowerCase(Locale.ROOT), field.fieldId());
              }
            }
          }
          if (values != null) {
            for (Map.Entry<String, Object> e : values.entrySet()) {
              if (e.getKey() == null) continue;
              String fid =
                  labelToFieldId.getOrDefault(
                      e.getKey(), labelToFieldId.get(e.getKey().trim().toLowerCase(Locale.ROOT)));
              mappedValues.put(fid != null ? fid : e.getKey(), e.getValue());
            }
          }
          ApplicationFormRecordMutationView created =
              recordService.create(
                  applicationId,
                  pageId,
                  new CreateApplicationFormRecordCommand(
                      new ApplicationFormRuntimeIdentity(runtime.formId(), runtime.formVersion()),
                      "ai-" + UUID.randomUUID(),
                      asDraft ? FormRecordState.DRAFT : FormRecordState.SUBMITTED,
                      mappedValues));
          Map<String, Object> out = new LinkedHashMap<>();
          out.put("recordId", created.recordId());
          out.put("state", created.state() == null ? null : created.state().name());
          out.put("pageName", runtime.pageName());
          out.put("formName", runtime.formName());
          return out;
        });
  }

  @Override
  @Transactional(readOnly = true)
  public Map<String, Object> getFormDesignerSummary(
      final String tenantId,
      final String userId,
      final @Nullable String contextId,
      final String applicationId,
      final String formId) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        () -> {
          ApplicationFormDraftView draft = formService.draft(applicationId, formId);
          List<Map<String, Object>> fields = new ArrayList<>();
          if (draft.document() != null && draft.document().fields() != null) {
            for (FormFieldDefinition f : draft.document().fields()) {
              Map<String, Object> row = new LinkedHashMap<>();
              row.put("fieldId", f.fieldId());
              row.put("label", f.label());
              row.put("type", f.type() == null ? "TEXT" : f.type().name());
              row.put("required", f.submitRequired());
              fields.add(row);
            }
          }
          Map<String, Object> out = new LinkedHashMap<>();
          out.put("applicationId", applicationId);
          out.put("formId", draft.formId());
          out.put("revision", draft.revision());
          out.put("fieldCount", fields.size());
          out.put("fields", fields);
          return out;
        });
  }

  private <T> T withCallerContext(
      final String tenantId,
      final String userId,
      final @Nullable String contextId,
      final Supplier<T> action) {
    AuthorizationContext existing = AuthorizationContextHolder.getContext();
    if (existing != null
        && Objects.equals(existing.getUserId(), userId)
        && Objects.equals(existing.getAttribute("X-Tenant-Id"), tenantId)) {
      return action.get();
    }
    if (tenantId == null || tenantId.isBlank() || userId == null || userId.isBlank()) {
      throw new AccessDeniedException("缺少有效的租户与用户认证上下文");
    }
    Map<String, String> attrs = new LinkedHashMap<>();
    attrs.put("X-Tenant-Id", tenantId);
    if (contextId != null && !contextId.isBlank()) {
      attrs.put("X-Context-Id", contextId);
    }
    AuthorizationContext computed =
        authorizationContextService.calculate(tenantId, userId, contextId, attrs);
    if (computed == null) {
      throw new AccessDeniedException("无法验证当前用户的应用权限上下文");
    }
    RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, computed);
    try {
      return action.get();
    } finally {
      if (existing != null) {
        RequestContextHolder.setContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, existing);
      } else {
        RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
      }
    }
  }

  private static AuthorizationContext requireCtx() {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    if (ctx == null || ctx.getUserId() == null || ctx.getUserId().isBlank()) {
      throw new AccessDeniedException("未检测到有效的认证上下文");
    }
    return ctx;
  }

  private static boolean isHiddenForRead(final ApplicationFormRuntimeFieldDefinition field) {
    if (field == null) return true;
    if (field.access() != null && field.access().edit() == FormFieldAccess.EditMode.HIDDEN) {
      return true;
    }
    return false;
  }

  private static Map<String, Object> sanitizeRowValues(
      final ApplicationFormRecordView row,
      final List<String> allowedFieldIds,
      final Map<String, String> fieldLabels) {
    Map<String, Object> out = new LinkedHashMap<>();
    Map<String, Object> raw = row.values() == null ? Map.of() : row.values();
    for (String fid : allowedFieldIds) {
      if (!raw.containsKey(fid)) continue;
      Object val = raw.get(fid);
      // Strip masked sentinel strings so masked values are never fed back for LLM inference.
      if (val instanceof String s && (s.contains("****") || "***".equals(s.trim()))) {
        continue;
      }
      String key = fieldLabels.getOrDefault(fid, fid);
      if (row.valueLabels() != null && row.valueLabels().containsKey(fid)) {
        out.put(key, row.valueLabels().get(fid).label());
      } else {
        out.put(key, val);
      }
    }
    return out;
  }

  private static @Nullable String resolveFieldKey(
      final @Nullable String input, final Map<String, String> fieldLabels) {
    if (input == null || input.isBlank()) return null;
    String trimmed = input.trim();
    if (fieldLabels.containsKey(trimmed)) return trimmed;
    for (Map.Entry<String, String> e : fieldLabels.entrySet()) {
      if (e.getValue() != null && e.getValue().equalsIgnoreCase(trimmed)) {
        return e.getKey();
      }
    }
    return null;
  }

  private static @Nullable BigDecimal parseNumber(final Object value) {
    if (value instanceof BigDecimal bd) return bd;
    if (value instanceof Number n) return BigDecimal.valueOf(n.doubleValue());
    if (value instanceof String s) {
      try {
        return new BigDecimal(s.trim().replace(",", ""));
      } catch (NumberFormatException ignored) {
        return null;
      }
    }
    return null;
  }
}
