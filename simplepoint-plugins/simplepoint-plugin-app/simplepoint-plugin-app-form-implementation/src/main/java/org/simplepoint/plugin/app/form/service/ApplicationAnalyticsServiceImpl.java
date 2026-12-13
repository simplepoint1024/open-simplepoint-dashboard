package org.simplepoint.plugin.app.form.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.Aggregation;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsFieldOption;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsTargetPage;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.BreakdownBucket;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.ColumnMeta;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DashboardDefinition;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DashboardEvaluationView;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DashboardView;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.SaveDashboardCommand;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetSpec;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormPageBindingStatus;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordFilter;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageQuery;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordPageView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordSort;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordView;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRuntimeIdentity;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormStatus;
import org.simplepoint.plugin.app.form.api.model.FormChoiceOption;
import org.simplepoint.plugin.app.form.api.model.FormFieldDefinition;
import org.simplepoint.plugin.app.form.api.model.FormFieldType;
import org.simplepoint.plugin.app.form.api.model.FormStorageMode;
import org.simplepoint.plugin.app.form.api.service.ApplicationAnalyticsService;
import org.simplepoint.plugin.app.form.api.service.ApplicationFormReferenceService;
import org.simplepoint.plugin.app.form.entity.ApplicationAnalyticsDashboardEntity;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplicationPage;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Evaluates tenant-scoped executive analytics dashboards strictly inside the caller's live page,
 * data-scope and field-scope authorization boundaries.
 */
@Service
public class ApplicationAnalyticsServiceImpl implements ApplicationAnalyticsService {
  static final int PAGE_BATCH_SIZE = 500;
  static final int MAX_SCAN_ROWS = 5_000;
  private static final int MAX_TARGETS = 200;
  private static final Set<FormFieldType> NUMERIC_TYPES =
      Set.of(FormFieldType.INT32, FormFieldType.INT64, FormFieldType.DECIMAL);
  private static final Set<FormFieldType> GROUPABLE_TYPES =
      Set.of(
          FormFieldType.STRING,
          FormFieldType.UUID,
          FormFieldType.BOOLEAN,
          FormFieldType.DATE,
          FormFieldType.INT32,
          FormFieldType.INT64);
  private static final String TARGETS_FROM =
      """
      from WorkspaceApplicationPage p
      join WorkspaceApplication a on a.id = p.applicationId and a.tenantId = p.tenantId
      join ApplicationFormEntity f on f.id = p.formId and f.tenantId = p.tenantId
        and f.applicationId = p.applicationId
      join ApplicationFormVersionEntity v on v.formId = f.id and v.tenantId = p.tenantId
        and v.versionNumber = p.formVersion
      where p.tenantId = :tenant and p.status = 'PUBLISHED' and f.status <> :archived
      and p.resourceId is not null and p.resourceCode is not null and f.physicalModelId is not null
      and f.publishedVersion >= p.formVersion and v.physicalModelVersion > 0
        and v.storageChecksum is not null
      and exists (select b.id from ApplicationFormPageBindingEntity b where b.tenantId = p.tenantId
        and b.applicationId = p.applicationId and b.pageId = p.id and b.formId = p.formId
        and b.formVersion = p.formVersion and b.resourceId = p.resourceId
        and b.resourceCode = p.resourceCode and b.status = :active)
      """;

  private final EntityManager em;
  private final FormRequestContext context;
  private final PublishedApplicationFormResolver resolver;
  private final FormRecordQueries queries;
  private final DnaInvocationContextFactory contexts;
  private final ObjectMapper objectMapper;
  private final Clock clock;
  private final @Nullable ApplicationFormReferenceService referenceService;
  private final @Nullable TransactionTemplate readTx;

  /** Creates the tenant analytics dashboard service (unit-test compatible). */
  public ApplicationAnalyticsServiceImpl(
      EntityManager em,
      FormRequestContext context,
      PublishedApplicationFormResolver resolver,
      FormRecordQueries queries,
      DnaInvocationContextFactory contexts,
      ObjectMapper objectMapper,
      Clock clock) {
    this(em, context, resolver, queries, contexts, objectMapper, clock, null, null);
  }

  /** Creates the tenant analytics dashboard service with live reference-label hydration. */
  @Autowired
  public ApplicationAnalyticsServiceImpl(
      EntityManager em,
      FormRequestContext context,
      PublishedApplicationFormResolver resolver,
      FormRecordQueries queries,
      DnaInvocationContextFactory contexts,
      ObjectMapper objectMapper,
      Clock clock,
      @Autowired(required = false) @Nullable ApplicationFormReferenceService referenceService,
      @Autowired(required = false) @Nullable PlatformTransactionManager transactionManager) {
    this.em = em;
    this.context = context;
    this.resolver = resolver;
    this.queries = queries;
    this.contexts = contexts;
    this.objectMapper = objectMapper;
    this.clock = clock;
    this.referenceService = referenceService;
    if (transactionManager == null) {
      this.readTx = null;
    } else {
      var template = new TransactionTemplate(transactionManager);
      template.setReadOnly(true);
      this.readTx = template;
    }
  }

  @Override
  @Transactional(readOnly = true)
  public List<DashboardView> listDashboards() {
    String tenantId = context.requireActor().tenantId();
    return em.createQuery(
            "from ApplicationAnalyticsDashboardEntity d where d.tenantId = :tenant "
                + "order by d.sortOrder asc, d.updatedAt desc, d.id asc",
            ApplicationAnalyticsDashboardEntity.class)
        .setParameter("tenant", tenantId)
        .getResultList()
        .stream()
        .map(this::toView)
        .toList();
  }

  @Override
  @Transactional
  public DashboardView createDashboard(SaveDashboardCommand command) {
    if (command == null) {
      throw invalid("Dashboard payload is required");
    }
    var actor = context.requireActor();
    requireUniqueCode(actor.tenantId(), command.code(), null);
    Instant now = clock.instant();
    var entity = new ApplicationAnalyticsDashboardEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setTenantId(actor.tenantId());
    entity.setCode(command.code());
    entity.setName(command.name());
    entity.setDescription(command.description());
    entity.setSortOrder(command.sortOrder());
    entity.setDefinitionJson(writeDefinition(command.definition()));
    entity.setCreatedBy(actor.actorId());
    entity.setUpdatedBy(actor.actorId());
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    em.persist(entity);
    em.flush();
    return toView(entity);
  }

  @Override
  @Transactional
  public DashboardView updateDashboard(String dashboardId, SaveDashboardCommand command) {
    if (command == null) {
      throw invalid("Dashboard payload is required");
    }
    var actor = context.requireActor();
    var entity = requireDashboard(actor.tenantId(), dashboardId);
    requireUniqueCode(actor.tenantId(), command.code(), entity.getId());
    entity.setCode(command.code());
    entity.setName(command.name());
    entity.setDescription(command.description());
    entity.setSortOrder(command.sortOrder());
    entity.setDefinitionJson(writeDefinition(command.definition()));
    entity.setUpdatedBy(actor.actorId());
    entity.setUpdatedAt(clock.instant());
    em.flush();
    return toView(entity);
  }

  @Override
  @Transactional
  public void deleteDashboard(String dashboardId) {
    var actor = context.requireActor();
    var entity = requireDashboard(actor.tenantId(), dashboardId);
    em.remove(entity);
    em.flush();
  }

  /**
   * Loads dashboard metadata inside a short read-only transaction, then evaluates each widget
   * outside any outer transaction so per-widget authorization failures never mark an enclosing
   * transaction rollback-only and remote DNA reads never retain a DB connection.
   */
  @Override
  public DashboardEvaluationView evaluateDashboard(String dashboardId) {
    var actor = context.requireActor();
    DashboardSnapshot snapshot =
        readOnly(
            () -> {
              var entity = requireDashboard(actor.tenantId(), dashboardId);
              DashboardDefinition definition = readDefinition(entity.getDefinitionJson());
              Map<String, String> appNames = loadApplicationNames(actor.tenantId(), definition);
              return new DashboardSnapshot(
                  entity.getId(),
                  entity.getCode(),
                  entity.getName(),
                  entity.getDescription(),
                  definition,
                  appNames);
            });
    List<WidgetResult> results = new ArrayList<>(snapshot.definition().widgets().size());
    for (WidgetSpec spec : snapshot.definition().widgets()) {
      results.add(evaluateWidget(spec, snapshot.appNames().get(spec.applicationId())));
    }
    return new DashboardEvaluationView(
        snapshot.id(),
        snapshot.code(),
        snapshot.name(),
        snapshot.description(),
        clock.instant(),
        results);
  }

  @Override
  public List<AnalyticsTargetPage> listTargets() {
    String tenantId = context.requireActor().tenantId();
    var authorization = AuthorizationContextHolder.getContext();
    boolean admin = AuthorizationScopeGuards.isPlatformAdministrator(authorization);
    var resources =
        authorization == null || authorization.getResources() == null
            ? Set.<String>of()
            : new LinkedHashSet<>(authorization.getResources());
    if (!admin && !resources.contains(ApplicationWorkbenchResources.ANALYTICS_VIEW)) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "Analytics target discovery requires analytics permission");
    }
    if (!admin && (resources.isEmpty() || resources.size() > 16_384)) {
      return List.of();
    }
    List<TargetCandidate> candidates =
        readOnly(() -> loadTargetCandidates(tenantId, admin, resources));
    List<AnalyticsTargetPage> result = new ArrayList<>(candidates.size());
    for (TargetCandidate candidate : candidates) {
      try {
        PublishedApplicationForm form =
            resolver.resolve(candidate.applicationId(), candidate.pageId());
        Map<String, String> policy = contexts.forForm(form).fieldPermissions();
        var retired = FormRelationConversion.retiredFields(form.document());
        List<AnalyticsFieldOption> fields =
            form.document().fields().stream()
                .filter(
                    field ->
                        field.persistent()
                            && field.type() != FormFieldType.JSON
                            && !retired.contains(field.fieldId()))
                .filter(field -> isAnalyticsReadable(form, policy, field))
                .map(
                    field ->
                        new AnalyticsFieldOption(
                            field.fieldId(),
                            field.label(),
                            field.type(),
                            NUMERIC_TYPES.contains(field.type()),
                            GROUPABLE_TYPES.contains(field.type()),
                            field.choices() == null ? List.of() : field.choices()))
                .toList();
        result.add(
            new AnalyticsTargetPage(
                candidate.applicationId(),
                candidate.appName(),
                candidate.pageId(),
                candidate.pageName(),
                candidate.formId(),
                candidate.formName(),
                fields));
      } catch (ApplicationFormException | AccessDeniedException ignored) {
        // Pages whose live binding or field context is unavailable are skipped cleanly.
      }
    }
    return List.copyOf(result);
  }

  private List<TargetCandidate> loadTargetCandidates(
      String tenantId, boolean admin, Set<String> resources) {
    String hql = TARGETS_FROM;
    if (!admin) {
      hql += " and p.resourceCode in :resources";
    }
    var query =
        em.createQuery(
                "select p.applicationId, a.name, p.id, p.name, p.formId, f.name "
                    + hql
                    + " order by a.createdAt desc, a.id desc, p.sortOrder asc, p.id asc",
                Object[].class)
            .setParameter("tenant", tenantId)
            .setParameter("archived", ApplicationFormStatus.ARCHIVED)
            .setParameter("active", ApplicationFormPageBindingStatus.ACTIVE)
            .setMaxResults(MAX_TARGETS);
    if (!admin) {
      query.setParameter("resources", resources);
    }
    List<TargetCandidate> candidates = new ArrayList<>();
    for (Object[] row : query.getResultList()) {
      candidates.add(
          new TargetCandidate(
              (String) row[0],
              (String) row[1],
              (String) row[2],
              (String) row[3],
              (String) row[4],
              (String) row[5]));
    }
    return candidates;
  }

  private <T> T readOnly(Supplier<T> supplier) {
    if (readTx == null) {
      return supplier.get();
    }
    return readTx.execute(status -> supplier.get());
  }

  private record DashboardSnapshot(
      String id,
      String code,
      String name,
      String description,
      DashboardDefinition definition,
      Map<String, String> appNames) {}

  private record TargetCandidate(
      String applicationId,
      String appName,
      String pageId,
      String pageName,
      String formId,
      String formName) {}

  WidgetResult evaluateWidget(WidgetSpec spec, String applicationName) {
    PublishedApplicationForm form;
    try {
      form = resolver.resolve(spec.applicationId(), spec.pageId());
      resolver.requireRead(form);
    } catch (ApplicationFormException | AccessDeniedException ex) {
      return WidgetResult.inaccessible(spec, failureReason(ex));
    }

    Map<String, FormFieldDefinition> fieldsById = new LinkedHashMap<>();
    for (FormFieldDefinition field : form.document().fields()) {
      if (field.persistent()) {
        fieldsById.put(field.fieldId(), field);
      }
    }
    Map<String, String> policy = contexts.forForm(form).fieldPermissions();
    if (!filterAllowed(spec.filter(), form, fieldsById, policy)) {
      return WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED");
    }

    try {
      return switch (spec.kind()) {
        case KPI -> evaluateKpi(spec, form, applicationName, fieldsById, policy);
        case BREAKDOWN -> evaluateBreakdown(spec, form, applicationName, fieldsById, policy);
        case ALERT_LIST -> evaluateAlertList(spec, form, applicationName, fieldsById, policy);
      };
    } catch (ApplicationFormException | AccessDeniedException ex) {
      return WidgetResult.inaccessible(spec, failureReason(ex));
    }
  }

  private WidgetResult evaluateKpi(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      Map<String, FormFieldDefinition> fieldsById,
      Map<String, String> policy) {
    if (spec.aggregation() == Aggregation.COUNT && spec.metricFieldId() == null) {
      List<String> minimalProjection = firstReadableField(form, fieldsById, policy);
      ApplicationFormRecordPageView page =
          queries.page(
              form,
              new ApplicationFormRecordPageQuery(
                  0, 1, minimalProjection, spec.filter(), List.of()));
      return new WidgetResult(
          spec.widgetId(),
          spec.title(),
          spec.kind(),
          spec.applicationId(),
          spec.pageId(),
          applicationName,
          form.pageName(),
          spec.aggregation(),
          spec.unit(),
          spec.tone(),
          spec.span(),
          true,
          null,
          page.total(),
          false,
          BigDecimal.valueOf(page.total()),
          List.of(),
          List.of(),
          List.of());
    }

    FormFieldDefinition metricField = fieldsById.get(spec.metricFieldId());
    if (metricField == null || !isAnalyticsReadable(form, policy, metricField)) {
      return WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED");
    }
    if (spec.aggregation() != Aggregation.COUNT && !NUMERIC_TYPES.contains(metricField.type())) {
      return WidgetResult.inaccessible(spec, "INVALID_METRIC_FIELD");
    }

    ScanResult scan = scanAuthorized(form, List.of(metricField.fieldId()), spec.filter());
    NumericAccumulator accumulator = new NumericAccumulator();
    for (ApplicationFormRecordView record : scan.records()) {
      Object raw = record.values().get(metricField.fieldId());
      if (spec.aggregation() == Aggregation.COUNT) {
        if (raw != null) {
          accumulator.addCountOnly();
        }
      } else {
        BigDecimal number = toBigDecimal(raw);
        if (number != null) {
          accumulator.add(number);
        }
      }
    }
    BigDecimal value = accumulator.result(spec.aggregation());
    return new WidgetResult(
        spec.widgetId(),
        spec.title(),
        spec.kind(),
        spec.applicationId(),
        spec.pageId(),
        applicationName,
        form.pageName(),
        spec.aggregation(),
        spec.unit(),
        spec.tone(),
        spec.span(),
        true,
        null,
        scan.total(),
        scan.truncated(),
        value,
        List.of(),
        List.of(),
        List.of());
  }

  private WidgetResult evaluateBreakdown(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      Map<String, FormFieldDefinition> fieldsById,
      Map<String, String> policy) {
    FormFieldDefinition groupField = fieldsById.get(spec.groupByFieldId());
    if (groupField == null || !isAnalyticsReadable(form, policy, groupField)) {
      return WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED");
    }
    FormFieldDefinition metricField = null;
    if (spec.metricFieldId() != null) {
      metricField = fieldsById.get(spec.metricFieldId());
      if (metricField == null || !isAnalyticsReadable(form, policy, metricField)) {
        return WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED");
      }
      if (spec.aggregation() != Aggregation.COUNT && !NUMERIC_TYPES.contains(metricField.type())) {
        return WidgetResult.inaccessible(spec, "INVALID_METRIC_FIELD");
      }
    }
    List<String> projection = new ArrayList<>();
    projection.add(groupField.fieldId());
    if (metricField != null && !metricField.fieldId().equals(groupField.fieldId())) {
      projection.add(metricField.fieldId());
    }
    ScanResult scan = scanAuthorized(form, projection, spec.filter());
    Map<String, String> liveRefLabels =
        resolveLiveReferenceLabels(form, groupField, scan.records());

    Map<String, BucketAccumulator> groups = new LinkedHashMap<>();
    for (ApplicationFormRecordView record : scan.records()) {
      Object rawGroup = record.values().get(groupField.fieldId());
      String key = rawGroup == null ? "__EMPTY__" : String.valueOf(rawGroup);
      String label = resolveDisplayLabel(record, groupField, rawGroup, liveRefLabels);
      BucketAccumulator bucket =
          groups.computeIfAbsent(key, ignored -> new BucketAccumulator(key, label));
      if (metricField == null || spec.aggregation() == Aggregation.COUNT) {
        if (metricField == null || record.values().get(metricField.fieldId()) != null) {
          bucket.accumulator.addCountOnly();
        }
      } else {
        BigDecimal number = toBigDecimal(record.values().get(metricField.fieldId()));
        if (number != null) {
          bucket.accumulator.add(number);
        } else {
          bucket.recordCountOnly++;
        }
      }
    }

    List<BreakdownBucket> rawBuckets = new ArrayList<>(groups.size());
    BigDecimal grandTotal = BigDecimal.ZERO;
    for (BucketAccumulator bucket : groups.values()) {
      BigDecimal metricValue = bucket.accumulator.result(spec.aggregation());
      long count = bucket.totalCount();
      if (metricValue != null && metricValue.signum() > 0) {
        grandTotal = grandTotal.add(metricValue);
      }
      rawBuckets.add(new BreakdownBucket(bucket.key, bucket.label, count, metricValue, null));
    }
    rawBuckets.sort(
        Comparator.comparing(
                (BreakdownBucket b) -> b.value() == null ? BigDecimal.ZERO : b.value(),
                Comparator.reverseOrder())
            .thenComparing(BreakdownBucket::count, Comparator.reverseOrder())
            .thenComparing(BreakdownBucket::label));

    List<BreakdownBucket> limited = new ArrayList<>();
    int limit = spec.limit();
    for (int i = 0; i < Math.min(limit, rawBuckets.size()); i++) {
      BreakdownBucket bucket = rawBuckets.get(i);
      BigDecimal share =
          grandTotal.signum() > 0 && bucket.value() != null
              ? bucket.value().divide(grandTotal, 4, RoundingMode.HALF_UP)
              : BigDecimal.ZERO;
      limited.add(
          new BreakdownBucket(bucket.key(), bucket.label(), bucket.count(), bucket.value(), share));
    }

    return new WidgetResult(
        spec.widgetId(),
        spec.title(),
        spec.kind(),
        spec.applicationId(),
        spec.pageId(),
        applicationName,
        form.pageName(),
        spec.aggregation(),
        spec.unit(),
        spec.tone(),
        spec.span(),
        true,
        null,
        scan.total(),
        scan.truncated(),
        grandTotal,
        limited,
        List.of(),
        List.of());
  }

  private WidgetResult evaluateAlertList(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      Map<String, FormFieldDefinition> fieldsById,
      Map<String, String> policy) {
    List<FormFieldDefinition> columns = new ArrayList<>();
    List<String> requested = spec.displayFieldIds();
    if (!requested.isEmpty()) {
      for (String fieldId : requested) {
        FormFieldDefinition field = fieldsById.get(fieldId);
        if (field != null && isAnalyticsReadable(form, policy, field)) {
          columns.add(field);
        }
      }
    } else {
      for (FormFieldDefinition field : form.document().fields()) {
        if (field.persistent()
            && field.type() != FormFieldType.JSON
            && isAnalyticsReadable(form, policy, field)) {
          columns.add(field);
          if (columns.size() >= 6) {
            break;
          }
        }
      }
    }
    if (columns.isEmpty()) {
      return WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED");
    }

    List<ApplicationFormRecordSort> sorts = List.of();
    if (spec.sortFieldId() != null) {
      FormFieldDefinition sortField = fieldsById.get(spec.sortFieldId());
      if (sortField == null || !isAnalyticsReadable(form, policy, sortField)) {
        return WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED");
      }
      sorts = List.of(new ApplicationFormRecordSort(sortField.fieldId(), spec.sortDirection()));
    }

    List<String> fieldIds = columns.stream().map(FormFieldDefinition::fieldId).toList();
    ApplicationFormRecordPageView page =
        queries.page(
            form,
            new ApplicationFormRecordPageQuery(0, spec.limit(), fieldIds, spec.filter(), sorts));

    List<ColumnMeta> columnMetas =
        columns.stream().map(f -> new ColumnMeta(f.fieldId(), f.label(), f.type())).toList();
    Map<String, Map<String, String>> refLabelsByField = new LinkedHashMap<>();
    for (FormFieldDefinition column : columns) {
      if (column.storageMode() == FormStorageMode.REFERENCE) {
        refLabelsByField.put(
            column.fieldId(), resolveLiveReferenceLabels(form, column, page.records()));
      }
    }
    List<Map<String, Object>> rows = new ArrayList<>(page.records().size());
    for (ApplicationFormRecordView record : page.records()) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("_recordId", record.id());
      for (FormFieldDefinition column : columns) {
        Object raw = record.values().get(column.fieldId());
        Object display =
            NUMERIC_TYPES.contains(column.type())
                    || column.type() == FormFieldType.DATE
                    || column.type() == FormFieldType.DATETIME
                ? raw
                : resolveDisplayLabel(
                    record, column, raw, refLabelsByField.getOrDefault(column.fieldId(), Map.of()));
        row.put(column.fieldId(), display);
      }
      rows.add(row);
    }

    return new WidgetResult(
        spec.widgetId(),
        spec.title(),
        spec.kind(),
        spec.applicationId(),
        spec.pageId(),
        applicationName,
        form.pageName(),
        spec.aggregation(),
        spec.unit(),
        spec.tone(),
        spec.span(),
        true,
        null,
        page.total(),
        page.total() > spec.limit(),
        BigDecimal.valueOf(page.total()),
        List.of(),
        columnMetas,
        rows);
  }

  private ScanResult scanAuthorized(
      PublishedApplicationForm form,
      List<String> projection,
      ApplicationFormRecordFilter filter) {
    List<ApplicationFormRecordView> records = new ArrayList<>();
    long total = 0L;
    int pageNumber = 0;
    boolean truncated = false;
    while (records.size() < MAX_SCAN_ROWS) {
      int batchSize = Math.min(PAGE_BATCH_SIZE, MAX_SCAN_ROWS - records.size());
      ApplicationFormRecordPageView page =
          queries.page(
              form,
              new ApplicationFormRecordPageQuery(
                  pageNumber, batchSize, projection, filter, List.of()));
      total = page.total();
      if (page.records().isEmpty()) {
        break;
      }
      records.addAll(page.records());
      if (records.size() >= total || page.records().size() < batchSize) {
        break;
      }
      pageNumber++;
    }
    if (total > records.size()) {
      truncated = true;
    }
    return new ScanResult(records, total, truncated);
  }

  private boolean filterAllowed(
      ApplicationFormRecordFilter filter,
      PublishedApplicationForm form,
      Map<String, FormFieldDefinition> fieldsById,
      Map<String, String> policy) {
    if (filter == null) {
      return true;
    }
    if (filter.fieldId() != null && !filter.fieldId().isBlank()) {
      FormFieldDefinition field = fieldsById.get(filter.fieldId());
      if (field == null || !isAnalyticsReadable(form, policy, field)) {
        return false;
      }
    }
    for (ApplicationFormRecordFilter child : filter.children()) {
      if (!filterAllowed(child, form, fieldsById, policy)) {
        return false;
      }
    }
    return true;
  }

  private static boolean isAnalyticsReadable(
      PublishedApplicationForm form, Map<String, String> policy, FormFieldDefinition field) {
    String access =
        RecordPermissionModel.access(
            policy, form.physicalModelId(), field.fieldId(), field.storageCode());
    return !"HIDDEN".equals(access) && !"MASKED".equals(access);
  }

  private static List<String> firstReadableField(
      PublishedApplicationForm form,
      Map<String, FormFieldDefinition> fieldsById,
      Map<String, String> policy) {
    for (FormFieldDefinition field : fieldsById.values()) {
      if (isAnalyticsReadable(form, policy, field)) {
        return List.of(field.fieldId());
      }
    }
    return List.of();
  }

  private Map<String, String> resolveLiveReferenceLabels(
      PublishedApplicationForm form,
      FormFieldDefinition field,
      List<ApplicationFormRecordView> records) {
    if (referenceService == null || field.storageMode() != FormStorageMode.REFERENCE) {
      return Map.of();
    }
    var relation =
        form.document().relations().stream()
            .filter(
                r ->
                    !r.retired()
                        && r.sourceField() != null
                        && r.sourceField().detailId() == null
                        && field.fieldId().equals(r.sourceField().fieldId()))
            .findFirst()
            .orElse(null);
    if (relation == null) {
      return Map.of();
    }
    Set<String> ids = new LinkedHashSet<>();
    for (var record : records) {
      Object raw = record.values().get(field.fieldId());
      if (raw != null && !String.valueOf(raw).isBlank()) {
        ids.add(String.valueOf(raw));
        if (ids.size() >= 100) {
          break;
        }
      }
    }
    if (ids.isEmpty()) {
      return Map.of();
    }
    try {
      var options =
          referenceService.resolve(
              form.applicationId(),
              form.pageId(),
              relation.relationId(),
              List.copyOf(ids),
              new ApplicationFormRuntimeIdentity(form.formId(), form.formVersion()));
      Map<String, String> labels = new LinkedHashMap<>();
      for (var option : options) {
        if (option.id() != null && option.label() != null && !option.label().isBlank()) {
          labels.put(option.id(), option.label());
        }
      }
      return labels;
    } catch (RuntimeException ignored) {
      return Map.of();
    }
  }

  private static String resolveDisplayLabel(
      ApplicationFormRecordView record,
      FormFieldDefinition field,
      Object raw,
      Map<String, String> liveRefLabels) {
    if (raw == null) {
      return "未分类";
    }
    String rawText = String.valueOf(raw);
    String liveLabel = liveRefLabels.get(rawText);
    if (liveLabel != null && !liveLabel.isBlank()) {
      return liveLabel;
    }
    for (var snapshot : record.referenceSnapshots()) {
      if (snapshot.detailId() == null
          && field.fieldId().equals(snapshot.fieldId())
          && rawText.equals(snapshot.targetRecordId())
          && snapshot.label() != null
          && !snapshot.label().isBlank()) {
        return snapshot.label();
      }
    }
    var valueLabel = record.valueLabels().get(field.fieldId());
    if (valueLabel != null && valueLabel.label() != null && !valueLabel.label().isBlank()) {
      return valueLabel.label();
    }
    if (field.choices() != null) {
      for (FormChoiceOption option : field.choices()) {
        if (rawText.equals(option.value()) && option.label() != null && !option.label().isBlank()) {
          return option.label();
        }
      }
    }
    return rawText;
  }

  private static BigDecimal toBigDecimal(Object raw) {
    if (raw == null) {
      return null;
    }
    if (raw instanceof BigDecimal decimal) {
      return decimal;
    }
    if (raw instanceof Number number) {
      return new BigDecimal(number.toString());
    }
    try {
      String text = String.valueOf(raw).trim();
      return text.isEmpty() ? null : new BigDecimal(text);
    } catch (NumberFormatException ignored) {
      return null;
    }
  }

  private Map<String, String> loadApplicationNames(
      String tenantId, DashboardDefinition definition) {
    Set<String> appIds = new LinkedHashSet<>();
    for (WidgetSpec spec : definition.widgets()) {
      appIds.add(spec.applicationId());
    }
    if (appIds.isEmpty()) {
      return Map.of();
    }
    Map<String, String> names = new LinkedHashMap<>();
    for (Object[] row :
        em.createQuery(
                "select a.id, a.name from WorkspaceApplication a "
                    + "where a.tenantId = :tenant and a.id in :ids",
                Object[].class)
            .setParameter("tenant", tenantId)
            .setParameter("ids", appIds)
            .getResultList()) {
      names.put((String) row[0], (String) row[1]);
    }
    return names;
  }

  private ApplicationAnalyticsDashboardEntity requireDashboard(
      String tenantId, String dashboardId) {
    if (dashboardId == null || dashboardId.isBlank()) {
      throw invalid("Dashboard id is required");
    }
    return em.createQuery(
            "from ApplicationAnalyticsDashboardEntity d "
                + "where d.tenantId = :tenant and d.id = :id",
            ApplicationAnalyticsDashboardEntity.class)
        .setParameter("tenant", tenantId)
        .setParameter("id", dashboardId.trim())
        .getResultStream()
        .findFirst()
        .orElseThrow(
            () ->
                new ApplicationFormException(
                    ApplicationFormErrorCode.RECORD_NOT_FOUND, "Analytics dashboard not found"));
  }

  private void requireUniqueCode(String tenantId, String code, String excludeId) {
    String hql =
        "select count(d.id) from ApplicationAnalyticsDashboardEntity d "
            + "where d.tenantId = :tenant and d.code = :code"
            + (excludeId == null ? "" : " and d.id <> :excludeId");
    var query =
        em.createQuery(hql, Long.class)
            .setParameter("tenant", tenantId)
            .setParameter("code", code);
    if (excludeId != null) {
      query.setParameter("excludeId", excludeId);
    }
    if (query.getSingleResult() > 0) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.FORM_CODE_CONFLICT,
          "Analytics dashboard code already exists: " + code);
    }
  }

  private DashboardView toView(ApplicationAnalyticsDashboardEntity entity) {
    return new DashboardView(
        entity.getId(),
        entity.getCode(),
        entity.getName(),
        entity.getDescription(),
        entity.getSortOrder(),
        readDefinition(entity.getDefinitionJson()),
        entity.getVersion(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  private String writeDefinition(DashboardDefinition definition) {
    try {
      return objectMapper.writeValueAsString(definition);
    } catch (JsonProcessingException ex) {
      throw invalid("Unable to serialize dashboard definition", ex);
    }
  }

  private DashboardDefinition readDefinition(String json) {
    try {
      return objectMapper.readValue(json, DashboardDefinition.class);
    } catch (JsonProcessingException ex) {
      throw invalid("Stored dashboard definition is invalid", ex);
    }
  }

  private static String failureReason(RuntimeException ex) {
    if (ex instanceof ApplicationFormException afe && afe.errorCode() != null) {
      return afe.errorCode().name();
    }
    return "ACCESS_DENIED";
  }

  private static ApplicationFormException invalid(String message) {
    return new ApplicationFormException(ApplicationFormErrorCode.DOCUMENT_INVALID, message);
  }

  private static ApplicationFormException invalid(String message, Throwable cause) {
    return new ApplicationFormException(ApplicationFormErrorCode.DOCUMENT_INVALID, message, cause);
  }

  private record ScanResult(
      List<ApplicationFormRecordView> records, long total, boolean truncated) {}

  private static final class BucketAccumulator {
    final String key;
    final String label;
    final NumericAccumulator accumulator = new NumericAccumulator();
    long recordCountOnly;

    BucketAccumulator(String key, String label) {
      this.key = key;
      this.label = label;
    }

    long totalCount() {
      return accumulator.count + recordCountOnly;
    }
  }

  private static final class NumericAccumulator {
    long count;
    BigDecimal sum = BigDecimal.ZERO;
    BigDecimal min;
    BigDecimal max;

    void addCountOnly() {
      count++;
    }

    void add(BigDecimal value) {
      count++;
      sum = sum.add(value);
      if (min == null || value.compareTo(min) < 0) {
        min = value;
      }
      if (max == null || value.compareTo(max) > 0) {
        max = value;
      }
    }

    BigDecimal result(Aggregation aggregation) {
      return switch (aggregation) {
        case COUNT -> BigDecimal.valueOf(count);
        case SUM -> sum;
        case AVG ->
            count == 0
                ? BigDecimal.ZERO
                : sum.divide(BigDecimal.valueOf(count), 2, RoundingMode.HALF_UP);
        case MIN -> min == null ? BigDecimal.ZERO : min;
        case MAX -> max == null ? BigDecimal.ZERO : max;
      };
    }
  }
}
