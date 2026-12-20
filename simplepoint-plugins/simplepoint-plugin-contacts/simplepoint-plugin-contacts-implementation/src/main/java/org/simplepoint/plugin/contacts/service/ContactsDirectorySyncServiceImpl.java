package org.simplepoint.plugin.contacts.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.plugin.contacts.api.ContactsDirectorySyncService;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.ContactsModels.ExternalContactScope;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectionTestResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorCapabilitiesView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorInput;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorRuntimeConfig;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorType;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryFetchResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncDiffItem;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncExecutionView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncLogView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncMode;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncStatus;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryUserRecord;
import org.simplepoint.plugin.contacts.api.ExternalDirectoryConnector;
import org.simplepoint.plugin.contacts.api.entity.DirectoryConnectorEntity;
import org.simplepoint.plugin.contacts.api.entity.DirectorySyncLogEntity;
import org.simplepoint.plugin.contacts.api.entity.ExternalContactEntity;
import org.simplepoint.plugin.contacts.repository.ContactsDirectorySyncRepository;
import org.simplepoint.plugin.contacts.service.ContactsServiceSupport.ActorScope;
import org.simplepoint.plugin.contacts.service.connector.LdapDirectoryConnector;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Manages tenant-scoped external enterprise directory sync connectors (WeCom, DingTalk, Feishu,
 * LDAP/AD), executing all outbound directory calls strictly outside database transactions.
 */
@Service
public class ContactsDirectorySyncServiceImpl implements ContactsDirectorySyncService {

  private static final int MAX_DIFF_PREVIEW_ITEMS = 200;
  private static final int MAX_FIELD_MAPPING_LENGTH = 4000;
  private static final TypeReference<Map<String, String>> STRING_MAP_TYPE =
      new TypeReference<>() {};

  private final ContactsDirectorySyncRepository repository;
  private final ContactsDirectory directory;
  private final ContactsCredentialCipher cipher;
  private final DirectoryEndpointSafetyValidator endpointValidator;
  private final Map<DirectoryConnectorType, ExternalDirectoryConnector> connectors;
  private final TransactionTemplate writeTx;
  private final Clock clock;
  private final ObjectMapper objectMapper = new ObjectMapper();

  /** Creates the contacts directory sync service backed by all registered SPI connectors. */
  @Autowired
  public ContactsDirectorySyncServiceImpl(
      final ContactsDirectorySyncRepository repository,
      final ContactsDirectory directory,
      final ContactsCredentialCipher cipher,
      final DirectoryEndpointSafetyValidator endpointValidator,
      final List<ExternalDirectoryConnector> connectors,
      @Autowired(required = false) final PlatformTransactionManager transactionManager) {
    this(
        repository,
        directory,
        cipher,
        endpointValidator,
        connectors,
        transactionManager,
        Clock.systemUTC());
  }

  ContactsDirectorySyncServiceImpl(
      final ContactsDirectorySyncRepository repository,
      final ContactsDirectory directory,
      final ContactsCredentialCipher cipher,
      final DirectoryEndpointSafetyValidator endpointValidator,
      final List<ExternalDirectoryConnector> connectors,
      final PlatformTransactionManager transactionManager,
      final Clock clock) {
    this.repository = repository;
    this.directory = directory;
    this.cipher = cipher;
    this.endpointValidator = endpointValidator;
    this.connectors = indexConnectors(connectors);
    this.writeTx = transactionManager == null ? null : new TransactionTemplate(transactionManager);
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  @Override
  public DirectoryConnectorCapabilitiesView capabilities() {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    boolean canManage = hasConnectorManageAccess(actor, tenant);
    boolean canView = canManage || hasConnectorViewAccess(actor);
    return new DirectoryConnectorCapabilitiesView(
        actor.scopeType().name(),
        actor.tenantId(),
        canView,
        canManage,
        List.of(DirectoryConnectorType.values()));
  }

  @Override
  public Page<DirectoryConnectorView> queryConnectorsPage(
      final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    requireViewAccess(actor, tenant);
    Page<DirectoryConnectorEntity> page =
        repository.queryConnectorsPage(actor.tenantId(), filters, pageable);
    List<DirectoryConnectorView> content = page.getContent().stream().map(this::toView).toList();
    return new PageImpl<>(content, page.getPageable(), page.getTotalElements());
  }

  @Override
  public DirectoryConnectorView getConnector(final String id) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    requireViewAccess(actor, tenant);
    DirectoryConnectorEntity entity = requireConnectorEntity(actor.tenantId(), id);
    return toView(entity);
  }

  @Override
  public DirectoryConnectorView createConnector(final DirectoryConnectorInput input) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    requireManageAccess(actor, tenant);
    ValidatedConnectorInput validated = validateInput(input, true);

    return inWriteTx(
        () -> {
          if (repository.findConnectorByCode(actor.tenantId(), validated.code()).isPresent()) {
            throw new ContactsException(
                409,
                "CONTACTS_CONNECTOR_CODE_EXISTS",
                "contacts.error.connectorCodeExists",
                "目录连接器编码已存在");
          }
          final Instant now = clock.instant();
          DirectoryConnectorEntity entity = new DirectoryConnectorEntity();
          entity.setId(UUID.randomUUID().toString());
          entity.setTenantId(actor.tenantId());
          entity.setCode(validated.code());
          applyValidatedFields(entity, validated);
          entity.setEncryptedSecret(cipher.encrypt(validated.secret()));
          entity.setCreatedAt(now);
          entity.setUpdatedAt(now);
          DirectoryConnectorEntity saved = repository.saveConnector(entity);
          return toView(saved);
        });
  }

  @Override
  public DirectoryConnectorView updateConnector(
      final String id, final DirectoryConnectorInput input) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    requireManageAccess(actor, tenant);
    String connectorId =
        ContactsServiceSupport.requireId(id, "CONTACTS_INVALID_ID", "contacts.error.invalidId");
    ValidatedConnectorInput validated = validateInput(input, false);

    return inWriteTx(
        () -> {
          DirectoryConnectorEntity entity = requireConnectorEntity(actor.tenantId(), connectorId);
          if (!entity.getCode().equalsIgnoreCase(validated.code())) {
            repository
                .findConnectorByCode(actor.tenantId(), validated.code())
                .filter(other -> !other.getId().equals(entity.getId()))
                .ifPresent(
                    other -> {
                      throw new ContactsException(
                          409,
                          "CONTACTS_CONNECTOR_CODE_EXISTS",
                          "contacts.error.connectorCodeExists",
                          "目录连接器编码已存在");
                    });
            entity.setCode(validated.code());
          }
          applyValidatedFields(entity, validated);
          if (validated.secret() != null) {
            entity.setEncryptedSecret(cipher.encrypt(validated.secret()));
          }
          entity.setUpdatedAt(clock.instant());
          DirectoryConnectorEntity saved = repository.saveConnector(entity);
          return toView(saved);
        });
  }

  @Override
  public void deleteConnector(final String id) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    requireManageAccess(actor, tenant);
    String connectorId =
        ContactsServiceSupport.requireId(id, "CONTACTS_INVALID_ID", "contacts.error.invalidId");
    inWriteTx(
        () -> {
          requireConnectorEntity(actor.tenantId(), connectorId);
          repository.softDeleteConnector(actor.tenantId(), connectorId, clock.instant());
          return null;
        });
  }

  /** Executes outbound directory connectivity probe strictly OUTSIDE any database transaction. */
  @Override
  public DirectoryConnectionTestResult testConnection(final String id) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    requireManageAccess(actor, tenant);
    DirectoryConnectorEntity entity = requireConnectorEntity(actor.tenantId(), id);
    DirectoryConnectorRuntimeConfig runtime = toRuntimeConfig(entity);
    ExternalDirectoryConnector connector = resolveConnector(runtime.connectorType());
    return connector.testConnection(runtime);
  }

  /** Executes remote directory fetch strictly OUTSIDE any database transaction, then logs dry-run diff. */
  @Override
  public DirectorySyncExecutionView previewSync(final String id) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    requireManageAccess(actor, tenant);
    return runSync(actor, tenant, id, DirectorySyncMode.DRY_RUN, false);
  }

  /** Executes remote directory fetch strictly OUTSIDE any database transaction, then merges atomically. */
  @Override
  public DirectorySyncExecutionView executeSync(final String id) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    requireManageAccess(actor, tenant);
    return runSync(actor, tenant, id, null, true);
  }

  @Override
  public Page<DirectorySyncLogView> querySyncLogsPage(
      final String connectorId, final Map<String, String> filters, final Pageable pageable) {
    ActorScope actor = ContactsServiceSupport.currentActor();
    TenantSummary tenant = ContactsServiceSupport.requireOrganizationDirectory(directory, actor);
    requireViewAccess(actor, tenant);
    String normalizedConnectorId = ContactsServiceSupport.trimToNull(connectorId);
    if (normalizedConnectorId != null) {
      requireConnectorEntity(actor.tenantId(), normalizedConnectorId);
    }
    Page<DirectorySyncLogEntity> page =
        repository.querySyncLogsPage(actor.tenantId(), normalizedConnectorId, filters, pageable);
    List<DirectorySyncLogView> content = page.getContent().stream().map(this::toLogView).toList();
    return new PageImpl<>(content, page.getPageable(), page.getTotalElements());
  }

  private DirectorySyncExecutionView runSync(
      final ActorScope actor,
      final TenantSummary tenant,
      final String id,
      final DirectorySyncMode modeOverride,
      final boolean requireEnabled) {
    DirectoryConnectorEntity connectorEntity = requireConnectorEntity(actor.tenantId(), id);
    if (requireEnabled && !connectorEntity.isEnabled()) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_CONNECTOR_DISABLED",
          "contacts.error.connectorDisabled",
          "目录连接器已停用，请先启用后再执行同步");
    }
    DirectorySyncMode effectiveMode =
        modeOverride != null ? modeOverride : parseSyncMode(connectorEntity.getSyncMode());
    DirectoryConnectorRuntimeConfig runtime = toRuntimeConfig(connectorEntity);
    ExternalDirectoryConnector spi = resolveConnector(runtime.connectorType());
    Instant startedAt = clock.instant();

    DirectoryFetchResult fetched;
    try {
      fetched = spi.fetchDirectory(runtime);
    } catch (RuntimeException ex) {
      Instant finishedAt = clock.instant();
      String safeError = sanitizeErrorMessage(ex);
      DirectorySyncLogEntity failedLog =
          inWriteTx(
              () -> {
                DirectorySyncLogEntity log = new DirectorySyncLogEntity();
                log.setId(UUID.randomUUID().toString());
                log.setConnectorId(connectorEntity.getId());
                log.setTenantId(actor.tenantId());
                log.setConnectorType(runtime.connectorType().name());
                log.setMode(effectiveMode.name());
                log.setStatus(DirectorySyncStatus.FAILED.name());
                log.setDepartmentsFetched(0);
                log.setUsersFetched(0);
                log.setCreatedCount(0);
                log.setUpdatedCount(0);
                log.setSkippedCount(0);
                log.setDiffPreviewJson("[]");
                log.setErrorMessage(safeError);
                log.setStartedAt(startedAt);
                log.setFinishedAt(finishedAt);
                log.setOperatorId(actor.userId());
                DirectorySyncLogEntity savedLog = repository.saveSyncLog(log);

                repository
                    .findConnector(actor.tenantId(), connectorEntity.getId())
                    .ifPresent(
                        stored -> {
                          stored.setLastSyncAt(finishedAt);
                          stored.setLastSyncStatus(DirectorySyncStatus.FAILED.name());
                          stored.setLastSyncSummary(ContactsServiceSupport.trimMax(safeError, 1000));
                          stored.setUpdatedAt(finishedAt);
                          repository.saveConnector(stored);
                        });
                return savedLog;
              });
      return new DirectorySyncExecutionView(
          failedLog.getId(),
          connectorEntity.getId(),
          runtime.connectorType(),
          effectiveMode,
          DirectorySyncStatus.FAILED,
          0,
          0,
          0,
          0,
          0,
          List.of(),
          safeError,
          startedAt,
          finishedAt);
    }

    Instant finishedAt = clock.instant();
    return inWriteTx(
        () -> persistSyncResult(actor, tenant, connectorEntity, runtime, effectiveMode, fetched, startedAt, finishedAt));
  }

  private DirectorySyncExecutionView persistSyncResult(
      final ActorScope actor,
      final TenantSummary tenant,
      final DirectoryConnectorEntity connectorEntity,
      final DirectoryConnectorRuntimeConfig runtime,
      final DirectorySyncMode effectiveMode,
      final DirectoryFetchResult fetched,
      final Instant startedAt,
      final Instant finishedAt) {
    String prefix = sourceKeyPrefix(runtime.connectorType(), runtime.code());
    List<ExternalContactEntity> existingList =
        repository.findSyncedExternalContactsByPrefix(actor.workspace(), prefix);
    Map<String, ExternalContactEntity> existingByKey = new LinkedHashMap<>();
    for (ExternalContactEntity existing : existingList) {
      if (existing.getExternalSourceKey() != null) {
        existingByKey.put(existing.getExternalSourceKey(), existing);
      }
    }

    int created = 0;
    int updated = 0;
    int skipped = 0;
    List<DirectorySyncDiffItem> diffPreview = new ArrayList<>();
    String defaultCompany = ContactsServiceSupport.trimMax(tenant.tenantName(), 160);
    String groupLabel = ContactsServiceSupport.trimMax(runtime.name(), 80);

    for (DirectoryUserRecord user : fetched.users()) {
      if (user == null
          || ContactsServiceSupport.trimToNull(user.externalId()) == null
          || ContactsServiceSupport.trimToNull(user.name()) == null) {
        skipped++;
        continue;
      }
      String externalKey = prefix + user.externalId().trim();
      String nextName = ContactsServiceSupport.trimMax(user.name(), 120);
      String nextDept = ContactsServiceSupport.trimMax(user.departmentName(), 120);
      String nextTitle = ContactsServiceSupport.trimMax(user.jobTitle(), 120);
      String nextPhone = ContactsServiceSupport.trimMax(user.phone(), 40);
      String nextEmail = normalizeEmailOrNull(user.email());
      String nextRemark = buildSyncRemark(runtime.connectorType(), user.employeeNo());

      ExternalContactEntity existing = existingByKey.get(externalKey);
      if (existing == null) {
        created++;
        if (diffPreview.size() < MAX_DIFF_PREVIEW_ITEMS) {
          diffPreview.add(
              new DirectorySyncDiffItem(
                  "CREATE",
                  externalKey,
                  nextName,
                  nextDept,
                  nextPhone,
                  nextEmail,
                  List.of("name", "department", "jobTitle", "phone", "email")));
        }
        if (effectiveMode == DirectorySyncMode.MERGE_EXTERNAL_CONTACTS) {
          ExternalContactEntity entity = new ExternalContactEntity();
          entity.setId(UUID.randomUUID().toString());
          entity.setWorkspace(actor.workspace());
          entity.setTenantId(actor.tenantId());
          entity.setOwnerUserId(actor.userId());
          entity.setScopeType(ExternalContactScope.SHARED.name());
          entity.setExternalSourceKey(externalKey);
          entity.setName(nextName);
          entity.setCompany(defaultCompany);
          entity.setDepartment(nextDept);
          entity.setJobTitle(nextTitle);
          entity.setPhoneNumber(nextPhone);
          entity.setEmail(nextEmail);
          entity.setGroupName(groupLabel);
          entity.setRemark(nextRemark);
          entity.setCreatedAt(finishedAt);
          entity.setUpdatedAt(finishedAt);
          entity.setCreatedBy(actor.userId());
          entity.setUpdatedBy(actor.userId());
          repository.saveExternalContact(entity);
        }
      } else {
        List<String> changedFields =
            detectChangedFields(
                existing,
                nextName,
                defaultCompany,
                nextDept,
                nextTitle,
                nextPhone,
                nextEmail,
                groupLabel,
                nextRemark);
        if (changedFields.isEmpty()) {
          skipped++;
          if (diffPreview.size() < MAX_DIFF_PREVIEW_ITEMS) {
            diffPreview.add(
                new DirectorySyncDiffItem(
                    "SKIP", externalKey, nextName, nextDept, nextPhone, nextEmail, List.of()));
          }
        } else {
          updated++;
          if (diffPreview.size() < MAX_DIFF_PREVIEW_ITEMS) {
            diffPreview.add(
                new DirectorySyncDiffItem(
                    "UPDATE", externalKey, nextName, nextDept, nextPhone, nextEmail, changedFields));
          }
          if (effectiveMode == DirectorySyncMode.MERGE_EXTERNAL_CONTACTS) {
            existing.setName(nextName);
            existing.setCompany(defaultCompany);
            existing.setDepartment(nextDept);
            existing.setJobTitle(nextTitle);
            existing.setPhoneNumber(nextPhone);
            existing.setEmail(nextEmail);
            existing.setGroupName(groupLabel);
            existing.setRemark(nextRemark);
            existing.setUpdatedAt(finishedAt);
            existing.setUpdatedBy(actor.userId());
            repository.saveExternalContact(existing);
          }
        }
      }
    }

    String diffJson = serializeDiffPreview(diffPreview);
    final String summary =
        String.format(
            Locale.ROOT,
            "%s: depts=%d, users=%d, created=%d, updated=%d, skipped=%d",
            effectiveMode.name(),
            fetched.departments().size(),
            fetched.users().size(),
            created,
            updated,
            skipped);

    DirectorySyncLogEntity log = new DirectorySyncLogEntity();
    log.setId(UUID.randomUUID().toString());
    log.setConnectorId(connectorEntity.getId());
    log.setTenantId(actor.tenantId());
    log.setConnectorType(runtime.connectorType().name());
    log.setMode(effectiveMode.name());
    log.setStatus(DirectorySyncStatus.SUCCEEDED.name());
    log.setDepartmentsFetched(fetched.departments().size());
    log.setUsersFetched(fetched.users().size());
    log.setCreatedCount(created);
    log.setUpdatedCount(updated);
    log.setSkippedCount(skipped);
    log.setDiffPreviewJson(diffJson);
    log.setErrorMessage(null);
    log.setStartedAt(startedAt);
    log.setFinishedAt(finishedAt);
    log.setOperatorId(actor.userId());
    DirectorySyncLogEntity savedLog = repository.saveSyncLog(log);

    repository
        .findConnector(actor.tenantId(), connectorEntity.getId())
        .ifPresent(
            stored -> {
              stored.setLastSyncAt(finishedAt);
              stored.setLastSyncStatus(DirectorySyncStatus.SUCCEEDED.name());
              stored.setLastSyncSummary(ContactsServiceSupport.trimMax(summary, 1000));
              stored.setUpdatedAt(finishedAt);
              repository.saveConnector(stored);
            });

    return new DirectorySyncExecutionView(
        savedLog.getId(),
        connectorEntity.getId(),
        runtime.connectorType(),
        effectiveMode,
        DirectorySyncStatus.SUCCEEDED,
        fetched.departments().size(),
        fetched.users().size(),
        created,
        updated,
        skipped,
        List.copyOf(diffPreview),
        null,
        startedAt,
        finishedAt);
  }

  private ValidatedConnectorInput validateInput(
      final DirectoryConnectorInput input, final boolean creating) {
    if (input == null || input.connectorType() == null) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_CONNECTOR_INVALID", "contacts.error.connectorInvalid", "目录连接器类型不能为空");
    }
    String code = ContactsServiceSupport.trimToNull(input.code());
    String name = ContactsServiceSupport.trimToNull(input.name());
    if (code == null || !code.matches("^[A-Za-z0-9._-]{2,64}$")) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_CONNECTOR_INVALID_CODE",
          "contacts.error.connectorInvalidCode",
          "连接器编码需为 2-64 位字母、数字或 ._- 字符");
    }
    if (name == null || name.codePointCount(0, name.length()) > 120) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_CONNECTOR_INVALID_NAME",
          "contacts.error.connectorInvalidName",
          "连接器名称不能为空且长度不能超过 120 个字符");
    }
    DirectoryConnectorType type = input.connectorType();
    ExternalDirectoryConnector spi = resolveConnector(type);

    String endpointUrl = ContactsServiceSupport.trimToNull(input.endpointUrl());
    String corpOrTenantId = ContactsServiceSupport.trimToNull(input.corpOrTenantId());
    String appKeyOrBindDn = ContactsServiceSupport.trimToNull(input.appKeyOrBindDn());
    String secret = ContactsServiceSupport.trimToNull(input.secret());
    String baseDn = ContactsServiceSupport.trimToNull(input.baseDn());
    String userFilter = ContactsServiceSupport.trimToNull(input.userFilter());
    String deptFilter = ContactsServiceSupport.trimToNull(input.deptFilter());

    if (type == DirectoryConnectorType.LDAP) {
      endpointUrl = endpointValidator.validateLdapEndpoint(endpointUrl).toString();
      baseDn = DirectoryEndpointSafetyValidator.validateLdapDn(baseDn, "LDAP Base DN");
      if (appKeyOrBindDn != null) {
        appKeyOrBindDn =
            DirectoryEndpointSafetyValidator.validateLdapDn(appKeyOrBindDn, "LDAP Bind DN");
      }
      if (userFilter != null) {
        userFilter =
            DirectoryEndpointSafetyValidator.validateLdapFilter(
                userFilter, LdapDirectoryConnector.DEFAULT_USER_FILTER);
      }
      if (deptFilter != null) {
        deptFilter =
            DirectoryEndpointSafetyValidator.validateLdapFilter(
                deptFilter, LdapDirectoryConnector.DEFAULT_DEPT_FILTER);
      }
    } else {
      if (endpointUrl == null) {
        endpointUrl = spi.defaultEndpointUrl();
      }
      endpointUrl = endpointValidator.validateHttpEndpoint(endpointUrl).toString();
      if (type == DirectoryConnectorType.WECOM && corpOrTenantId == null) {
        throw ContactsServiceSupport.badRequest(
            "CONTACTS_CONNECTOR_CONFIG_INVALID",
            "contacts.error.connectorConfigInvalid",
            "企业微信连接器必须填写 CorpID");
      }
      if ((type == DirectoryConnectorType.DINGTALK || type == DirectoryConnectorType.FEISHU)
          && appKeyOrBindDn == null) {
        throw ContactsServiceSupport.badRequest(
            "CONTACTS_CONNECTOR_CONFIG_INVALID",
            "contacts.error.connectorConfigInvalid",
            "钉钉/飞书连接器必须填写 AppKey / AppID");
      }
      if (creating && secret == null) {
        throw ContactsServiceSupport.badRequest(
            "CONTACTS_CONNECTOR_SECRET_REQUIRED",
            "contacts.error.connectorSecretRequired",
            "新建目录连接器必须配置密钥凭据");
      }
    }

    String normalizedMapping = validateFieldMappingJson(input.fieldMappingJson());
    DirectorySyncMode syncMode =
        input.syncMode() == null ? DirectorySyncMode.DRY_RUN : input.syncMode();
    boolean enabled = input.enabled() == null || input.enabled();

    return new ValidatedConnectorInput(
        code,
        name,
        type,
        endpointUrl,
        ContactsServiceSupport.trimMax(corpOrTenantId, 160),
        ContactsServiceSupport.trimMax(appKeyOrBindDn, 255),
        secret,
        ContactsServiceSupport.trimMax(baseDn, 255),
        ContactsServiceSupport.trimMax(userFilter, 512),
        ContactsServiceSupport.trimMax(deptFilter, 512),
        normalizedMapping,
        syncMode,
        enabled);
  }

  private String validateFieldMappingJson(final String rawJson) {
    String trimmed = ContactsServiceSupport.trimToNull(rawJson);
    if (trimmed == null) {
      return null;
    }
    if (trimmed.length() > MAX_FIELD_MAPPING_LENGTH) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_CONNECTOR_INVALID_MAPPING",
          "contacts.error.connectorInvalidMapping",
          "字段映射 JSON 长度不能超过 4000 个字符");
    }
    try {
      Map<String, String> parsed = objectMapper.readValue(trimmed, STRING_MAP_TYPE);
      return objectMapper.writeValueAsString(parsed);
    } catch (IOException ex) {
      throw ContactsServiceSupport.badRequest(
          "CONTACTS_CONNECTOR_INVALID_MAPPING",
          "contacts.error.connectorInvalidMapping",
          "字段映射必须为合法的 JSON 字符串键值对象");
    }
  }

  private static void applyValidatedFields(
      final DirectoryConnectorEntity entity, final ValidatedConnectorInput validated) {
    entity.setName(validated.name());
    entity.setConnectorType(validated.connectorType().name());
    entity.setEndpointUrl(validated.endpointUrl());
    entity.setCorpOrTenantId(validated.corpOrTenantId());
    entity.setAppKeyOrBindDn(validated.appKeyOrBindDn());
    entity.setBaseDn(validated.baseDn());
    entity.setUserFilter(validated.userFilter());
    entity.setDeptFilter(validated.deptFilter());
    entity.setFieldMappingJson(validated.fieldMappingJson());
    entity.setSyncMode(validated.syncMode().name());
    entity.setEnabled(validated.enabled());
  }

  private DirectoryConnectorEntity requireConnectorEntity(
      final String tenantId, final String id) {
    String connectorId =
        ContactsServiceSupport.requireId(id, "CONTACTS_INVALID_ID", "contacts.error.invalidId");
    return repository
        .findConnector(tenantId, connectorId)
        .orElseThrow(
            () ->
                new ContactsException(
                    404,
                    "CONTACTS_CONNECTOR_NOT_FOUND",
                    "contacts.error.connectorNotFound",
                    "未找到指定的企业目录连接器"));
  }

  private ExternalDirectoryConnector resolveConnector(final DirectoryConnectorType type) {
    ExternalDirectoryConnector connector = connectors.get(type);
    if (connector == null) {
      throw new ContactsException(
          501,
          "CONTACTS_CONNECTOR_UNSUPPORTED",
          "contacts.error.connectorUnsupported",
          "暂未安装该类型的目录连接器适配器");
    }
    return connector;
  }

  private DirectoryConnectorRuntimeConfig toRuntimeConfig(final DirectoryConnectorEntity entity) {
    Map<String, String> mapping = parseFieldMapping(entity.getFieldMappingJson());
    return new DirectoryConnectorRuntimeConfig(
        entity.getId(),
        entity.getTenantId(),
        entity.getCode(),
        entity.getName(),
        parseConnectorType(entity.getConnectorType()),
        entity.getEndpointUrl(),
        entity.getCorpOrTenantId(),
        entity.getAppKeyOrBindDn(),
        cipher.decrypt(entity.getEncryptedSecret()),
        entity.getBaseDn(),
        entity.getUserFilter(),
        entity.getDeptFilter(),
        mapping);
  }

  private Map<String, String> parseFieldMapping(final String json) {
    if (json == null || json.isBlank()) {
      return Map.of();
    }
    try {
      Map<String, String> parsed = objectMapper.readValue(json, STRING_MAP_TYPE);
      return parsed == null ? Map.of() : Map.copyOf(parsed);
    } catch (IOException ex) {
      return Map.of();
    }
  }

  private DirectoryConnectorView toView(final DirectoryConnectorEntity entity) {
    boolean secretConfigured =
        entity.getEncryptedSecret() != null && !entity.getEncryptedSecret().isBlank();
    return new DirectoryConnectorView(
        entity.getId(),
        entity.getCode(),
        entity.getName(),
        parseConnectorType(entity.getConnectorType()),
        entity.getEndpointUrl(),
        entity.getCorpOrTenantId(),
        entity.getAppKeyOrBindDn(),
        secretConfigured,
        secretConfigured ? cipher.maskEncryptedSecret(entity.getEncryptedSecret()) : null,
        entity.getBaseDn(),
        entity.getUserFilter(),
        entity.getDeptFilter(),
        entity.getFieldMappingJson(),
        parseSyncMode(entity.getSyncMode()),
        entity.isEnabled(),
        parseSyncStatus(entity.getLastSyncStatus()),
        entity.getLastSyncAt(),
        entity.getLastSyncSummary(),
        entity.getCreatedAt(),
        entity.getUpdatedAt());
  }

  private DirectorySyncLogView toLogView(final DirectorySyncLogEntity entity) {
    return new DirectorySyncLogView(
        entity.getId(),
        entity.getConnectorId(),
        parseConnectorType(entity.getConnectorType()),
        parseSyncMode(entity.getMode()),
        parseSyncStatus(entity.getStatus()),
        entity.getDepartmentsFetched(),
        entity.getUsersFetched(),
        entity.getCreatedCount(),
        entity.getUpdatedCount(),
        entity.getSkippedCount(),
        entity.getDiffPreviewJson(),
        entity.getErrorMessage(),
        entity.getStartedAt(),
        entity.getFinishedAt(),
        entity.getOperatorId());
  }

  private String serializeDiffPreview(final List<DirectorySyncDiffItem> items) {
    try {
      return objectMapper.writeValueAsString(items);
    } catch (IOException ex) {
      return "[]";
    }
  }

  private static List<String> detectChangedFields(
      final ExternalContactEntity existing,
      final String name,
      final String company,
      final String department,
      final String jobTitle,
      final String phone,
      final String email,
      final String groupName,
      final String remark) {
    List<String> changed = new ArrayList<>();
    if (!Objects.equals(existing.getName(), name)) {
      changed.add("name");
    }
    if (!Objects.equals(existing.getCompany(), company)) {
      changed.add("company");
    }
    if (!Objects.equals(existing.getDepartment(), department)) {
      changed.add("department");
    }
    if (!Objects.equals(existing.getJobTitle(), jobTitle)) {
      changed.add("jobTitle");
    }
    if (!Objects.equals(existing.getPhoneNumber(), phone)) {
      changed.add("phone");
    }
    if (!Objects.equals(existing.getEmail(), email)) {
      changed.add("email");
    }
    if (!Objects.equals(existing.getGroupName(), groupName)) {
      changed.add("groupName");
    }
    if (!Objects.equals(existing.getRemark(), remark)) {
      changed.add("remark");
    }
    return changed;
  }

  private static String sourceKeyPrefix(
      final DirectoryConnectorType type, final String connectorCode) {
    return type.name() + ":" + connectorCode.toLowerCase(Locale.ROOT) + ":";
  }

  private static String buildSyncRemark(
      final DirectoryConnectorType type, final String employeeNo) {
    String base = "Synced from " + type.name();
    String trimmedNo = ContactsServiceSupport.trimToNull(employeeNo);
    return ContactsServiceSupport.trimMax(
        trimmedNo == null ? base : base + " (" + trimmedNo + ")", 500);
  }

  private static String normalizeEmailOrNull(final String rawEmail) {
    String email = ContactsServiceSupport.trimMax(rawEmail, 128);
    if (email == null) {
      return null;
    }
    return ContactsServiceSupport.SIMPLE_EMAIL.matcher(email).matches() ? email : null;
  }

  private static String sanitizeErrorMessage(final RuntimeException ex) {
    if (ex instanceof ContactsException ce && ce.getMessage() != null && !ce.getMessage().isBlank()) {
      return ContactsServiceSupport.trimMax(ce.getMessage(), 1000);
    }
    return "外部目录同步执行失败，请检查连接器配置和网络连通性";
  }

  private static void requireViewAccess(final ActorScope actor, final TenantSummary tenant) {
    if (!hasConnectorManageAccess(actor, tenant) && !hasConnectorViewAccess(actor)) {
      throw new AccessDeniedException("无权查看企业目录同步连接器");
    }
  }

  private static void requireManageAccess(final ActorScope actor, final TenantSummary tenant) {
    if (!hasConnectorManageAccess(actor, tenant)) {
      throw new AccessDeniedException("无权管理或执行企业目录同步连接器");
    }
  }

  private static boolean hasConnectorManageAccess(
      final ActorScope actor, final TenantSummary tenant) {
    if (ContactsServiceSupport.hasMemberProfileManageAccess(actor, tenant)) {
      return true;
    }
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    if (ctx != null && ctx.hasResource("contacts.connectors.manage")) {
      return true;
    }
    return hasAnyAuthority("contacts.connectors.manage");
  }

  private static boolean hasConnectorViewAccess(final ActorScope actor) {
    AuthorizationContext ctx = AuthorizationContextHolder.getContext();
    if (ctx != null && ctx.hasResource("contacts.connectors.view")) {
      return true;
    }
    return hasAnyAuthority("contacts.connectors.view");
  }

  private static boolean hasAnyAuthority(final String... expected) {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || auth.getAuthorities() == null) {
      return false;
    }
    for (GrantedAuthority authority : auth.getAuthorities()) {
      String value = authority.getAuthority();
      for (String candidate : expected) {
        if (candidate.equals(value)) {
          return true;
        }
      }
    }
    return false;
  }

  private static Map<DirectoryConnectorType, ExternalDirectoryConnector> indexConnectors(
      final List<ExternalDirectoryConnector> connectors) {
    Map<DirectoryConnectorType, ExternalDirectoryConnector> map =
        new EnumMap<>(DirectoryConnectorType.class);
    if (connectors != null) {
      for (ExternalDirectoryConnector connector : connectors) {
        if (connector != null && connector.type() != null) {
          map.put(connector.type(), connector);
        }
      }
    }
    return map;
  }

  private static DirectoryConnectorType parseConnectorType(final String raw) {
    return DirectoryConnectorType.valueOf(raw.trim().toUpperCase(Locale.ROOT));
  }

  private static DirectorySyncMode parseSyncMode(final String raw) {
    if (raw == null || raw.isBlank()) {
      return DirectorySyncMode.DRY_RUN;
    }
    return DirectorySyncMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
  }

  private static DirectorySyncStatus parseSyncStatus(final String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return DirectorySyncStatus.valueOf(raw.trim().toUpperCase(Locale.ROOT));
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }

  private <T> T inWriteTx(final Supplier<T> action) {
    if (writeTx == null) {
      return action.get();
    }
    return writeTx.execute(status -> action.get());
  }

  private record ValidatedConnectorInput(
      String code,
      String name,
      DirectoryConnectorType connectorType,
      String endpointUrl,
      String corpOrTenantId,
      String appKeyOrBindDn,
      String secret,
      String baseDn,
      String userFilter,
      String deptFilter,
      String fieldMappingJson,
      DirectorySyncMode syncMode,
      boolean enabled) {}
}
