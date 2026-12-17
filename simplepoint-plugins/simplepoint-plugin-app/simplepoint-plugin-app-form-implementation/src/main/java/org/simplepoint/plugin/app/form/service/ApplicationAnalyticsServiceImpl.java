package org.simplepoint.plugin.app.form.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.annotation.PreDestroy;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.WeekFields;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeGuards;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.ResourceDataScope;
import org.simplepoint.core.ResourcePolicyContext;
import org.simplepoint.core.permission.PermissionModelDescriptor;
import org.simplepoint.core.permission.PermissionPageDescriptor;
import org.simplepoint.plugin.app.form.api.ApplicationWorkbenchResources;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormErrorCode;
import org.simplepoint.plugin.app.form.api.error.ApplicationFormException;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.Aggregation;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsCapabilitiesView;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsFieldOption;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsNavDirectoryCommand;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsNavDirectoryView;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsNavPlacementCommand;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsNavPlacementView;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsNavigationView;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsParentDirectoryOptionView;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.AnalyticsTargetPage;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.BreakdownBucket;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.ChartType;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.ColumnMeta;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DashboardDefinition;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DashboardEvaluationView;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DashboardStatus;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DashboardView;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.DateRangePreset;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.SaveAnalyticsNavigationCommand;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.SaveDashboardCommand;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.TimeGranularity;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.Tone;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetKind;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetResult;
import org.simplepoint.plugin.app.form.api.model.ApplicationAnalytics.WidgetSpec;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormPageBindingStatus;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordFilter;
import org.simplepoint.plugin.app.form.api.model.ApplicationFormRecordFilterOperator;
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
import org.simplepoint.plugin.app.form.entity.ApplicationAnalyticsNavDirectoryEntity;
import org.simplepoint.plugin.app.form.entity.ApplicationAnalyticsNavStateEntity;
import org.simplepoint.plugin.app.form.entity.WorkspaceApplicationPage;
import org.simplepoint.plugin.app.form.service.PublishedApplicationFormResolver.PublishedApplicationForm;
import org.simplepoint.plugin.dna.runtime.api.record.RecordPermissionModel;
import org.simplepoint.plugin.dna.runtime.api.record.RecordSystemField;
import org.simplepoint.plugin.dna.runtime.api.schema.LogicalFieldType;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedNavigationCommand;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedNavigationDirectoryPage;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceCommand;
import org.simplepoint.plugin.rbac.tenant.api.model.ManagedTenantResourceView;
import org.simplepoint.plugin.rbac.tenant.api.service.ManagedTenantResourceService;
import org.simplepoint.security.entity.ResourceType;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.i18n.LocaleContext;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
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
  private static final int MAX_DASHBOARD_CONCURRENCY = 4;
  private static final int MAX_TARGETS = 200;
  private static final int MAX_NAV_DIRECTORIES = 50;
  private static final int MAX_NAV_DEPTH = 4;
  static final String ANALYTICS_NAV_ROOT_KEY = "analytics:root";
  static final String ANALYTICS_NAV_ROOT_CODE = "app.analytics.nav.root";
  static final String ANALYTICS_DASHBOARD_MODEL_KEY = "analytics.dashboard";
  private static final List<String> EQUALITY_OPS =
      List.of("equals", "not:equals", "in", "not:in", "is:null", "is:not:null");
  private static final List<String> COMPARABLE_OPS =
      List.of(
          "equals",
          "not:equals",
          "in",
          "not:in",
          "is:null",
          "is:not:null",
          "between",
          "not:between",
          "than:greater",
          "than:less",
          "than:equal:greater",
          "than:equal:less");
  private static final Set<FormFieldType> NUMERIC_TYPES =
      Set.of(FormFieldType.INT32, FormFieldType.INT64, FormFieldType.DECIMAL);
  private static final Set<FormFieldType> TEMPORAL_TYPES =
      Set.of(FormFieldType.DATE, FormFieldType.DATETIME);
  private static final Set<FormFieldType> GROUPABLE_TYPES =
      Set.of(
          FormFieldType.STRING,
          FormFieldType.UUID,
          FormFieldType.BOOLEAN,
          FormFieldType.DATE,
          FormFieldType.INT32,
          FormFieldType.INT64);
  private static final DateTimeFormatter MONTH_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM");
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
  private final @Nullable ManagedTenantResourceService managedResources;
  private final @Nullable PluginAnalyticsSourceEvaluator pluginEvaluator;
  private final ExecutorService dashboardExecutor;

  /** Creates the tenant analytics dashboard service (unit-test compatible). */
  public ApplicationAnalyticsServiceImpl(
      EntityManager em,
      FormRequestContext context,
      PublishedApplicationFormResolver resolver,
      FormRecordQueries queries,
      DnaInvocationContextFactory contexts,
      ObjectMapper objectMapper,
      Clock clock) {
    this(em, context, resolver, queries, contexts, objectMapper, clock, null, null, null, null);
  }

  /** Creates the tenant analytics dashboard service with live reference-label hydration. */
  public ApplicationAnalyticsServiceImpl(
      EntityManager em,
      FormRequestContext context,
      PublishedApplicationFormResolver resolver,
      FormRecordQueries queries,
      DnaInvocationContextFactory contexts,
      ObjectMapper objectMapper,
      Clock clock,
      @Nullable ApplicationFormReferenceService referenceService,
      @Nullable PlatformTransactionManager transactionManager,
      @Nullable ManagedTenantResourceService managedResources) {
    this(
        em,
        context,
        resolver,
        queries,
        contexts,
        objectMapper,
        clock,
        referenceService,
        transactionManager,
        managedResources,
        null);
  }

  /** Creates the tenant analytics dashboard service with reference hydration and plugin sources. */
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
      @Autowired(required = false) @Nullable PlatformTransactionManager transactionManager,
      @Autowired(required = false) @Nullable ManagedTenantResourceService managedResources,
      @Autowired(required = false) @Nullable PluginAnalyticsSourceEvaluator pluginEvaluator) {
    this.em = em;
    this.context = context;
    this.resolver = resolver;
    this.queries = queries;
    this.contexts = contexts;
    this.objectMapper = objectMapper;
    this.clock = clock;
    this.referenceService = referenceService;
    this.managedResources = managedResources;
    this.pluginEvaluator = pluginEvaluator;
    if (transactionManager == null) {
      this.readTx = null;
    } else {
      var template = new TransactionTemplate(transactionManager);
      template.setReadOnly(true);
      this.readTx = template;
    }
    this.dashboardExecutor = createDashboardExecutor();
  }

  private static ExecutorService createDashboardExecutor() {
    AtomicInteger threadNumber = new AtomicInteger(1);
    ThreadPoolExecutor executor =
        new ThreadPoolExecutor(
            MAX_DASHBOARD_CONCURRENCY,
            MAX_DASHBOARD_CONCURRENCY * 2,
            60L,
            TimeUnit.SECONDS,
            new LinkedBlockingQueue<>(64),
            runnable -> {
              Thread thread =
                  new Thread(runnable, "sp-analytics-eval-" + threadNumber.getAndIncrement());
              thread.setDaemon(true);
              return thread;
            },
            new ThreadPoolExecutor.CallerRunsPolicy());
    executor.allowCoreThreadTimeOut(true);
    return executor;
  }

  /** Releases bounded analytics worker threads when the Spring context shuts down. */
  @PreDestroy
  void shutdownDashboardExecutor() {
    dashboardExecutor.shutdownNow();
  }

  @Override
  public AnalyticsCapabilitiesView capabilities() {
    var authorization = AuthorizationContextHolder.getContext();
    boolean admin = AuthorizationScopeGuards.isPlatformAdministrator(authorization);
    Set<String> resources =
        authorization == null || authorization.getResources() == null
            ? Set.of()
            : Set.copyOf(authorization.getResources());
    boolean manageAll = admin || resources.contains(ApplicationWorkbenchResources.ANALYTICS_MANAGE);
    boolean canCreate = manageAll || resources.contains(ApplicationWorkbenchResources.ANALYTICS_CREATE);
    boolean canEdit = manageAll || resources.contains(ApplicationWorkbenchResources.ANALYTICS_EDIT);
    boolean canDelete = manageAll || resources.contains(ApplicationWorkbenchResources.ANALYTICS_DELETE);
    boolean canPublish =
        manageAll || resources.contains(ApplicationWorkbenchResources.ANALYTICS_PUBLISH);
    boolean canNavigate =
        manageAll || resources.contains(ApplicationWorkbenchResources.ANALYTICS_NAVIGATION);
    boolean canView =
        manageAll
            || canCreate
            || canEdit
            || canDelete
            || canPublish
            || canNavigate
            || resources.contains(ApplicationWorkbenchResources.ANALYTICS_VIEW);
    return new AnalyticsCapabilitiesView(
        canView, manageAll, canCreate, canEdit, canDelete, canPublish, canNavigate);
  }

  @Override
  @Transactional(readOnly = true)
  public List<DashboardView> listDashboards() {
    String tenantId = context.requireActor().tenantId();
    AnalyticsCapabilitiesView caps = capabilities();
    boolean manager =
        caps.canManage()
            || caps.canCreate()
            || caps.canEdit()
            || caps.canPublish()
            || caps.canDelete();
    Set<String> grantedResources = currentResources();
    return em.createQuery(
            "from ApplicationAnalyticsDashboardEntity d where d.tenantId = :tenant "
                + "order by d.sortOrder asc, d.updatedAt desc, d.id asc",
            ApplicationAnalyticsDashboardEntity.class)
        .setParameter("tenant", tenantId)
        .getResultList()
        .stream()
        .filter(entity -> canAccessDashboard(entity, manager, grantedResources))
        .map(this::toView)
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public DashboardView getDashboard(String dashboardId) {
    String tenantId = context.requireActor().tenantId();
    var entity = requireDashboard(tenantId, dashboardId);
    requireDashboardReadAccess(entity);
    return toView(entity);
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
    entity.setStatus(DashboardStatus.DRAFT.name());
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
    if (managedResources != null
        && entity.getManagedKey() != null
        && DashboardStatus.PUBLISHED.name().equals(entity.getStatus())) {
      prepareManagedDashboardResource(entity);
    }
    em.flush();
    return toView(entity);
  }

  @Override
  @Transactional
  public DashboardView publishDashboard(String dashboardId) {
    var actor = context.requireActor();
    var entity = requireDashboard(actor.tenantId(), dashboardId);
    final Instant now = clock.instant();
    long nextGen = entity.getLifecycleGeneration() + 1L;
    if (managedResources != null) {
      ManagedTenantResourceView prepared = prepareManagedDashboardResource(entity);
      ManagedTenantResourceView activated =
          managedResources.activateWithPermissions(
              actor.tenantId(),
              prepared.managedKey(),
              nextGen,
              buildDashboardPermissionDescriptor());
      entity.setResourceId(activated.id());
      entity.setResourceCode(activated.resourceCode());
      entity.setManagedKey(activated.managedKey());
    }
    entity.setStatus(DashboardStatus.PUBLISHED.name());
    entity.setLifecycleGeneration(nextGen);
    entity.setUpdatedBy(actor.actorId());
    entity.setUpdatedAt(now);
    em.flush();
    return toView(entity);
  }

  @Override
  @Transactional
  public DashboardView archiveDashboard(String dashboardId) {
    var actor = context.requireActor();
    var entity = requireDashboard(actor.tenantId(), dashboardId);
    final Instant now = clock.instant();
    if (managedResources != null && entity.getManagedKey() != null) {
      managedResources.offlineGeneration(
          actor.tenantId(), entity.getManagedKey(), entity.getLifecycleGeneration());
    }
    entity.setStatus(DashboardStatus.ARCHIVED.name());
    entity.setUpdatedBy(actor.actorId());
    entity.setUpdatedAt(now);
    em.flush();
    return toView(entity);
  }

  @Override
  @Transactional
  public void deleteDashboard(String dashboardId) {
    var actor = context.requireActor();
    var entity = requireDashboard(actor.tenantId(), dashboardId);
    if (managedResources != null && entity.getManagedKey() != null) {
      managedResources.offlineGeneration(
          actor.tenantId(), entity.getManagedKey(), entity.getLifecycleGeneration());
    }
    em.remove(entity);
    em.flush();
  }

  @Override
  @Transactional(readOnly = true)
  public AnalyticsNavigationView getNavigation() {
    String tenantId = context.requireActor().tenantId();
    return buildNavigationView(tenantId);
  }

  @Override
  @Transactional
  public AnalyticsNavigationView saveNavigation(SaveAnalyticsNavigationCommand command) {
    if (command == null) {
      throw invalid("Navigation configuration payload is required");
    }
    var actor = context.requireActor();
    String tenantId = actor.tenantId();
    final Instant now = clock.instant();
    String rootName =
        command.rootName() == null || command.rootName().isBlank()
            ? "经营分析驾驶舱"
            : command.rootName().trim();
    if (rootName.codePointCount(0, rootName.length()) > 100) {
      throw invalid("Root navigation name must not exceed 100 characters");
    }
    final String rootIcon =
        command.rootIcon() == null || command.rootIcon().isBlank()
            ? "DashboardOutlined"
            : command.rootIcon().trim();
    final String tenantParentCode =
        command.tenantParentCode() == null || command.tenantParentCode().isBlank()
            ? null
            : command.tenantParentCode().trim();

    if (command.directories().size() > MAX_NAV_DIRECTORIES) {
      throw invalid("At most " + MAX_NAV_DIRECTORIES + " custom analytics directories are allowed");
    }
    Map<String, ApplicationAnalyticsNavDirectoryEntity> existingDirs = new LinkedHashMap<>();
    for (ApplicationAnalyticsNavDirectoryEntity dir : findNavDirectories(tenantId)) {
      existingDirs.put(dir.getId(), dir);
    }

    Map<String, ApplicationAnalyticsNavDirectoryEntity> nextDirsById = new LinkedHashMap<>();
    Set<String> seenCodes = new HashSet<>();
    int dirIdx = 0;
    for (AnalyticsNavDirectoryCommand dirCmd : command.directories()) {
      if (dirCmd == null || dirCmd.name() == null || dirCmd.name().isBlank()) {
        throw invalid("Directory name is required");
      }
      String dirName = dirCmd.name().trim();
      if (dirName.codePointCount(0, dirName.length()) > 100) {
        throw invalid("Directory name must not exceed 100 characters");
      }
      String id =
          dirCmd.id() != null && !dirCmd.id().isBlank()
              ? dirCmd.id().trim()
              : UUID.randomUUID().toString();
      ApplicationAnalyticsNavDirectoryEntity existing = existingDirs.get(id);
      String code = existing != null ? existing.getCode() : "dir_" + stableSuffix(id);
      if (!seenCodes.add(code)) {
        throw invalid("Duplicate analytics navigation directory identifier");
      }
      ApplicationAnalyticsNavDirectoryEntity entity = new ApplicationAnalyticsNavDirectoryEntity();
      entity.setId(id);
      entity.setTenantId(tenantId);
      entity.setParentId(
          dirCmd.parentId() == null || dirCmd.parentId().isBlank()
              ? null
              : dirCmd.parentId().trim());
      entity.setCode(code);
      entity.setName(dirName);
      entity.setNameLocalizationJson(writeLocalized(dirCmd.nameLocalization()));
      entity.setIcon(
          dirCmd.icon() == null || dirCmd.icon().isBlank() ? "FolderOutlined" : dirCmd.icon().trim());
      entity.setSortOrder(dirCmd.sortOrder() == null ? dirIdx * 10 : dirCmd.sortOrder());
      entity.setManagedKey("analytics:dir:" + id);
      entity.setCreatedAt(existing != null ? existing.getCreatedAt() : now);
      entity.setUpdatedAt(now);
      nextDirsById.put(id, entity);
      dirIdx++;
    }
    validateNavDirectoryTree(nextDirsById);

    List<ApplicationAnalyticsDashboardEntity> tenantDashboards =
        em.createQuery(
                "from ApplicationAnalyticsDashboardEntity d where d.tenantId = :tenant "
                    + "order by d.sortOrder asc, d.updatedAt desc, d.id asc",
                ApplicationAnalyticsDashboardEntity.class)
            .setParameter("tenant", tenantId)
            .getResultList();
    Map<String, ApplicationAnalyticsDashboardEntity> dashboardsById = new LinkedHashMap<>();
    for (ApplicationAnalyticsDashboardEntity d : tenantDashboards) {
      dashboardsById.put(d.getId(), d);
    }
    Map<String, Integer> placementSortById = new HashMap<>();
    for (AnalyticsNavPlacementCommand placement : command.placements()) {
      if (placement == null || placement.dashboardId() == null) {
        continue;
      }
      ApplicationAnalyticsDashboardEntity dashboard =
          dashboardsById.get(placement.dashboardId().trim());
      if (dashboard == null) {
        continue;
      }
      String targetDirId =
          placement.directoryId() == null || placement.directoryId().isBlank()
              ? null
              : placement.directoryId().trim();
      if (targetDirId != null && !nextDirsById.containsKey(targetDirId)) {
        throw invalid("Target analytics directory does not exist: " + targetDirId);
      }
      dashboard.setNavDirectoryId(targetDirId);
      if (placement.sortOrder() != null) {
        dashboard.setSortOrder(placement.sortOrder());
        placementSortById.put(dashboard.getId(), placement.sortOrder());
      }
      dashboard.setUpdatedBy(actor.actorId());
      dashboard.setUpdatedAt(now);
    }
    for (ApplicationAnalyticsDashboardEntity d : tenantDashboards) {
      if (d.getNavDirectoryId() != null && !nextDirsById.containsKey(d.getNavDirectoryId())) {
        d.setNavDirectoryId(null);
        d.setUpdatedBy(actor.actorId());
        d.setUpdatedAt(now);
      }
    }

    em.createQuery("delete from ApplicationAnalyticsNavDirectoryEntity d where d.tenantId = :tenant")
        .setParameter("tenant", tenantId)
        .executeUpdate();
    existingDirs.values().forEach(em::detach);
    for (ApplicationAnalyticsNavDirectoryEntity dir : nextDirsById.values()) {
      em.persist(dir);
    }

    ApplicationAnalyticsNavStateEntity state = em.find(ApplicationAnalyticsNavStateEntity.class, tenantId);
    if (state == null) {
      state = new ApplicationAnalyticsNavStateEntity();
      state.setTenantId(tenantId);
      state.setNavigationRevision(0L);
    }
    long nextRevision = state.getNavigationRevision() + 1L;
    state.setRootName(rootName);
    state.setRootNameLocalizationJson(writeLocalized(command.rootNameLocalization()));
    state.setRootIcon(rootIcon);
    state.setTenantParentCode(tenantParentCode);
    state.setNavigationRevision(nextRevision);
    state.setUpdatedAt(now);
    state.setUpdatedBy(actor.actorId());

    if (managedResources != null) {
      List<ManagedNavigationCommand.Directory> navDirs = new ArrayList<>();
      navDirs.add(
          new ManagedNavigationCommand.Directory(
              ANALYTICS_NAV_ROOT_KEY,
              ANALYTICS_NAV_ROOT_CODE,
              null,
              rootName,
              command.rootNameLocalization(),
              rootIcon,
              85));
      for (ApplicationAnalyticsNavDirectoryEntity dir : topologicalOrder(nextDirsById)) {
        String parentKey =
            dir.getParentId() == null
                ? ANALYTICS_NAV_ROOT_KEY
                : nextDirsById.get(dir.getParentId()).getManagedKey();
        navDirs.add(
            new ManagedNavigationCommand.Directory(
                dir.getManagedKey(),
                "app.analytics.nav.dir." + stableSuffix(dir.getId()),
                parentKey,
                dir.getName(),
                readLocalized(dir.getNameLocalizationJson()),
                dir.getIcon(),
                dir.getSortOrder()));
      }
      List<ManagedNavigationCommand.Page> navPages = new ArrayList<>();
      for (ApplicationAnalyticsDashboardEntity dashboard : tenantDashboards) {
        if (dashboard.getManagedKey() == null) {
          continue;
        }
        String parentKey =
            dashboard.getNavDirectoryId() == null
                ? ANALYTICS_NAV_ROOT_KEY
                : nextDirsById.get(dashboard.getNavDirectoryId()).getManagedKey();
        int sortOrder = placementSortById.getOrDefault(dashboard.getId(), dashboard.getSortOrder());
        navPages.add(
            new ManagedNavigationCommand.Page(
                dashboard.getManagedKey(),
                parentKey,
                dashboard.getName(),
                null,
                sortOrder));
      }
      ManagedNavigationCommand navCmd =
          new ManagedNavigationCommand(
              tenantId, ANALYTICS_NAV_ROOT_KEY, nextRevision, tenantParentCode, navDirs, navPages);
      long applied = managedResources.applyNavigation(navCmd);
      state.setNavigationRevision(applied);
    }

    em.merge(state);
    em.flush();
    return buildNavigationView(tenantId);
  }

  @Override
  @Transactional(readOnly = true)
  public List<AnalyticsParentDirectoryOptionView> searchParentDirectories(String keyword) {
    String tenantId = context.requireActor().tenantId();
    if (managedResources == null) {
      return List.of();
    }
    String q = keyword == null || keyword.isBlank() ? null : keyword.trim();
    ManagedNavigationDirectoryPage page =
        managedResources.navigationDirectories(tenantId, ANALYTICS_NAV_ROOT_KEY, q, 0, 50);
    return page.content().stream()
        .map(
            d ->
                new AnalyticsParentDirectoryOptionView(
                    d.id(), d.code(), d.name(), d.nameLocalization(), null))
        .toList();
  }

  /**
   * Loads dashboard metadata inside a short read-only transaction, then evaluates each widget
   * outside any outer transaction so per-widget authorization failures never mark an enclosing
   * transaction rollback-only and remote DNA reads never retain a DB connection.
   */
  @Override
  public DashboardEvaluationView evaluateDashboard(
      String dashboardId, DateRangePreset dateRange) {
    var actor = context.requireActor();
    DateRangePreset preset = dateRange == null ? DateRangePreset.ALL : dateRange;
    DashboardSnapshot snapshot =
        readOnly(
            () -> {
              var entity = requireDashboard(actor.tenantId(), dashboardId);
              requireDashboardReadAccess(entity);
              DashboardDefinition definition = readDefinition(entity.getDefinitionJson());
              Map<String, String> appNames = loadApplicationNames(actor.tenantId(), definition);
              return new DashboardSnapshot(
                  entity.getId(),
                  entity.getCode(),
                  entity.getName(),
                  entity.getDescription(),
                  entity.getResourceCode(),
                  definition,
                  appNames);
            });
    ResourceDataScope dashboardScope = resolveDashboardDataScope(snapshot.resourceCode());
    List<WidgetResult> results =
        evaluateWidgets(
            snapshot.definition().widgets(), snapshot.appNames(), preset, dashboardScope);
    return new DashboardEvaluationView(
        snapshot.id(),
        snapshot.code(),
        snapshot.name(),
        snapshot.description(),
        clock.instant(),
        results);
  }

  @Override
  public WidgetResult previewWidget(WidgetSpec spec) {
    if (spec == null) {
      throw invalid("Widget specification is required");
    }
    var actor = context.requireActor();
    String appName =
        spec.applicationId() == null
            ? null
            : readOnly(() -> loadSingleApplicationName(actor.tenantId(), spec.applicationId()));
    return evaluateWidget(spec, appName, DateRangePreset.ALL);
  }

  @Override
  public DashboardEvaluationView previewDashboard(
      DashboardDefinition definition, DateRangePreset dateRange) {
    if (definition == null) {
      throw invalid("Dashboard definition is required");
    }
    var actor = context.requireActor();
    DateRangePreset preset = dateRange == null ? DateRangePreset.ALL : dateRange;
    Map<String, String> appNames =
        readOnly(() -> loadApplicationNames(actor.tenantId(), definition));
    List<WidgetResult> results =
        evaluateWidgets(definition.widgets(), appNames, preset, null);
    return new DashboardEvaluationView(
        "preview", "preview", "预览驾驶舱", null, clock.instant(), results);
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
    if (!admin && !capabilities().canView()) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "Analytics target discovery requires analytics permission");
    }
    if (!admin && (resources.isEmpty() || resources.size() > 16_384)) {
      return pluginEvaluator == null
          ? List.of()
          : List.copyOf(pluginEvaluator.listPluginTargets(tenantId));
    }
    List<TargetCandidate> candidates =
        readOnly(() -> loadTargetCandidates(tenantId, admin, resources));
    List<AnalyticsTargetPage> result = new ArrayList<>(candidates.size() + 4);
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
                            TEMPORAL_TYPES.contains(field.type()),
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
    if (pluginEvaluator != null) {
      result.addAll(pluginEvaluator.listPluginTargets(tenantId));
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
      @Nullable String resourceCode,
      DashboardDefinition definition,
      Map<String, String> appNames) {}

  private record TargetCandidate(
      String applicationId,
      String appName,
      String pageId,
      String pageName,
      String formId,
      String formName) {}

  private List<WidgetResult> evaluateWidgets(
      List<WidgetSpec> widgets,
      Map<String, String> appNames,
      DateRangePreset dateRange,
      @Nullable ResourceDataScope dashboardScope) {
    if (widgets == null || widgets.isEmpty()) {
      return List.of();
    }
    if (widgets.size() == 1) {
      WidgetSpec single = widgets.getFirst();
      String appName =
          single.applicationId() == null ? null : appNames.get(single.applicationId());
      return List.of(evaluateWidget(single, appName, dateRange, dashboardScope));
    }

    // Phase 1: Deduplicated form, field policy and identity-field resolution.
    Map<PageKey, ResolvedPage> resolvedPages = new LinkedHashMap<>();
    for (WidgetSpec spec : widgets) {
      if (spec.kind() == WidgetKind.SECTION
          || PluginAnalyticsSourceEvaluator.isPluginSource(spec.applicationId())) {
        continue;
      }
      PageKey pageKey = new PageKey(spec.applicationId(), spec.pageId());
      resolvedPages.computeIfAbsent(pageKey, this::resolvePage);
    }

    // Phase 2: Validate each widget and coalesce identical dataset scans across widgets.
    List<PlannedWidget> plans = new ArrayList<>(widgets.size());
    Map<ScanKey, CoalescedScan> scanBatches = new LinkedHashMap<>();
    Map<ScanKey, CoalescedCount> countBatches = new LinkedHashMap<>();
    Map<AlertListKey, CoalescedAlertList> alertBatches = new LinkedHashMap<>();

    for (WidgetSpec spec : widgets) {
      if (spec.kind() == WidgetKind.SECTION) {
        plans.add(PlannedWidget.immediate(evaluateSection(spec)));
        continue;
      }
      if (PluginAnalyticsSourceEvaluator.isPluginSource(spec.applicationId())) {
        WidgetResult pluginResult =
            pluginEvaluator == null
                ? WidgetResult.inaccessible(spec, "PLUGIN_UNAVAILABLE")
                : pluginEvaluator.evaluateWidget(
                    context.requireActor().tenantId(), spec, dateRange);
        plans.add(PlannedWidget.immediate(pluginResult));
        continue;
      }
      String appName = spec.applicationId() == null ? null : appNames.get(spec.applicationId());
      ResolvedPage page = resolvedPages.get(new PageKey(spec.applicationId(), spec.pageId()));
      if (page == null || page.errorReason() != null) {
        plans.add(
            PlannedWidget.immediate(
                WidgetResult.inaccessible(
                    spec, page == null ? "ACCESS_DENIED" : page.errorReason())));
        continue;
      }
      plans.add(
          planWidget(
              spec,
              appName,
              page,
              dateRange,
              scanBatches,
              countBatches,
              alertBatches));
    }

    // Remove redundant COUNT-only tasks whenever a full scan already covers the exact same key.
    countBatches.keySet().removeIf(scanBatches::containsKey);

    // Phase 3: Execute distinct coalesced scans/queries in bounded parallel.
    List<DataFetchTask> tasks = new ArrayList<>();
    for (CoalescedScan batch : scanBatches.values()) {
      tasks.add(
          () -> {
            try {
              batch.result =
                  scanAuthorized(
                      batch.page.form(),
                      List.copyOf(batch.fieldIds),
                      batch.filter,
                      dashboardScope,
                      batch.needsIdentityLabels);
            } catch (ApplicationFormException | AccessDeniedException ex) {
              batch.failureReason = failureReason(ex);
            }
          });
    }
    for (CoalescedCount batch : countBatches.values()) {
      tasks.add(
          () -> {
            try {
              batch.pageView =
                  pageWithOptionalScope(
                      batch.page.form(),
                      new ApplicationFormRecordPageQuery(
                          0, 1, batch.minimalProjection, batch.filter, List.of()),
                      dashboardScope,
                      false);
            } catch (ApplicationFormException | AccessDeniedException ex) {
              batch.failureReason = failureReason(ex);
            }
          });
    }
    for (CoalescedAlertList batch : alertBatches.values()) {
      tasks.add(
          () -> {
            try {
              batch.pageView =
                  pageWithOptionalScope(
                      batch.page.form(),
                      new ApplicationFormRecordPageQuery(
                          0,
                          batch.limit,
                          List.copyOf(batch.fieldIds),
                          batch.filter,
                          batch.sorts),
                      dashboardScope,
                      batch.needsIdentityLabels);
            } catch (ApplicationFormException | AccessDeniedException ex) {
              batch.failureReason = failureReason(ex);
            }
          });
    }
    executeTasksBoundedParallel(tasks);

    // Phase 4: Materialize every widget result in original order.
    List<WidgetResult> results = new ArrayList<>(plans.size());
    for (PlannedWidget plan : plans) {
      if (plan.immediateResult != null) {
        results.add(plan.immediateResult);
        continue;
      }
      try {
        results.add(materializePlannedWidget(plan, scanBatches, countBatches, alertBatches));
      } catch (ApplicationFormException | AccessDeniedException ex) {
        results.add(WidgetResult.inaccessible(plan.spec, failureReason(ex)));
      }
    }
    return results;
  }

  private ResolvedPage resolvePage(PageKey key) {
    try {
      PublishedApplicationForm form = resolver.resolve(key.applicationId(), key.pageId());
      resolver.requireRead(form);
      Map<String, FormFieldDefinition> fieldsById = new LinkedHashMap<>();
      for (FormFieldDefinition field : form.document().fields()) {
        if (field.persistent()) {
          fieldsById.put(field.fieldId(), field);
        }
      }
      Map<String, String> policy = contexts.forForm(form).fieldPermissions();
      Set<String> identityFields = FormRecordIdentityLabels.identityFieldIds(form.document());
      return new ResolvedPage(form, fieldsById, policy, identityFields, null);
    } catch (ApplicationFormException | AccessDeniedException ex) {
      return new ResolvedPage(null, Map.of(), Map.of(), Set.of(), failureReason(ex));
    }
  }

  private PlannedWidget planWidget(
      WidgetSpec spec,
      String applicationName,
      ResolvedPage page,
      DateRangePreset dateRange,
      Map<ScanKey, CoalescedScan> scanBatches,
      Map<ScanKey, CoalescedCount> countBatches,
      Map<AlertListKey, CoalescedAlertList> alertBatches) {
    PublishedApplicationForm form = page.form();
    Map<String, FormFieldDefinition> fieldsById = page.fieldsById();
    Map<String, String> policy = page.policy();
    if (!filterAllowed(spec.filter(), form, fieldsById, policy)) {
      return PlannedWidget.immediate(WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED"));
    }
    ApplicationFormRecordFilter effectiveFilter = spec.filter();
    if (dateRange != null && dateRange != DateRangePreset.ALL && spec.timeFieldId() != null) {
      FormFieldDefinition timeField = fieldsById.get(spec.timeFieldId());
      if (timeField == null || !isAnalyticsReadable(form, policy, timeField)) {
        return PlannedWidget.immediate(WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED"));
      }
      if (TEMPORAL_TYPES.contains(timeField.type())) {
        effectiveFilter = mergeDateRangeFilter(effectiveFilter, timeField, dateRange);
      }
    }
    final ApplicationFormRecordFilter finalFilter = effectiveFilter;
    ScanKey scanKey = new ScanKey(spec.applicationId(), spec.pageId(), finalFilter);

    return switch (spec.kind()) {
      case SECTION -> PlannedWidget.immediate(evaluateSection(spec));
      case KPI, GAUGE -> {
        if (spec.chartType() == ChartType.SPARKLINE && spec.timeFieldId() != null) {
          yield planSparklineWidget(spec, applicationName, page, scanKey, scanBatches);
        }
        if (spec.aggregation() == Aggregation.COUNT && spec.metricFieldId() == null) {
          List<String> minimal = firstReadableField(form, fieldsById, policy);
          countBatches.computeIfAbsent(
              scanKey, ignored -> new CoalescedCount(page, finalFilter, minimal));
          yield PlannedWidget.countKpi(spec, applicationName, page, scanKey);
        }
        FormFieldDefinition metricField = fieldsById.get(spec.metricFieldId());
        if (metricField == null || !isAnalyticsReadable(form, policy, metricField)) {
          yield PlannedWidget.immediate(WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED"));
        }
        if (spec.aggregation() != Aggregation.COUNT && !NUMERIC_TYPES.contains(metricField.type())) {
          yield PlannedWidget.immediate(WidgetResult.inaccessible(spec, "INVALID_METRIC_FIELD"));
        }
        registerScanProjection(
            scanBatches, scanKey, page, finalFilter, List.of(metricField.fieldId()));
        yield PlannedWidget.metricKpi(spec, applicationName, page, scanKey, metricField);
      }
      case TREND -> {
        FormFieldDefinition timeField = fieldsById.get(spec.timeFieldId());
        if (timeField == null || !isAnalyticsReadable(form, policy, timeField)) {
          yield PlannedWidget.immediate(WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED"));
        }
        if (!TEMPORAL_TYPES.contains(timeField.type())) {
          yield PlannedWidget.immediate(WidgetResult.inaccessible(spec, "INVALID_TIME_FIELD"));
        }
        FormFieldDefinition metricField = null;
        if (spec.metricFieldId() != null) {
          metricField = fieldsById.get(spec.metricFieldId());
          if (metricField == null || !isAnalyticsReadable(form, policy, metricField)) {
            yield PlannedWidget.immediate(WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED"));
          }
          if (spec.aggregation() != Aggregation.COUNT
              && !NUMERIC_TYPES.contains(metricField.type())) {
            yield PlannedWidget.immediate(WidgetResult.inaccessible(spec, "INVALID_METRIC_FIELD"));
          }
        }
        List<String> projection = new ArrayList<>();
        projection.add(timeField.fieldId());
        if (metricField != null && !metricField.fieldId().equals(timeField.fieldId())) {
          projection.add(metricField.fieldId());
        }
        registerScanProjection(scanBatches, scanKey, page, finalFilter, projection);
        yield PlannedWidget.trend(spec, applicationName, page, scanKey, timeField, metricField);
      }
      case BREAKDOWN -> {
        FormFieldDefinition groupField = fieldsById.get(spec.groupByFieldId());
        if (groupField == null || !isAnalyticsReadable(form, policy, groupField)) {
          yield PlannedWidget.immediate(WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED"));
        }
        FormFieldDefinition metricField = null;
        if (spec.metricFieldId() != null) {
          metricField = fieldsById.get(spec.metricFieldId());
          if (metricField == null || !isAnalyticsReadable(form, policy, metricField)) {
            yield PlannedWidget.immediate(WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED"));
          }
          if (spec.aggregation() != Aggregation.COUNT
              && !NUMERIC_TYPES.contains(metricField.type())) {
            yield PlannedWidget.immediate(WidgetResult.inaccessible(spec, "INVALID_METRIC_FIELD"));
          }
        }
        List<String> projection = new ArrayList<>();
        projection.add(groupField.fieldId());
        if (metricField != null && !metricField.fieldId().equals(groupField.fieldId())) {
          projection.add(metricField.fieldId());
        }
        registerScanProjection(scanBatches, scanKey, page, finalFilter, projection);
        yield PlannedWidget.breakdown(
            spec, applicationName, page, scanKey, groupField, metricField);
      }
      case ALERT_LIST -> {
        List<FormFieldDefinition> columns = resolveAlertListColumns(spec, form, fieldsById, policy);
        if (columns.isEmpty()) {
          yield PlannedWidget.immediate(WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED"));
        }
        List<ApplicationFormRecordSort> sorts = List.of();
        if (spec.sortFieldId() != null) {
          FormFieldDefinition sortField = fieldsById.get(spec.sortFieldId());
          if (sortField == null || !isAnalyticsReadable(form, policy, sortField)) {
            yield PlannedWidget.immediate(WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED"));
          }
          sorts = List.of(new ApplicationFormRecordSort(sortField.fieldId(), spec.sortDirection()));
        }
        final List<ApplicationFormRecordSort> finalSorts = sorts;
        List<String> fieldIds = columns.stream().map(FormFieldDefinition::fieldId).toList();
        AlertListKey alertKey =
            new AlertListKey(
                spec.applicationId(), spec.pageId(), finalFilter, finalSorts, spec.limit());
        CoalescedAlertList alertBatch =
            alertBatches.computeIfAbsent(
                alertKey,
                ignored -> new CoalescedAlertList(page, finalFilter, finalSorts, spec.limit()));
        alertBatch.fieldIds.addAll(fieldIds);
        if (needsIdentityLabels(page.identityFields(), fieldIds)) {
          alertBatch.needsIdentityLabels = true;
        }
        yield PlannedWidget.alertList(spec, applicationName, page, alertKey, columns);
      }
    };
  }

  private PlannedWidget planSparklineWidget(
      WidgetSpec spec,
      String applicationName,
      ResolvedPage page,
      ScanKey scanKey,
      Map<ScanKey, CoalescedScan> scanBatches) {
    PublishedApplicationForm form = page.form();
    Map<String, FormFieldDefinition> fieldsById = page.fieldsById();
    Map<String, String> policy = page.policy();
    FormFieldDefinition timeField = fieldsById.get(spec.timeFieldId());
    if (timeField == null || !isAnalyticsReadable(form, policy, timeField)) {
      return PlannedWidget.immediate(WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED"));
    }
    if (!TEMPORAL_TYPES.contains(timeField.type())) {
      return PlannedWidget.immediate(WidgetResult.inaccessible(spec, "INVALID_TIME_FIELD"));
    }
    FormFieldDefinition metricField = null;
    if (spec.metricFieldId() != null) {
      metricField = fieldsById.get(spec.metricFieldId());
      if (metricField == null || !isAnalyticsReadable(form, policy, metricField)) {
        return PlannedWidget.immediate(WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED"));
      }
      if (spec.aggregation() != Aggregation.COUNT && !NUMERIC_TYPES.contains(metricField.type())) {
        return PlannedWidget.immediate(WidgetResult.inaccessible(spec, "INVALID_METRIC_FIELD"));
      }
    }
    List<String> projection = new ArrayList<>();
    projection.add(timeField.fieldId());
    if (metricField != null && !metricField.fieldId().equals(timeField.fieldId())) {
      projection.add(metricField.fieldId());
    }
    registerScanProjection(scanBatches, scanKey, page, scanKey.filter(), projection);
    return PlannedWidget.sparkline(spec, applicationName, page, scanKey, timeField, metricField);
  }

  private static void registerScanProjection(
      Map<ScanKey, CoalescedScan> scanBatches,
      ScanKey scanKey,
      ResolvedPage page,
      ApplicationFormRecordFilter effectiveFilter,
      List<String> projection) {
    CoalescedScan batch =
        scanBatches.computeIfAbsent(
            scanKey, ignored -> new CoalescedScan(page, effectiveFilter));
    batch.fieldIds.addAll(projection);
    if (needsIdentityLabels(page.identityFields(), projection)) {
      batch.needsIdentityLabels = true;
    }
  }

  private WidgetResult materializePlannedWidget(
      PlannedWidget plan,
      Map<ScanKey, CoalescedScan> scanBatches,
      Map<ScanKey, CoalescedCount> countBatches,
      Map<AlertListKey, CoalescedAlertList> alertBatches) {
    return switch (plan.mode) {
      case COUNT_KPI -> {
        CoalescedScan fullScan = scanBatches.get(plan.scanKey);
        if (fullScan != null) {
          if (fullScan.failureReason != null) {
            yield WidgetResult.inaccessible(plan.spec, fullScan.failureReason);
          }
          yield buildCountKpiResult(
              plan.spec, plan.page.form(), plan.applicationName, fullScan.result.total());
        }
        CoalescedCount countBatch = countBatches.get(plan.scanKey);
        if (countBatch == null || countBatch.failureReason != null) {
          yield WidgetResult.inaccessible(
              plan.spec, countBatch == null ? "ACCESS_DENIED" : countBatch.failureReason);
        }
        yield buildCountKpiResult(
            plan.spec, plan.page.form(), plan.applicationName, countBatch.pageView.total());
      }
      case METRIC_KPI -> {
        CoalescedScan scan = scanBatches.get(plan.scanKey);
        if (scan == null || scan.failureReason != null) {
          yield WidgetResult.inaccessible(
              plan.spec, scan == null ? "ACCESS_DENIED" : scan.failureReason);
        }
        yield buildMetricKpiResult(
            plan.spec, plan.page.form(), plan.applicationName, plan.metricField, scan.result);
      }
      case SPARKLINE_KPI -> {
        CoalescedScan scan = scanBatches.get(plan.scanKey);
        if (scan == null || scan.failureReason != null) {
          yield WidgetResult.inaccessible(
              plan.spec, scan == null ? "ACCESS_DENIED" : scan.failureReason);
        }
        yield buildSparklineKpiResult(
            plan.spec,
            plan.page.form(),
            plan.applicationName,
            plan.timeField,
            plan.metricField,
            scan.result);
      }
      case TREND -> {
        CoalescedScan scan = scanBatches.get(plan.scanKey);
        if (scan == null || scan.failureReason != null) {
          yield WidgetResult.inaccessible(
              plan.spec, scan == null ? "ACCESS_DENIED" : scan.failureReason);
        }
        yield buildTrendResult(
            plan.spec,
            plan.page.form(),
            plan.applicationName,
            plan.timeField,
            plan.metricField,
            scan.result);
      }
      case BREAKDOWN -> {
        CoalescedScan scan = scanBatches.get(plan.scanKey);
        if (scan == null || scan.failureReason != null) {
          yield WidgetResult.inaccessible(
              plan.spec, scan == null ? "ACCESS_DENIED" : scan.failureReason);
        }
        yield buildBreakdownResult(
            plan.spec,
            plan.page.form(),
            plan.applicationName,
            plan.groupField,
            plan.metricField,
            scan.result);
      }
      case ALERT_LIST -> {
        CoalescedAlertList batch = alertBatches.get(plan.alertKey);
        if (batch == null || batch.failureReason != null) {
          yield WidgetResult.inaccessible(
              plan.spec, batch == null ? "ACCESS_DENIED" : batch.failureReason);
        }
        yield buildAlertListResult(
            plan.spec, plan.page.form(), plan.applicationName, plan.columns, batch.pageView);
      }
      case IMMEDIATE -> plan.immediateResult;
    };
  }

  private void executeTasksBoundedParallel(List<DataFetchTask> tasks) {
    if (tasks.isEmpty()) {
      return;
    }
    if (tasks.size() == 1) {
      tasks.getFirst().run();
      return;
    }
    WorkerContextSnapshot snapshot = WorkerContextSnapshot.capture();
    Semaphore concurrencyGate = new Semaphore(MAX_DASHBOARD_CONCURRENCY);
    List<CompletableFuture<Void>> futures = new ArrayList<>(tasks.size());
    for (DataFetchTask task : tasks) {
      futures.add(
          CompletableFuture.runAsync(
              () -> {
                concurrencyGate.acquireUninterruptibly();
                try {
                  snapshot.runWithContext(task);
                } finally {
                  concurrencyGate.release();
                }
              },
              dashboardExecutor));
    }
    try {
      CompletableFuture.allOf(futures.toArray(CompletableFuture[]::new)).join();
    } catch (CompletionException ex) {
      if (ex.getCause() instanceof RuntimeException runtimeException) {
        throw runtimeException;
      }
      throw ex;
    }
  }

  private static boolean needsIdentityLabels(
      Set<String> identityFields, Collection<String> projectedFieldIds) {
    if (identityFields == null || identityFields.isEmpty() || projectedFieldIds == null) {
      return false;
    }
    for (String fieldId : projectedFieldIds) {
      if (identityFields.contains(fieldId)) {
        return true;
      }
    }
    return false;
  }

  private static List<FormFieldDefinition> resolveAlertListColumns(
      WidgetSpec spec,
      PublishedApplicationForm form,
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
    return columns;
  }

  WidgetResult evaluateWidget(WidgetSpec spec, String applicationName) {
    return evaluateWidget(spec, applicationName, DateRangePreset.ALL, null);
  }

  WidgetResult evaluateWidget(
      WidgetSpec spec, String applicationName, DateRangePreset dateRange) {
    return evaluateWidget(spec, applicationName, dateRange, null);
  }

  WidgetResult evaluateWidget(
      WidgetSpec spec,
      String applicationName,
      DateRangePreset dateRange,
      @Nullable ResourceDataScope dashboardScope) {
    if (spec.kind() == WidgetKind.SECTION) {
      return evaluateSection(spec);
    }
    if (PluginAnalyticsSourceEvaluator.isPluginSource(spec.applicationId())) {
      return pluginEvaluator == null
          ? WidgetResult.inaccessible(spec, "PLUGIN_UNAVAILABLE")
          : pluginEvaluator.evaluateWidget(context.requireActor().tenantId(), spec, dateRange);
    }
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

    ApplicationFormRecordFilter effectiveFilter = spec.filter();
    if (dateRange != null && dateRange != DateRangePreset.ALL && spec.timeFieldId() != null) {
      FormFieldDefinition timeField = fieldsById.get(spec.timeFieldId());
      if (timeField == null || !isAnalyticsReadable(form, policy, timeField)) {
        return WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED");
      }
      if (TEMPORAL_TYPES.contains(timeField.type())) {
        effectiveFilter = mergeDateRangeFilter(effectiveFilter, timeField, dateRange);
      }
    }

    try {
      return switch (spec.kind()) {
        case KPI ->
            evaluateKpi(
                spec, form, applicationName, fieldsById, policy, effectiveFilter, dashboardScope);
        case GAUGE ->
            evaluateGauge(
                spec, form, applicationName, fieldsById, policy, effectiveFilter, dashboardScope);
        case BREAKDOWN ->
            evaluateBreakdown(
                spec, form, applicationName, fieldsById, policy, effectiveFilter, dashboardScope);
        case TREND ->
            evaluateTrend(
                spec, form, applicationName, fieldsById, policy, effectiveFilter, dashboardScope);
        case ALERT_LIST ->
            evaluateAlertList(
                spec, form, applicationName, fieldsById, policy, effectiveFilter, dashboardScope);
        case SECTION -> evaluateSection(spec);
      };
    } catch (ApplicationFormException | AccessDeniedException ex) {
      return WidgetResult.inaccessible(spec, failureReason(ex));
    }
  }

  private WidgetResult evaluateSection(WidgetSpec spec) {
    return new WidgetResult(
        spec.widgetId(),
        spec.title(),
        spec.kind(),
        null,
        null,
        null,
        null,
        null,
        null,
        spec.tone(),
        spec.span(),
        true,
        null,
        0L,
        false,
        null,
        List.of(),
        List.of(),
        List.of(),
        null,
        null,
        null,
        spec.subtitle());
  }

  private WidgetResult evaluateKpi(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      Map<String, FormFieldDefinition> fieldsById,
      Map<String, String> policy,
      ApplicationFormRecordFilter filter,
      @Nullable ResourceDataScope dashboardScope) {
    if (spec.chartType() == ChartType.SPARKLINE && spec.timeFieldId() != null) {
      return evaluateSparklineKpi(
          spec, form, applicationName, fieldsById, policy, filter, dashboardScope);
    }
    if (spec.aggregation() == Aggregation.COUNT && spec.metricFieldId() == null) {
      List<String> minimalProjection = firstReadableField(form, fieldsById, policy);
      ApplicationFormRecordPageView page =
          pageWithOptionalScope(
              form,
              new ApplicationFormRecordPageQuery(0, 1, minimalProjection, filter, List.of()),
              dashboardScope,
              false);
      return buildCountKpiResult(spec, form, applicationName, page.total());
    }

    FormFieldDefinition metricField = fieldsById.get(spec.metricFieldId());
    if (metricField == null || !isAnalyticsReadable(form, policy, metricField)) {
      return WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED");
    }
    if (spec.aggregation() != Aggregation.COUNT && !NUMERIC_TYPES.contains(metricField.type())) {
      return WidgetResult.inaccessible(spec, "INVALID_METRIC_FIELD");
    }

    ScanResult scan =
        scanAuthorized(form, List.of(metricField.fieldId()), filter, dashboardScope, false);
    return buildMetricKpiResult(spec, form, applicationName, metricField, scan);
  }

  private WidgetResult buildCountKpiResult(
      WidgetSpec spec, PublishedApplicationForm form, String applicationName, long total) {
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
        total,
        false,
        BigDecimal.valueOf(total),
        List.of(),
        List.of(),
        List.of(),
        spec.chartType(),
        spec.timeGranularity(),
        spec.targetValue(),
        spec.subtitle());
  }

  private WidgetResult buildMetricKpiResult(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      FormFieldDefinition metricField,
      ScanResult scan) {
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
        List.of(),
        spec.chartType(),
        spec.timeGranularity(),
        spec.targetValue(),
        spec.subtitle());
  }

  private WidgetResult evaluateGauge(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      Map<String, FormFieldDefinition> fieldsById,
      Map<String, String> policy,
      ApplicationFormRecordFilter filter,
      @Nullable ResourceDataScope dashboardScope) {
    return evaluateKpi(
        spec, form, applicationName, fieldsById, policy, filter, dashboardScope);
  }

  private WidgetResult evaluateSparklineKpi(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      Map<String, FormFieldDefinition> fieldsById,
      Map<String, String> policy,
      ApplicationFormRecordFilter filter,
      @Nullable ResourceDataScope dashboardScope) {
    FormFieldDefinition timeField = fieldsById.get(spec.timeFieldId());
    if (timeField == null || !isAnalyticsReadable(form, policy, timeField)) {
      return WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED");
    }
    if (!TEMPORAL_TYPES.contains(timeField.type())) {
      return WidgetResult.inaccessible(spec, "INVALID_TIME_FIELD");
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
    projection.add(timeField.fieldId());
    if (metricField != null && !metricField.fieldId().equals(timeField.fieldId())) {
      projection.add(metricField.fieldId());
    }
    ScanResult scan = scanAuthorized(form, projection, filter, dashboardScope, false);
    return buildSparklineKpiResult(spec, form, applicationName, timeField, metricField, scan);
  }

  private WidgetResult buildSparklineKpiResult(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      FormFieldDefinition timeField,
      @Nullable FormFieldDefinition metricField,
      ScanResult scan) {
    TimeGranularity granularity =
        spec.timeGranularity() == null ? TimeGranularity.DAY : spec.timeGranularity();
    NumericAccumulator overall = new NumericAccumulator();
    Map<String, BucketAccumulator> groups = new LinkedHashMap<>();
    for (ApplicationFormRecordView record : scan.records()) {
      accumulateOverall(overall, spec.aggregation(), metricField, record);
      LocalDate date = parseTemporalDate(record.values().get(timeField.fieldId()));
      if (date == null) {
        continue;
      }
      String key = formatTimeBucketKey(date, granularity);
      BucketAccumulator bucket =
          groups.computeIfAbsent(key, ignored -> new BucketAccumulator(key, key));
      accumulateBucket(bucket, spec.aggregation(), metricField, record);
    }
    List<BreakdownBucket> buckets = finalizeTrendBuckets(groups, spec.aggregation(), spec.limit());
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
        overall.result(spec.aggregation()),
        buckets,
        List.of(),
        List.of(),
        spec.chartType(),
        granularity,
        spec.targetValue(),
        spec.subtitle());
  }

  private WidgetResult evaluateTrend(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      Map<String, FormFieldDefinition> fieldsById,
      Map<String, String> policy,
      ApplicationFormRecordFilter filter,
      @Nullable ResourceDataScope dashboardScope) {
    FormFieldDefinition timeField = fieldsById.get(spec.timeFieldId());
    if (timeField == null || !isAnalyticsReadable(form, policy, timeField)) {
      return WidgetResult.inaccessible(spec, "FIELD_ACCESS_DENIED");
    }
    if (!TEMPORAL_TYPES.contains(timeField.type())) {
      return WidgetResult.inaccessible(spec, "INVALID_TIME_FIELD");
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
    projection.add(timeField.fieldId());
    if (metricField != null && !metricField.fieldId().equals(timeField.fieldId())) {
      projection.add(metricField.fieldId());
    }
    ScanResult scan = scanAuthorized(form, projection, filter, dashboardScope, false);
    return buildTrendResult(spec, form, applicationName, timeField, metricField, scan);
  }

  private WidgetResult buildTrendResult(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      FormFieldDefinition timeField,
      @Nullable FormFieldDefinition metricField,
      ScanResult scan) {
    TimeGranularity granularity =
        spec.timeGranularity() == null ? TimeGranularity.MONTH : spec.timeGranularity();
    Map<String, BucketAccumulator> groups = new LinkedHashMap<>();
    for (ApplicationFormRecordView record : scan.records()) {
      LocalDate date = parseTemporalDate(record.values().get(timeField.fieldId()));
      if (date == null) {
        continue;
      }
      String key = formatTimeBucketKey(date, granularity);
      BucketAccumulator bucket =
          groups.computeIfAbsent(key, ignored -> new BucketAccumulator(key, key));
      accumulateBucket(bucket, spec.aggregation(), metricField, record);
    }
    List<BreakdownBucket> buckets = finalizeTrendBuckets(groups, spec.aggregation(), spec.limit());
    BigDecimal grandTotal =
        buckets.stream()
            .map(BreakdownBucket::value)
            .filter(v -> v != null && v.signum() > 0)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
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
        buckets,
        List.of(),
        List.of(),
        spec.chartType(),
        granularity,
        spec.targetValue(),
        spec.subtitle());
  }

  private WidgetResult evaluateBreakdown(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      Map<String, FormFieldDefinition> fieldsById,
      Map<String, String> policy,
      ApplicationFormRecordFilter filter,
      @Nullable ResourceDataScope dashboardScope) {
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
    boolean includeIdentity =
        needsIdentityLabels(FormRecordIdentityLabels.identityFieldIds(form.document()), projection);
    ScanResult scan = scanAuthorized(form, projection, filter, dashboardScope, includeIdentity);
    return buildBreakdownResult(spec, form, applicationName, groupField, metricField, scan);
  }

  private WidgetResult buildBreakdownResult(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      FormFieldDefinition groupField,
      @Nullable FormFieldDefinition metricField,
      ScanResult scan) {
    Map<String, String> liveRefLabels =
        resolveLiveReferenceLabels(form, groupField, scan.records());

    Map<String, BucketAccumulator> groups = new LinkedHashMap<>();
    for (ApplicationFormRecordView record : scan.records()) {
      Object rawGroup = record.values().get(groupField.fieldId());
      String key = rawGroup == null ? "__EMPTY__" : String.valueOf(rawGroup);
      String label = resolveDisplayLabel(record, groupField, rawGroup, liveRefLabels);
      BucketAccumulator bucket =
          groups.computeIfAbsent(key, ignored -> new BucketAccumulator(key, label));
      accumulateBucket(bucket, spec.aggregation(), metricField, record);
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
        List.of(),
        spec.chartType(),
        spec.timeGranularity(),
        spec.targetValue(),
        spec.subtitle());
  }

  private WidgetResult evaluateAlertList(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      Map<String, FormFieldDefinition> fieldsById,
      Map<String, String> policy,
      ApplicationFormRecordFilter filter,
      @Nullable ResourceDataScope dashboardScope) {
    List<FormFieldDefinition> columns = resolveAlertListColumns(spec, form, fieldsById, policy);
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
    boolean includeIdentity =
        needsIdentityLabels(FormRecordIdentityLabels.identityFieldIds(form.document()), fieldIds);
    ApplicationFormRecordPageView page =
        pageWithOptionalScope(
            form,
            new ApplicationFormRecordPageQuery(0, spec.limit(), fieldIds, filter, sorts),
            dashboardScope,
            includeIdentity);
    return buildAlertListResult(spec, form, applicationName, columns, page);
  }

  private WidgetResult buildAlertListResult(
      WidgetSpec spec,
      PublishedApplicationForm form,
      String applicationName,
      List<FormFieldDefinition> columns,
      ApplicationFormRecordPageView page) {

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
        rows,
        spec.chartType(),
        spec.timeGranularity(),
        spec.targetValue(),
        spec.subtitle());
  }

  private ApplicationFormRecordFilter mergeDateRangeFilter(
      ApplicationFormRecordFilter existing,
      FormFieldDefinition timeField,
      DateRangePreset preset) {
    LocalDate today = LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC);
    LocalDate start =
        switch (preset) {
          case LAST_7_DAYS -> today.minusDays(6);
          case LAST_30_DAYS -> today.minusDays(29);
          case THIS_MONTH -> today.withDayOfMonth(1);
          case THIS_QUARTER ->
              today.withMonth(((today.getMonthValue() - 1) / 3) * 3 + 1).withDayOfMonth(1);
          case THIS_YEAR -> today.withDayOfYear(1);
          case ALL -> null;
        };
    if (start == null) {
      return existing;
    }
    Object boundary =
        timeField.type() == FormFieldType.DATETIME
            ? start.atStartOfDay(ZoneOffset.UTC).toInstant().toString()
            : start.toString();
    ApplicationFormRecordFilter rangeFilter =
        new ApplicationFormRecordFilter(
            ApplicationFormRecordFilterOperator.GREATER_THAN_OR_EQUAL,
            timeField.fieldId(),
            List.of(boundary),
            List.of());
    if (existing == null) {
      return rangeFilter;
    }
    return new ApplicationFormRecordFilter(
        ApplicationFormRecordFilterOperator.AND, null, List.of(), List.of(existing, rangeFilter));
  }

  private static void accumulateOverall(
      NumericAccumulator overall,
      Aggregation aggregation,
      @Nullable FormFieldDefinition metricField,
      ApplicationFormRecordView record) {
    if (metricField == null || aggregation == Aggregation.COUNT) {
      if (metricField == null || record.values().get(metricField.fieldId()) != null) {
        overall.addCountOnly();
      }
    } else {
      BigDecimal number = toBigDecimal(record.values().get(metricField.fieldId()));
      if (number != null) {
        overall.add(number);
      }
    }
  }

  private static void accumulateBucket(
      BucketAccumulator bucket,
      Aggregation aggregation,
      @Nullable FormFieldDefinition metricField,
      ApplicationFormRecordView record) {
    if (metricField == null || aggregation == Aggregation.COUNT) {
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

  private static List<BreakdownBucket> finalizeTrendBuckets(
      Map<String, BucketAccumulator> groups, Aggregation aggregation, int limit) {
    List<BreakdownBucket> sorted = new ArrayList<>(groups.size());
    for (BucketAccumulator bucket : groups.values()) {
      BigDecimal metricValue = bucket.accumulator.result(aggregation);
      sorted.add(new BreakdownBucket(bucket.key, bucket.label, bucket.totalCount(), metricValue, null));
    }
    sorted.sort(Comparator.comparing(BreakdownBucket::key));
    int fromIndex = Math.max(0, sorted.size() - limit);
    List<BreakdownBucket> windowed = sorted.subList(fromIndex, sorted.size());
    BigDecimal grandTotal =
        windowed.stream()
            .map(BreakdownBucket::value)
            .filter(v -> v != null && v.signum() > 0)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    List<BreakdownBucket> result = new ArrayList<>(windowed.size());
    for (BreakdownBucket bucket : windowed) {
      BigDecimal share =
          grandTotal.signum() > 0 && bucket.value() != null
              ? bucket.value().divide(grandTotal, 4, RoundingMode.HALF_UP)
              : BigDecimal.ZERO;
      result.add(
          new BreakdownBucket(bucket.key(), bucket.label(), bucket.count(), bucket.value(), share));
    }
    return result;
  }

  private static @Nullable LocalDate parseTemporalDate(Object raw) {
    if (raw == null) {
      return null;
    }
    if (raw instanceof LocalDate localDate) {
      return localDate;
    }
    if (raw instanceof LocalDateTime localDateTime) {
      return localDateTime.toLocalDate();
    }
    if (raw instanceof Instant instant) {
      return LocalDate.ofInstant(instant, ZoneOffset.UTC);
    }
    if (raw instanceof OffsetDateTime offsetDateTime) {
      return offsetDateTime.toLocalDate();
    }
    if (raw instanceof ZonedDateTime zonedDateTime) {
      return zonedDateTime.toLocalDate();
    }
    String text = String.valueOf(raw).trim();
    if (text.isEmpty()) {
      return null;
    }
    try {
      if (text.length() == 10) {
        return LocalDate.parse(text);
      }
      return OffsetDateTime.parse(text).toLocalDate();
    } catch (DateTimeParseException ignored) {
      try {
        return Instant.parse(text).atOffset(ZoneOffset.UTC).toLocalDate();
      } catch (DateTimeParseException ignoredAgain) {
        try {
          return LocalDateTime.parse(text).toLocalDate();
        } catch (DateTimeParseException ignoredThird) {
          if (text.length() >= 10) {
            try {
              return LocalDate.parse(text.substring(0, 10));
            } catch (DateTimeParseException ignoredFourth) {
              return null;
            }
          }
          return null;
        }
      }
    }
  }

  private static String formatTimeBucketKey(LocalDate date, TimeGranularity granularity) {
    return switch (granularity) {
      case DAY -> date.toString();
      case WEEK -> {
        int weekYear = date.get(WeekFields.ISO.weekBasedYear());
        int week = date.get(WeekFields.ISO.weekOfWeekBasedYear());
        yield String.format(Locale.ROOT, "%04d-W%02d", weekYear, week);
      }
      case MONTH -> date.format(MONTH_FORMAT);
      case QUARTER -> {
        int quarter = ((date.getMonthValue() - 1) / 3) + 1;
        yield String.format(Locale.ROOT, "%04d-Q%d", date.getYear(), quarter);
      }
      case YEAR -> String.format(Locale.ROOT, "%04d", date.getYear());
    };
  }

  private ApplicationFormRecordPageView pageWithOptionalScope(
      PublishedApplicationForm form,
      ApplicationFormRecordPageQuery query,
      @Nullable ResourceDataScope dashboardScope,
      boolean includeIdentityLabels) {
    return queries.page(form, query, dashboardScope, includeIdentityLabels);
  }

  private ScanResult scanAuthorized(
      PublishedApplicationForm form,
      List<String> projection,
      ApplicationFormRecordFilter filter,
      @Nullable ResourceDataScope dashboardScope,
      boolean includeIdentityLabels) {
    List<ApplicationFormRecordView> records = new ArrayList<>();
    long total = 0L;
    int pageNumber = 0;
    boolean truncated = false;
    while (records.size() < MAX_SCAN_ROWS) {
      int batchSize = Math.min(PAGE_BATCH_SIZE, MAX_SCAN_ROWS - records.size());
      ApplicationFormRecordPageView page =
          pageWithOptionalScope(
              form,
              new ApplicationFormRecordPageQuery(
                  pageNumber, batchSize, projection, filter, List.of()),
              dashboardScope,
              includeIdentityLabels);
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
      if (spec.applicationId() != null
          && !PluginAnalyticsSourceEvaluator.isPluginSource(spec.applicationId())) {
        appIds.add(spec.applicationId());
      }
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

  private @Nullable String loadSingleApplicationName(String tenantId, String applicationId) {
    if (PluginAnalyticsSourceEvaluator.isPluginSource(applicationId)) {
      if (pluginEvaluator != null) {
        return pluginEvaluator.resolvePluginDisplayName(tenantId, applicationId);
      }
      String pluginId =
          applicationId.substring(PluginAnalyticsSourceEvaluator.PLUGIN_APP_PREFIX.length()).trim();
      return pluginId.isEmpty() ? "插件数据源" : pluginId + "（插件数据源）";
    }
    return em.createQuery(
            "select a.name from WorkspaceApplication a "
                + "where a.tenantId = :tenant and a.id = :id",
            String.class)
        .setParameter("tenant", tenantId)
        .setParameter("id", applicationId)
        .setMaxResults(1)
        .getResultStream()
        .findFirst()
        .orElse(null);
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
    DashboardStatus status = parseStatus(entity.getStatus());
    return new DashboardView(
        entity.getId(),
        entity.getCode(),
        entity.getName(),
        entity.getDescription(),
        entity.getSortOrder(),
        readDefinition(entity.getDefinitionJson()),
        entity.getVersion(),
        entity.getCreatedAt(),
        entity.getUpdatedAt(),
        status,
        entity.getResourceId(),
        entity.getResourceCode(),
        entity.getManagedKey(),
        entity.getLifecycleGeneration(),
        entity.getNavDirectoryId());
  }

  private static DashboardStatus parseStatus(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return DashboardStatus.PUBLISHED;
    }
    try {
      return DashboardStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ignored) {
      return DashboardStatus.PUBLISHED;
    }
  }

  private Set<String> currentResources() {
    var authorization = AuthorizationContextHolder.getContext();
    if (authorization == null || authorization.getResources() == null) {
      return Set.of();
    }
    return Set.copyOf(authorization.getResources());
  }

  private boolean canAccessDashboard(
      ApplicationAnalyticsDashboardEntity entity, boolean manager, Set<String> grantedResources) {
    if (manager) {
      return true;
    }
    if (parseStatus(entity.getStatus()) != DashboardStatus.PUBLISHED) {
      return false;
    }
    if (entity.getResourceCode() != null && !entity.getResourceCode().isBlank()) {
      return grantedResources.contains(entity.getResourceCode())
          || grantedResources.contains(entity.getResourceCode() + ".view");
    }
    return grantedResources.contains(ApplicationWorkbenchResources.ANALYTICS_VIEW);
  }

  private void requireDashboardReadAccess(ApplicationAnalyticsDashboardEntity entity) {
    AnalyticsCapabilitiesView caps = capabilities();
    boolean manager =
        caps.canManage()
            || caps.canCreate()
            || caps.canEdit()
            || caps.canPublish()
            || caps.canDelete();
    if (!canAccessDashboard(entity, manager, currentResources())) {
      throw new ApplicationFormException(
          ApplicationFormErrorCode.RESOURCE_ACCESS_DENIED,
          "Current account is not authorized to view this analytics dashboard");
    }
  }

  private @Nullable ResourceDataScope resolveDashboardDataScope(
      final @Nullable String dashboardResourceCode) {
    if (dashboardResourceCode == null || dashboardResourceCode.isBlank()) {
      return null;
    }
    var authorization = AuthorizationContextHolder.getContext();
    if (authorization == null || authorization.getResourceDataScopes() == null) {
      return null;
    }
    return authorization.getResourceDataScopes().get(dashboardResourceCode);
  }

  private ManagedTenantResourceView prepareManagedDashboardResource(
      ApplicationAnalyticsDashboardEntity entity) {
    String tenantId = entity.getTenantId();
    ApplicationAnalyticsNavStateEntity navState =
        em.find(ApplicationAnalyticsNavStateEntity.class, tenantId);
    String rootName =
        navState == null || navState.getRootName() == null
            ? "经营分析驾驶舱"
            : navState.getRootName();
    String rootIcon =
        navState == null || navState.getRootIcon() == null
            ? "DashboardOutlined"
            : navState.getRootIcon();
    LocalizedText rootNameLoc =
        navState == null ? null : readLocalized(navState.getRootNameLocalizationJson());
    String parentPlatformCode =
        navState == null ? null : navState.getTenantParentCode();
    Long navRevision =
        navState != null && navState.getNavigationRevision() > 0
            ? navState.getNavigationRevision()
            : null;

    if (navRevision == null) {
      ManagedTenantResourceView root =
          managedResources.prepare(
              new ManagedTenantResourceCommand(
                  tenantId,
                  ANALYTICS_NAV_ROOT_KEY,
                  ANALYTICS_NAV_ROOT_CODE,
                  rootName,
                  ResourceType.GROUP,
                  null,
                  parentPlatformCode,
                  null,
                  null,
                  rootIcon,
                  85,
                  null,
                  rootNameLoc,
                  null,
                  null));
      if (!root.enabled()) {
        managedResources.activate(tenantId, ANALYTICS_NAV_ROOT_KEY);
      }
    }

    String parentManagedKey = ANALYTICS_NAV_ROOT_KEY;
    if (entity.getNavDirectoryId() != null) {
      ApplicationAnalyticsNavDirectoryEntity dir =
          em.find(ApplicationAnalyticsNavDirectoryEntity.class, entity.getNavDirectoryId());
      if (dir != null && tenantId.equals(dir.getTenantId())) {
        parentManagedKey = dir.getManagedKey();
      }
    }

    String managedKey =
        entity.getManagedKey() != null && !entity.getManagedKey().isBlank()
            ? entity.getManagedKey()
            : "analytics:dashboard:" + entity.getId();
    String code =
        entity.getResourceCode() != null && !entity.getResourceCode().isBlank()
            ? entity.getResourceCode()
            : "app.analytics.dashboard." + stableSuffix(entity.getId());
    String path = "/app/analytics/view/" + entity.getId();

    ManagedTenantResourceView page =
        managedResources.prepare(
            new ManagedTenantResourceCommand(
                tenantId,
                managedKey,
                code,
                entity.getName(),
                ResourceType.PAGE,
                parentManagedKey,
                null,
                ApplicationWorkbenchResources.ANALYTICS_HOST,
                path,
                "DashboardOutlined",
                entity.getSortOrder(),
                entity.getDescription(),
                null,
                navRevision == null ? null : ANALYTICS_NAV_ROOT_KEY,
                navRevision));

    managedResources.prepare(
        new ManagedTenantResourceCommand(
            tenantId,
            managedKey + ":view",
            code + ".view",
            "查看驾驶舱",
            ResourceType.ACTION,
            managedKey,
            null,
            null,
            null,
            "EyeOutlined",
            10,
            null,
            new LocalizedText(
                "查看驾驶舱", "zh-CN", Map.of("zh-CN", "查看驾驶舱", "en-US", "View Dashboard")),
            null,
            null));
    managedResources.prepare(
        new ManagedTenantResourceCommand(
            tenantId,
            managedKey + ":drill",
            code + ".drill",
            "钻取明细",
            ResourceType.ACTION,
            managedKey,
            null,
            null,
            null,
            "NodeIndexOutlined",
            20,
            null,
            new LocalizedText(
                "钻取明细", "zh-CN", Map.of("zh-CN", "钻取明细", "en-US", "Drill Down")),
            null,
            null));
    return page;
  }

  static PermissionPageDescriptor buildDashboardPermissionDescriptor() {
    Map<String, PermissionModelDescriptor.Field> properties = new LinkedHashMap<>();
    for (var base : RecordSystemField.values()) {
      boolean temporal = base.type() == LogicalFieldType.DATETIME;
      properties.put(
          base.storageCode(),
          new PermissionModelDescriptor.Field(
              temporal ? "java.time.Instant" : "java.lang.String",
              base.title(),
              temporal ? COMPARABLE_OPS : EQUALITY_OPS,
              List.of(),
              true));
    }
    var model =
        new PermissionModelDescriptor(
            ANALYTICS_DASHBOARD_MODEL_KEY,
            true,
            false,
            "created_by",
            "created_org_dept_id",
            properties);
    return new PermissionPageDescriptor(List.of(model));
  }

  private AnalyticsNavigationView buildNavigationView(String tenantId) {
    ApplicationAnalyticsNavStateEntity state =
        em.find(ApplicationAnalyticsNavStateEntity.class, tenantId);
    List<AnalyticsNavDirectoryView> dirs =
        findNavDirectories(tenantId).stream()
            .map(
                d ->
                    new AnalyticsNavDirectoryView(
                        d.getId(),
                        d.getParentId(),
                        d.getCode(),
                        d.getName(),
                        readLocalized(d.getNameLocalizationJson()),
                        d.getIcon(),
                        d.getSortOrder()))
            .toList();
    List<AnalyticsNavPlacementView> placements =
        em.createQuery(
                "from ApplicationAnalyticsDashboardEntity d where d.tenantId = :tenant "
                    + "and d.status = 'PUBLISHED' order by d.sortOrder asc, d.updatedAt desc, d.id asc",
                ApplicationAnalyticsDashboardEntity.class)
            .setParameter("tenant", tenantId)
            .getResultList()
            .stream()
            .map(
                d ->
                    new AnalyticsNavPlacementView(
                        d.getId(),
                        d.getCode(),
                        d.getName(),
                        d.getResourceCode(),
                        d.getNavDirectoryId(),
                        d.getSortOrder()))
            .toList();
    return new AnalyticsNavigationView(
        state == null ? "经营分析驾驶舱" : state.getRootName(),
        state == null ? null : readLocalized(state.getRootNameLocalizationJson()),
        state == null ? "DashboardOutlined" : state.getRootIcon(),
        state == null ? null : state.getTenantParentCode(),
        state == null ? 0L : state.getNavigationRevision(),
        dirs,
        placements);
  }

  private List<ApplicationAnalyticsNavDirectoryEntity> findNavDirectories(String tenantId) {
    return em.createQuery(
            "from ApplicationAnalyticsNavDirectoryEntity d where d.tenantId = :tenant "
                + "order by d.sortOrder asc, d.id asc",
            ApplicationAnalyticsNavDirectoryEntity.class)
        .setParameter("tenant", tenantId)
        .getResultList();
  }

  private static void validateNavDirectoryTree(
      Map<String, ApplicationAnalyticsNavDirectoryEntity> dirsById) {
    for (ApplicationAnalyticsNavDirectoryEntity dir : dirsById.values()) {
      int depth = 1;
      String cursor = dir.getParentId();
      Set<String> visited = new HashSet<>();
      visited.add(dir.getId());
      while (cursor != null) {
        if (!dirsById.containsKey(cursor)) {
          throw invalid("Parent analytics directory does not exist: " + cursor);
        }
        if (!visited.add(cursor)) {
          throw invalid("Analytics navigation directories cannot contain cycles");
        }
        if (++depth > MAX_NAV_DEPTH) {
          throw invalid("Analytics navigation directory depth exceeds limit of " + MAX_NAV_DEPTH);
        }
        cursor = dirsById.get(cursor).getParentId();
      }
    }
  }

  private static List<ApplicationAnalyticsNavDirectoryEntity> topologicalOrder(
      Map<String, ApplicationAnalyticsNavDirectoryEntity> dirsById) {
    List<ApplicationAnalyticsNavDirectoryEntity> ordered = new ArrayList<>(dirsById.size());
    Set<String> emitted = new HashSet<>();
    var queue = new ArrayDeque<>(dirsById.values());
    int guard = dirsById.size() * dirsById.size() + 1;
    while (!queue.isEmpty() && guard-- > 0) {
      var next = queue.poll();
      if (next.getParentId() == null || emitted.contains(next.getParentId())) {
        ordered.add(next);
        emitted.add(next.getId());
      } else {
        queue.add(next);
      }
    }
    return ordered;
  }

  private static String stableSuffix(String raw) {
    try {
      byte[] digest =
          MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
      StringBuilder sb = new StringBuilder(16);
      for (int i = 0; i < 8; i++) {
        sb.append(String.format("%02x", digest[i]));
      }
      return sb.toString();
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 unavailable", ex);
    }
  }

  private @Nullable String writeLocalized(@Nullable LocalizedText text) {
    if (text == null) {
      return null;
    }
    try {
      return objectMapper.writeValueAsString(text);
    } catch (JsonProcessingException ex) {
      throw invalid("Unable to serialize localized text", ex);
    }
  }

  private @Nullable LocalizedText readLocalized(@Nullable String json) {
    if (json == null || json.isBlank()) {
      return null;
    }
    try {
      return objectMapper.readValue(json, LocalizedText.class);
    } catch (JsonProcessingException ex) {
      return null;
    }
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

  private record PageKey(@Nullable String applicationId, @Nullable String pageId) {}

  private record ResolvedPage(
      @Nullable PublishedApplicationForm form,
      Map<String, FormFieldDefinition> fieldsById,
      Map<String, String> policy,
      Set<String> identityFields,
      @Nullable String errorReason) {}

  private record ScanKey(
      @Nullable String applicationId,
      @Nullable String pageId,
      @Nullable ApplicationFormRecordFilter filter) {}

  private record AlertListKey(
      @Nullable String applicationId,
      @Nullable String pageId,
      @Nullable ApplicationFormRecordFilter filter,
      List<ApplicationFormRecordSort> sorts,
      int limit) {}

  private static final class CoalescedScan {
    final ResolvedPage page;
    final @Nullable ApplicationFormRecordFilter filter;
    final Set<String> fieldIds = new LinkedHashSet<>();
    boolean needsIdentityLabels;
    ScanResult result;
    String failureReason;

    CoalescedScan(ResolvedPage page, @Nullable ApplicationFormRecordFilter filter) {
      this.page = page;
      this.filter = filter;
    }
  }

  private static final class CoalescedCount {
    final ResolvedPage page;
    final @Nullable ApplicationFormRecordFilter filter;
    final List<String> minimalProjection;
    ApplicationFormRecordPageView pageView;
    String failureReason;

    CoalescedCount(
        ResolvedPage page,
        @Nullable ApplicationFormRecordFilter filter,
        List<String> minimalProjection) {
      this.page = page;
      this.filter = filter;
      this.minimalProjection = minimalProjection;
    }
  }

  private static final class CoalescedAlertList {
    final ResolvedPage page;
    final @Nullable ApplicationFormRecordFilter filter;
    final List<ApplicationFormRecordSort> sorts;
    final int limit;
    final Set<String> fieldIds = new LinkedHashSet<>();
    boolean needsIdentityLabels;
    ApplicationFormRecordPageView pageView;
    String failureReason;

    CoalescedAlertList(
        ResolvedPage page,
        @Nullable ApplicationFormRecordFilter filter,
        List<ApplicationFormRecordSort> sorts,
        int limit) {
      this.page = page;
      this.filter = filter;
      this.sorts = sorts;
      this.limit = limit;
    }
  }

  private enum PlanMode {
    IMMEDIATE,
    COUNT_KPI,
    METRIC_KPI,
    SPARKLINE_KPI,
    TREND,
    BREAKDOWN,
    ALERT_LIST
  }

  private static final class PlannedWidget {
    final PlanMode mode;
    final WidgetSpec spec;
    final @Nullable String applicationName;
    final @Nullable ResolvedPage page;
    final @Nullable ScanKey scanKey;
    final @Nullable AlertListKey alertKey;
    final @Nullable FormFieldDefinition metricField;
    final @Nullable FormFieldDefinition timeField;
    final @Nullable FormFieldDefinition groupField;
    final List<FormFieldDefinition> columns;
    final @Nullable WidgetResult immediateResult;

    private PlannedWidget(
        PlanMode mode,
        @Nullable WidgetSpec spec,
        @Nullable String applicationName,
        @Nullable ResolvedPage page,
        @Nullable ScanKey scanKey,
        @Nullable AlertListKey alertKey,
        @Nullable FormFieldDefinition metricField,
        @Nullable FormFieldDefinition timeField,
        @Nullable FormFieldDefinition groupField,
        List<FormFieldDefinition> columns,
        @Nullable WidgetResult immediateResult) {
      this.mode = mode;
      this.spec = spec;
      this.applicationName = applicationName;
      this.page = page;
      this.scanKey = scanKey;
      this.alertKey = alertKey;
      this.metricField = metricField;
      this.timeField = timeField;
      this.groupField = groupField;
      this.columns = columns;
      this.immediateResult = immediateResult;
    }

    static PlannedWidget immediate(WidgetResult result) {
      return new PlannedWidget(
          PlanMode.IMMEDIATE, null, null, null, null, null, null, null, null, List.of(), result);
    }

    static PlannedWidget countKpi(
        WidgetSpec spec, String appName, ResolvedPage page, ScanKey scanKey) {
      return new PlannedWidget(
          PlanMode.COUNT_KPI, spec, appName, page, scanKey, null, null, null, null, List.of(), null);
    }

    static PlannedWidget metricKpi(
        WidgetSpec spec,
        String appName,
        ResolvedPage page,
        ScanKey scanKey,
        FormFieldDefinition metricField) {
      return new PlannedWidget(
          PlanMode.METRIC_KPI,
          spec,
          appName,
          page,
          scanKey,
          null,
          metricField,
          null,
          null,
          List.of(),
          null);
    }

    static PlannedWidget sparkline(
        WidgetSpec spec,
        String appName,
        ResolvedPage page,
        ScanKey scanKey,
        FormFieldDefinition timeField,
        @Nullable FormFieldDefinition metricField) {
      return new PlannedWidget(
          PlanMode.SPARKLINE_KPI,
          spec,
          appName,
          page,
          scanKey,
          null,
          metricField,
          timeField,
          null,
          List.of(),
          null);
    }

    static PlannedWidget trend(
        WidgetSpec spec,
        String appName,
        ResolvedPage page,
        ScanKey scanKey,
        FormFieldDefinition timeField,
        @Nullable FormFieldDefinition metricField) {
      return new PlannedWidget(
          PlanMode.TREND,
          spec,
          appName,
          page,
          scanKey,
          null,
          metricField,
          timeField,
          null,
          List.of(),
          null);
    }

    static PlannedWidget breakdown(
        WidgetSpec spec,
        String appName,
        ResolvedPage page,
        ScanKey scanKey,
        FormFieldDefinition groupField,
        @Nullable FormFieldDefinition metricField) {
      return new PlannedWidget(
          PlanMode.BREAKDOWN,
          spec,
          appName,
          page,
          scanKey,
          null,
          metricField,
          null,
          groupField,
          List.of(),
          null);
    }

    static PlannedWidget alertList(
        WidgetSpec spec,
        String appName,
        ResolvedPage page,
        AlertListKey alertKey,
        List<FormFieldDefinition> columns) {
      return new PlannedWidget(
          PlanMode.ALERT_LIST,
          spec,
          appName,
          page,
          null,
          alertKey,
          null,
          null,
          null,
          columns,
          null);
    }
  }

  @FunctionalInterface
  private interface DataFetchTask {
    void run();
  }

  private record WorkerContextSnapshot(
      Thread callerThread,
      @Nullable AuthorizationContext authorization,
      @Nullable Object tenantContext,
      @Nullable Object userContext,
      @Nullable String resourcePolicy,
      @Nullable SecurityContext securityContext,
      @Nullable LocaleContext localeContext) {

    static WorkerContextSnapshot capture() {
      return new WorkerContextSnapshot(
          Thread.currentThread(),
          AuthorizationContextHolder.getContext(),
          RequestContextHolder.getContext(RequestContextHolder.TENANT_CONTEXT_KEY, Object.class),
          RequestContextHolder.getContext(RequestContextHolder.USER_CONTEXT_KEY, Object.class),
          ResourcePolicyContext.get(),
          SecurityContextHolder.getContext(),
          LocaleContextHolder.getLocaleContext());
    }

    void runWithContext(DataFetchTask task) {
      if (Thread.currentThread() == callerThread) {
        task.run();
        return;
      }
      try {
        if (authorization != null) {
          RequestContextHolder.setContext(
              RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, authorization);
        }
        if (tenantContext != null) {
          RequestContextHolder.setContext(
              RequestContextHolder.TENANT_CONTEXT_KEY, tenantContext);
        }
        if (userContext != null) {
          RequestContextHolder.setContext(RequestContextHolder.USER_CONTEXT_KEY, userContext);
        }
        if (resourcePolicy != null) {
          ResourcePolicyContext.set(resourcePolicy);
        }
        if (securityContext != null) {
          SecurityContextHolder.setContext(securityContext);
        }
        if (localeContext != null) {
          LocaleContextHolder.setLocaleContext(localeContext);
        }
        task.run();
      } finally {
        RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
        RequestContextHolder.clearContext(RequestContextHolder.TENANT_CONTEXT_KEY);
        RequestContextHolder.clearContext(RequestContextHolder.USER_CONTEXT_KEY);
        ResourcePolicyContext.clear();
        SecurityContextHolder.clearContext();
        LocaleContextHolder.resetLocaleContext();
      }
    }
  }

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
