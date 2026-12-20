package org.simplepoint.plugin.app.form.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormDraftView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordMutationView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageQuery;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeDetailDefinition;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormSubmissionView;
import org.simplepoint.plugin.app.form.api.model.CreateApplicationFormRecordCommand;
import org.simplepoint.plugin.app.form.api.model.FormEventSubscription;
import org.simplepoint.plugin.app.form.api.model.FormFieldAccess;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormRecordState;
import org.simplepoint.plugin.app.form.api.model.SubmitApplicationFormCommand;
import org.simplepoint.plugin.app.form.api.service.AppAiToolPort;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormRecordService;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormRuntimeService;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormService;
import org.simplepoint.plugin.app.form.entity.FormEventSubscriptionEntity;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplication;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplicationPage;
import org.simplepoint.remoting.RemoteProvider;
import org.simplepoint.security.context.AuthorizationContextService;
import org.springframework.beans.factory.annotation.Autowired;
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
  private static final String EXT_PREFIX = "ext:";
  private static final String PAGE_PREFIX = "page:";
  private static final int MAX_EXTERNAL_DETAIL_ROWS = 40;
  private static final Set<String> PAGE_CONTROL_KEYS =
      Set.of("title", "asDraft", "definitionId", "definitionVersion");
  private static final ObjectMapper FALLBACK_MAPPER = new ObjectMapper().findAndRegisterModules();

  private final EntityManager em;
  private final ApplicationFormRuntimeService runtimeService;
  private final ApplicationFormRecordService recordService;
  private final ApplicationFormService formService;
  private final AuthorizationContextService authorizationContextService;
  private final @Nullable ApplicationFormSubmissionService submissionService;
  private final @Nullable FormSubmissionCodec submissionCodec;

  /** Creates the APP AI tool port with entity manager, form runtime/record/designer services, and auth context service. */
  public AppAiToolPortImpl(
      final EntityManager em,
      final ApplicationFormRuntimeService runtimeService,
      final ApplicationFormRecordService recordService,
      final ApplicationFormService formService,
      final AuthorizationContextService authorizationContextService) {
    this(em, runtimeService, recordService, formService, authorizationContextService, null, null);
  }

  /** Creates the APP AI tool port with optional workflow submission and external-grant codec support. */
  @Autowired
  public AppAiToolPortImpl(
      final EntityManager em,
      final ApplicationFormRuntimeService runtimeService,
      final ApplicationFormRecordService recordService,
      final ApplicationFormService formService,
      final AuthorizationContextService authorizationContextService,
      @Autowired(required = false) @Nullable final ApplicationFormSubmissionService submissionService,
      @Autowired(required = false) @Nullable final FormSubmissionCodec submissionCodec) {
    this.em = em;
    this.runtimeService = runtimeService;
    this.recordService = recordService;
    this.formService = formService;
    this.authorizationContextService = authorizationContextService;
    this.submissionService = submissionService;
    this.submissionCodec = submissionCodec;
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
              if (e.getKey() == null) {
                continue;
              }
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

  @Override
  @Transactional(readOnly = true)
  public List<Map<String, Object>> listExternalActions(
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
          boolean isAdmin =
              Boolean.TRUE.equals(ctx.getIsAdministrator())
                  || AuthorizationScopeGuards.isGlobalAdministrator(ctx);

          List<WorkspaceApplication> apps =
              em.createQuery(
                      "select a from WorkspaceApplication a where a.tenantId = :tid order by a.updatedAt desc",
                      WorkspaceApplication.class)
                  .setParameter("tid", tenantId)
                  .setMaxResults(100)
                  .getResultList();
          Map<String, WorkspaceApplication> appById =
              apps.stream()
                  .collect(Collectors.toMap(WorkspaceApplication::getId, a -> a, (a, b) -> a));

          List<WorkspaceApplicationPage> pages =
              em.createQuery(
                      "select p from WorkspaceApplicationPage p "
                          + "where p.tenantId = :tid and p.formId is not null and p.formVersion is not null "
                          + "order by p.updatedAt desc",
                      WorkspaceApplicationPage.class)
                  .setParameter("tid", tenantId)
                  .setMaxResults(200)
                  .getResultList();

          Map<String, WorkspaceApplicationPage> authorizedPages = new LinkedHashMap<>();
          for (WorkspaceApplicationPage page : pages) {
            if (!"PUBLISHED".equalsIgnoreCase(page.getStatus())) {
              continue;
            }
            if (!isAdmin && page.getResourceCode() != null && !page.getResourceCode().isBlank()) {
              if (ctx.getResources() == null
                  || !ctx.getResources().contains(page.getResourceCode())) {
                continue;
              }
            }
            authorizedPages.put(page.getId(), page);
          }

          Map<String, ApplicationFormRuntimeView> runtimeCache = new HashMap<>();
          List<Map<String, Object>> out = new ArrayList<>();

          List<FormEventSubscriptionEntity> subscriptions =
              em.createQuery(
                      "select s from FormEventSubscriptionEntity s "
                          + "where s.tenantId = :tid and s.grantJson is not null "
                          + "order by s.changedAt desc",
                      FormEventSubscriptionEntity.class)
                  .setParameter("tid", tenantId)
                  .setMaxResults(200)
                  .getResultList();

          for (FormEventSubscriptionEntity sub : subscriptions) {
            if (out.size() >= safeLimit) {
              break;
            }
            WorkspaceApplicationPage page = authorizedPages.get(sub.getPageId());
            if (page == null
                || !Objects.equals(sub.getApplicationId(), page.getApplicationId())
                || !Objects.equals(sub.getFormId(), page.getFormId())
                || !Objects.equals(sub.getFormVersion(), page.getFormVersion())) {
              continue;
            }
            FormEventSubscriptionStore.Authority authority = decodeAuthority(sub.getGrantJson());
            if (authority == null
                || authority.inbound() == null
                || authority.inbound().invocation() == null) {
              continue;
            }
            FormEventSubscription.Invocation invocation = authority.inbound().invocation();
            ApplicationFormRuntimeView runtime =
                resolveRuntimeCached(runtimeCache, page.getApplicationId(), page.getId());
            if (runtime == null || !canExecuteExternalAction(runtime, invocation.action())) {
              continue;
            }
            WorkspaceApplication app = appById.get(page.getApplicationId());
            String appName = app == null ? "" : app.getName();
            String actionKey = EXT_PREFIX + sub.getId();
            if (!matchesNeedle(
                needle,
                actionKey,
                sub.getClientId(),
                page.getName(),
                appName,
                invocation.action().name(),
                invocation.definitionId())) {
              continue;
            }
            out.add(buildExternalSubscriptionDescriptor(actionKey, sub, page, appName, runtime, invocation));
          }

          for (WorkspaceApplicationPage page : authorizedPages.values()) {
            if (out.size() >= safeLimit) {
              break;
            }
            ApplicationFormRuntimeView runtime =
                resolveRuntimeCached(runtimeCache, page.getApplicationId(), page.getId());
            if (runtime == null
                || runtime.capabilities() == null
                || (!runtime.capabilities().canCreate()
                    && !runtime.capabilities().canStartProcess())) {
              continue;
            }
            WorkspaceApplication app = appById.get(page.getApplicationId());
            String appName = app == null ? "" : app.getName();
            String actionKey = PAGE_PREFIX + page.getApplicationId() + ":" + page.getId() + ":submit";
            if (!matchesNeedle(
                needle, actionKey, page.getName(), appName, page.getResourceCode())) {
              continue;
            }
            out.add(buildPublishedPageActionDescriptor(actionKey, page, appName, runtime));
          }

          return out;
        });
  }

  @Override
  public Map<String, Object> invokeExternalAction(
      final String tenantId,
      final String userId,
      final @Nullable String contextId,
      final String actionKey,
      final Map<String, Object> payload) {
    return withCallerContext(
        tenantId,
        userId,
        contextId,
        () -> {
          requireCtx();
          if (actionKey == null || actionKey.isBlank() || actionKey.length() > 200) {
            throw new ApplicationFormException(
                ApplicationFormErrorCode.RECORD_INVALID, "Invalid external action key");
          }
          String trimmedKey = actionKey.trim();
          Map<String, Object> safePayload = payload == null ? Map.of() : payload;
          if (trimmedKey.startsWith(EXT_PREFIX) || trimmedKey.matches("[a-f0-9]{64}")) {
            String subId =
                trimmedKey.startsWith(EXT_PREFIX)
                    ? trimmedKey.substring(EXT_PREFIX.length())
                    : trimmedKey;
            return invokeSubscriptionAction(tenantId, subId, safePayload);
          }
          if (trimmedKey.startsWith(PAGE_PREFIX)) {
            return invokePublishedPageAction(trimmedKey, safePayload);
          }
          throw new ApplicationFormException(
              ApplicationFormErrorCode.RECORD_INVALID, "Unsupported external action key format");
        });
  }

  private Map<String, Object> invokeSubscriptionAction(
      final String tenantId, final String subId, final Map<String, Object> payload) {
    if (!subId.matches("[a-f0-9]{64}")) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_INVALID, "Invalid external action subscription identity");
    }
    FormEventSubscriptionEntity sub = em.find(FormEventSubscriptionEntity.class, subId);
    if (sub == null
        || !tenantId.equals(sub.getTenantId())
        || sub.getGrantJson() == null) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "External form action is unavailable in this tenant");
    }
    FormEventSubscriptionStore.Authority authority = decodeAuthority(sub.getGrantJson());
    if (authority == null
        || authority.inbound() == null
        || authority.inbound().invocation() == null) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "External form action does not allow inbound execution");
    }
    WorkspaceApplicationPage page = em.find(WorkspaceApplicationPage.class, sub.getPageId());
    if (page == null
        || !tenantId.equals(page.getTenantId())
        || !"PUBLISHED".equalsIgnoreCase(page.getStatus())) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "Target form page is not published");
    }
    ApplicationFormRuntimeView runtime =
        runtimeService.page(sub.getApplicationId(), sub.getPageId());
    if (!Objects.equals(sub.getFormId(), runtime.formId())
        || sub.getFormVersion() != runtime.formVersion()) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "External form action grant does not match the active published form version");
    }
    FormEventSubscription.Invocation invocation = authority.inbound().invocation();
    boolean isSubmit = invocation.action() == FormEventSubscription.Action.SUBMIT;
    if (runtime.capabilities() == null
        || (isSubmit ? !runtime.capabilities().canStartProcess() : !runtime.capabilities().canCreate())) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "Current user lacks authority to invoke this external form action");
    }

    Map<String, Object> inputValues = extractActionInputValues(payload, invocation.fields());
    Map<String, Object> mappedValues = mapExternalActionPayload(runtime, invocation, inputValues);
    ApplicationFormRuntimeIdentity identity =
        new ApplicationFormRuntimeIdentity(runtime.formId(), runtime.formVersion());
    String idempotencyKey = "ai-ext-" + UUID.randomUUID();
    String canonicalKey = EXT_PREFIX + subId;

    if (isSubmit) {
      if (submissionService == null) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
            "Workflow submission service is unavailable");
      }
      String title = resolveSubmissionTitle(payload, runtime.pageName());
      ApplicationFormSubmissionView submitted =
          submissionService.submit(
              sub.getApplicationId(),
              sub.getPageId(),
              new SubmitApplicationFormCommand(
                  identity,
                  idempotencyKey,
                  null,
                  null,
                  invocation.definitionId(),
                  invocation.definitionVersion(),
                  null,
                  title,
                  mappedValues,
                  Map.of(),
                  null));
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("actionKey", canonicalKey);
      out.put("source", "EXTERNAL_ACTION");
      out.put("actionType", invocation.action().name());
      out.put("status", submitted.status());
      out.put("submissionId", submitted.id());
      out.put("recordId", submitted.recordId());
      out.put("processInstanceId", submitted.processInstanceId());
      out.put("applicationId", runtime.applicationId());
      out.put("pageId", runtime.pageId());
      out.put("pageName", runtime.pageName());
      out.put("formName", runtime.formName());
      return out;
    }

    ApplicationFormRecordMutationView created =
        recordService.create(
            sub.getApplicationId(),
            sub.getPageId(),
            new CreateApplicationFormRecordCommand(
                identity, idempotencyKey, FormRecordState.DRAFT, mappedValues));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("actionKey", canonicalKey);
    out.put("source", "EXTERNAL_ACTION");
    out.put("actionType", invocation.action().name());
    out.put("status", "CREATED");
    out.put("recordId", created.recordId());
    out.put("recordState", created.state() == null ? null : created.state().name());
    out.put("applicationId", runtime.applicationId());
    out.put("pageId", runtime.pageId());
    out.put("pageName", runtime.pageName());
    out.put("formName", runtime.formName());
    return out;
  }

  private Map<String, Object> invokePublishedPageAction(
      final String actionKey, final Map<String, Object> payload) {
    String remainder = actionKey.substring(PAGE_PREFIX.length());
    String[] parts = remainder.split(":", -1);
    if (parts.length < 2 || parts.length > 3 || parts[0].isBlank() || parts[1].isBlank()) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_INVALID,
          "Page action key must match page:<applicationId>:<pageId>[:mode]");
    }
    String applicationId = parts[0];
    String pageId = parts[1];
    String mode =
        parts.length == 3 && !parts[2].isBlank()
            ? parts[2].trim().toLowerCase(Locale.ROOT)
            : "submit";
    if (!Set.of("create_draft", "submit", "submit_workflow").contains(mode)) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RECORD_INVALID, "Unsupported page action mode: " + mode);
    }
    ApplicationFormRuntimeView runtime = runtimeService.page(applicationId, pageId);
    if ("submit_workflow".equals(mode)) {
      if (runtime.capabilities() == null || !runtime.capabilities().canStartProcess()) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
            "Current user lacks authority to start workflow submissions on this page");
      }
      if (submissionService == null) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RUNTIME_UNAVAILABLE,
            "Workflow submission service is unavailable");
      }
      Map<String, Object> mappedValues = mapCreatablePageValues(runtime, extractPageValues(payload));
      ApplicationFormRuntimeIdentity identity =
          new ApplicationFormRuntimeIdentity(runtime.formId(), runtime.formVersion());
      String definitionId = asNonBlankString(payload.get("definitionId"));
      Integer definitionVersion = asPositiveInt(payload.get("definitionVersion"));
      if (definitionId == null || definitionVersion == null) {
        var defs = submissionService.definitions(applicationId, pageId, null, 0, 1);
        if (defs == null || defs.content() == null || defs.content().isEmpty()) {
          throw new ApplicationFormException(
              ApplicationFormErrorCode.RECORD_INVALID,
              "No published workflow definition is bound to this page");
        }
        var first = defs.content().getFirst();
        definitionId = first.id();
        definitionVersion = first.version();
      }
      String title = resolveSubmissionTitle(payload, runtime.pageName());
      ApplicationFormSubmissionView submitted =
          submissionService.submit(
              applicationId,
              pageId,
              new SubmitApplicationFormCommand(
                  identity,
                  "ai-act-" + UUID.randomUUID(),
                  null,
                  null,
                  definitionId,
                  definitionVersion,
                  null,
                  title,
                  mappedValues,
                  Map.of(),
                  null));
      Map<String, Object> out = new LinkedHashMap<>();
      out.put("actionKey", actionKey);
      out.put("source", "PUBLISHED_PAGE");
      out.put("actionType", "SUBMIT_WORKFLOW");
      out.put("status", submitted.status());
      out.put("submissionId", submitted.id());
      out.put("recordId", submitted.recordId());
      out.put("processInstanceId", submitted.processInstanceId());
      out.put("applicationId", runtime.applicationId());
      out.put("pageId", runtime.pageId());
      out.put("pageName", runtime.pageName());
      out.put("formName", runtime.formName());
      return out;
    }

    if (runtime.capabilities() == null || !runtime.capabilities().canCreate()) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "Current user lacks create authority on this page");
    }
    Map<String, Object> mappedValues = mapCreatablePageValues(runtime, extractPageValues(payload));
    ApplicationFormRuntimeIdentity identity =
        new ApplicationFormRuntimeIdentity(runtime.formId(), runtime.formVersion());
    boolean asDraft = "create_draft".equals(mode) || Boolean.TRUE.equals(payload.get("asDraft"));
    ApplicationFormRecordMutationView created =
        recordService.create(
            applicationId,
            pageId,
            new CreateApplicationFormRecordCommand(
                identity,
                "ai-act-" + UUID.randomUUID(),
                asDraft ? FormRecordState.DRAFT : FormRecordState.SUBMITTED,
                mappedValues));
    Map<String, Object> out = new LinkedHashMap<>();
    out.put("actionKey", actionKey);
    out.put("source", "PUBLISHED_PAGE");
    out.put("actionType", asDraft ? "CREATE_DRAFT" : "SUBMIT");
    out.put("status", asDraft ? "CREATED" : "SUBMITTED");
    out.put("recordId", created.recordId());
    out.put("recordState", created.state() == null ? null : created.state().name());
    out.put("applicationId", runtime.applicationId());
    out.put("pageId", runtime.pageId());
    out.put("pageName", runtime.pageName());
    out.put("formName", runtime.formName());
    return out;
  }

  private @Nullable ApplicationFormRuntimeView resolveRuntimeCached(
      final Map<String, ApplicationFormRuntimeView> cache,
      final String applicationId,
      final String pageId) {
    if (cache.containsKey(pageId)) {
      return cache.get(pageId);
    }
    try {
      ApplicationFormRuntimeView view = runtimeService.page(applicationId, pageId);
      cache.put(pageId, view);
      return view;
    } catch (ApplicationFormException | AccessDeniedException denied) {
      cache.put(pageId, null);
      return null;
    }
  }

  private boolean canExecuteExternalAction(
      final ApplicationFormRuntimeView runtime, final FormEventSubscription.Action action) {
    if (runtime.capabilities() == null || action == null) {
      return false;
    }
    return switch (action) {
      case CREATE_DRAFT -> runtime.capabilities().canCreate();
      case SUBMIT -> runtime.capabilities().canStartProcess() && submissionService != null;
    };
  }

  private FormEventSubscriptionStore.@Nullable Authority decodeAuthority(final String grantJson) {
    if (grantJson == null || grantJson.isBlank()) {
      return null;
    }
    try {
      if (submissionCodec != null) {
        return submissionCodec.read(grantJson, FormEventSubscriptionStore.Authority.class);
      }
      return FALLBACK_MAPPER.readValue(grantJson, FormEventSubscriptionStore.Authority.class);
    } catch (RuntimeException | java.io.IOException failure) {
      return null;
    }
  }

  private static Map<String, Object> buildExternalSubscriptionDescriptor(
      final String actionKey,
      final FormEventSubscriptionEntity sub,
      final WorkspaceApplicationPage page,
      final String appName,
      final ApplicationFormRuntimeView runtime,
      final FormEventSubscription.Invocation invocation) {
    Map<String, ApplicationFormRuntimeFieldDefinition> visibleFields = new LinkedHashMap<>();
    if (runtime.document() != null && runtime.document().fields() != null) {
      for (ApplicationFormRuntimeFieldDefinition field : runtime.document().fields()) {
        if (!isHiddenForRead(field)) {
          visibleFields.put(field.fieldId(), field);
        }
      }
    }
    List<Map<String, Object>> inputFields = new ArrayList<>();
    for (Map.Entry<String, String> entry : invocation.fields().entrySet()) {
      ApplicationFormRuntimeFieldDefinition field = visibleFields.get(entry.getValue());
      if (field == null || !isCreatableField(field)) {
        continue;
      }
      Map<String, Object> f = new LinkedHashMap<>();
      f.put("alias", entry.getKey());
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
      inputFields.add(f);
    }
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("actionKey", actionKey);
    item.put("source", "EXTERNAL_ACTION");
    item.put("actionType", invocation.action().name());
    item.put("clientId", sub.getClientId());
    item.put("subscriptionId", sub.getId());
    item.put("applicationId", page.getApplicationId());
    item.put("applicationName", appName);
    item.put("pageId", page.getId());
    item.put("pageName", page.getName());
    item.put("formId", page.getFormId());
    item.put("formVersion", page.getFormVersion());
    if (invocation.definitionId() != null) {
      item.put("definitionId", invocation.definitionId());
      item.put("definitionVersion", invocation.definitionVersion());
    }
    item.put("titleRequired", invocation.action() == FormEventSubscription.Action.SUBMIT);
    item.put("inputFields", inputFields);
    if (!invocation.details().isEmpty()) {
      List<Map<String, Object>> details = new ArrayList<>();
      for (Map.Entry<String, FormEventSubscription.DetailInput> detailEntry :
          invocation.details().entrySet()) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("alias", detailEntry.getKey());
        d.put("detailId", detailEntry.getValue().detailId());
        d.put("fieldAliases", List.copyOf(detailEntry.getValue().fields().keySet()));
        details.add(d);
      }
      item.put("detailInputs", details);
    }
    return item;
  }

  private Map<String, Object> buildPublishedPageActionDescriptor(
      final String actionKey,
      final WorkspaceApplicationPage page,
      final String appName,
      final ApplicationFormRuntimeView runtime) {
    List<Map<String, Object>> inputFields = new ArrayList<>();
    if (runtime.document() != null && runtime.document().fields() != null) {
      for (ApplicationFormRuntimeFieldDefinition field : runtime.document().fields()) {
        if (isHiddenForRead(field) || !isCreatableField(field)) {
          continue;
        }
        Map<String, Object> f = new LinkedHashMap<>();
        f.put("alias", field.fieldId());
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
        inputFields.add(f);
      }
    }
    Map<String, Object> item = new LinkedHashMap<>();
    item.put("actionKey", actionKey);
    item.put("source", "PUBLISHED_PAGE");
    item.put("actionType", "SUBMIT");
    item.put("applicationId", page.getApplicationId());
    item.put("applicationName", appName);
    item.put("pageId", page.getId());
    item.put("pageName", page.getName());
    item.put("formId", page.getFormId());
    item.put("formVersion", page.getFormVersion());
    item.put("supportsDraft", runtime.capabilities() != null && runtime.capabilities().canCreate());
    item.put(
        "supportsWorkflowSubmit",
        runtime.capabilities() != null
            && runtime.capabilities().canStartProcess()
            && submissionService != null);
    item.put("inputFields", inputFields);
    return item;
  }

  private static Map<String, Object> extractActionInputValues(
      final Map<String, Object> payload, final Map<String, String> fieldAliases) {
    if (payload.get("values") instanceof Map<?, ?> nested && !fieldAliases.containsKey("values")) {
      Map<String, Object> extracted = new LinkedHashMap<>();
      nested.forEach(
          (k, v) -> {
            if (k != null) {
              extracted.put(String.valueOf(k), v);
            }
          });
      return extracted;
    }
    Map<String, Object> extracted = new LinkedHashMap<>();
    for (Map.Entry<String, Object> entry : payload.entrySet()) {
      String key = entry.getKey();
      if (key == null) {
        continue;
      }
      if ("title".equals(key) && !fieldAliases.containsKey("title")) {
        continue;
      }
      extracted.put(key, entry.getValue());
    }
    return extracted;
  }

  private static Map<String, Object> mapExternalActionPayload(
      final ApplicationFormRuntimeView runtime,
      final FormEventSubscription.Invocation invocation,
      final Map<String, Object> inputValues) {
    Set<String> creatableRootFields = new HashSet<>();
    if (runtime.document() != null && runtime.document().fields() != null) {
      for (ApplicationFormRuntimeFieldDefinition field : runtime.document().fields()) {
        if (isCreatableField(field)) {
          creatableRootFields.add(field.fieldId());
        }
      }
    }
    Map<String, Set<String>> creatableDetailFields = new HashMap<>();
    if (runtime.document() != null && runtime.document().details() != null) {
      for (ApplicationFormRuntimeDetailDefinition detail : runtime.document().details()) {
        Set<String> ids = new HashSet<>();
        if (detail.fields() != null) {
          for (ApplicationFormRuntimeFieldDefinition field : detail.fields()) {
            if (isCreatableField(field)) {
              ids.add(field.fieldId());
            }
          }
        }
        creatableDetailFields.put(detail.detailId(), ids);
      }
    }

    Map<String, Object> mapped = new LinkedHashMap<>();
    for (Map.Entry<String, Object> entry : inputValues.entrySet()) {
      String alias = entry.getKey();
      Object value = entry.getValue();
      FormEventSubscription.DetailInput detailInput = invocation.details().get(alias);
      if (detailInput != null) {
        if (!(value instanceof List<?> rawRows) || rawRows.size() > MAX_EXTERNAL_DETAIL_ROWS) {
          throw new ApplicationFormException(
              ApplicationFormErrorCode.RECORD_INVALID,
              "External detail input must be a list of at most "
                  + MAX_EXTERNAL_DETAIL_ROWS
                  + " rows");
        }
        Set<String> allowedDetailFields =
            creatableDetailFields.getOrDefault(detailInput.detailId(), Set.of());
        List<Map<String, Object>> mappedRows = new ArrayList<>(rawRows.size());
        for (Object rawRow : rawRows) {
          if (!(rawRow instanceof Map<?, ?> rowMap)) {
            throw new ApplicationFormException(
                ApplicationFormErrorCode.RECORD_INVALID, "External detail row must be an object");
          }
          Map<String, Object> rowValues = new LinkedHashMap<>();
          for (Map.Entry<?, ?> rowEntry : rowMap.entrySet()) {
            String rowAlias = rowEntry.getKey() == null ? null : String.valueOf(rowEntry.getKey());
            String targetFieldId = rowAlias == null ? null : detailInput.fields().get(rowAlias);
            if (targetFieldId == null) {
              throw new ApplicationFormException(
                  ApplicationFormErrorCode.RECORD_INVALID,
                  "Detail payload contains unmapped field: " + rowAlias);
            }
            if (!allowedDetailFields.contains(targetFieldId)) {
              throw new ApplicationFormException(
                  ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
                  "Detail field is not writable for current user");
            }
            rowValues.put(targetFieldId, rowEntry.getValue());
          }
          mappedRows.add(Map.of("values", rowValues));
        }
        mapped.put(detailInput.detailId(), List.copyOf(mappedRows));
      } else {
        String targetFieldId = invocation.fields().get(alias);
        if (targetFieldId == null) {
          throw new ApplicationFormException(
              ApplicationFormErrorCode.RECORD_INVALID,
              "Payload contains unmapped external action field: " + alias);
        }
        if (!creatableRootFields.contains(targetFieldId)) {
          throw new ApplicationFormException(
              ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
              "Field is not writable for current user");
        }
        mapped.put(targetFieldId, value);
      }
    }
    return mapped;
  }

  private static Map<String, Object> extractPageValues(final Map<String, Object> payload) {
    if (payload.get("values") instanceof Map<?, ?> nested) {
      Map<String, Object> extracted = new LinkedHashMap<>();
      nested.forEach(
          (k, v) -> {
            if (k != null) {
              extracted.put(String.valueOf(k), v);
            }
          });
      return extracted;
    }
    Map<String, Object> extracted = new LinkedHashMap<>();
    for (Map.Entry<String, Object> entry : payload.entrySet()) {
      if (entry.getKey() != null && !PAGE_CONTROL_KEYS.contains(entry.getKey())) {
        extracted.put(entry.getKey(), entry.getValue());
      }
    }
    return extracted;
  }

  private static Map<String, Object> mapCreatablePageValues(
      final ApplicationFormRuntimeView runtime, final Map<String, Object> rawValues) {
    Map<String, String> labelToFieldId = new LinkedHashMap<>();
    Set<String> creatableFieldIds = new HashSet<>();
    if (runtime.document() != null && runtime.document().fields() != null) {
      for (ApplicationFormRuntimeFieldDefinition field : runtime.document().fields()) {
        if (!isCreatableField(field)) {
          continue;
        }
        creatableFieldIds.add(field.fieldId());
        labelToFieldId.put(field.fieldId(), field.fieldId());
        if (field.label() != null && !field.label().isBlank()) {
          labelToFieldId.put(field.label().trim().toLowerCase(Locale.ROOT), field.fieldId());
        }
      }
    }
    Map<String, Object> mapped = new LinkedHashMap<>();
    for (Map.Entry<String, Object> entry : rawValues.entrySet()) {
      String key = entry.getKey();
      if (key == null) {
        continue;
      }
      String resolved =
          labelToFieldId.getOrDefault(
              key, labelToFieldId.get(key.trim().toLowerCase(Locale.ROOT)));
      if (resolved == null || !creatableFieldIds.contains(resolved)) {
        throw new ApplicationFormException(
            ApplicationFormErrorCode.RECORD_INVALID,
            "Field is unknown or not writable for current user: " + key);
      }
      mapped.put(resolved, entry.getValue());
    }
    return mapped;
  }

  private static String resolveSubmissionTitle(
      final Map<String, Object> payload, final @Nullable String pageName) {
    String explicit = asNonBlankString(payload.get("title"));
    String candidate =
        explicit != null
            ? explicit
            : (pageName == null || pageName.isBlank() ? "Form Submission" : pageName) + " (AI)";
    return candidate.length() > 240 ? candidate.substring(0, 240) : candidate;
  }

  private static @Nullable String asNonBlankString(final @Nullable Object value) {
    if (value == null) {
      return null;
    }
    String text = String.valueOf(value).trim();
    return text.isEmpty() ? null : text;
  }

  private static @Nullable Integer asPositiveInt(final @Nullable Object value) {
    if (value instanceof Number num) {
      int v = num.intValue();
      return v > 0 ? v : null;
    }
    if (value instanceof String str && !str.isBlank()) {
      try {
        int v = Integer.parseInt(str.trim());
        return v > 0 ? v : null;
      } catch (NumberFormatException ignored) {
        return null;
      }
    }
    return null;
  }

  private static boolean isCreatableField(final ApplicationFormRuntimeFieldDefinition field) {
    if (field == null) {
      return false;
    }
    if (field.access() == null) {
      return true;
    }
    return !field.access().readOnly()
        && field.access().create() != FormFieldAccess.CreateMode.HIDDEN;
  }

  private static boolean matchesNeedle(final String needle, final @Nullable String... candidates) {
    if (needle.isEmpty()) {
      return true;
    }
    for (String candidate : candidates) {
      if (candidate != null && candidate.toLowerCase(Locale.ROOT).contains(needle)) {
        return true;
      }
    }
    return false;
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
    if (field == null) {
      return true;
    }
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
      if (!raw.containsKey(fid)) {
        continue;
      }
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
    if (input == null || input.isBlank()) {
      return null;
    }
    String trimmed = input.trim();
    if (fieldLabels.containsKey(trimmed)) {
      return trimmed;
    }
    for (Map.Entry<String, String> e : fieldLabels.entrySet()) {
      if (e.getValue() != null && e.getValue().equalsIgnoreCase(trimmed)) {
        return e.getKey();
      }
    }
    return null;
  }

  private static @Nullable BigDecimal parseNumber(final Object value) {
    if (value instanceof BigDecimal bd) {
      return bd;
    }
    if (value instanceof Number n) {
      return BigDecimal.valueOf(n.doubleValue());
    }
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
