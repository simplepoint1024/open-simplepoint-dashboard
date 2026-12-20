package org.simplepoint.plugin.infra.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.StringReader;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.simplepoint.plugin.infra.api.InfraException;
import org.simplepoint.plugin.infra.api.entity.InfraConfigRevisionEntity;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigDiffLine;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigDiffView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigFormat;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigItemDetailView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigItemSummaryView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ConfigRevisionView;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderCategory;
import org.simplepoint.plugin.infra.api.model.InfraModels.ProviderRuntimeConfig;
import org.simplepoint.plugin.infra.api.model.InfraModels.RefreshConfigRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.RefreshConfigResult;
import org.simplepoint.plugin.infra.api.model.InfraModels.RollbackConfigRequest;
import org.simplepoint.plugin.infra.api.model.InfraModels.SaveConfigItemRequest;
import org.simplepoint.plugin.infra.api.service.InfraConfigCenterService;
import org.simplepoint.plugin.infra.api.spi.ConfigCenterProvider;
import org.simplepoint.plugin.infra.api.spi.ConfigCenterProvider.RawConfigEntry;
import org.simplepoint.plugin.infra.repository.InfraConfigRevisionRepository;
import org.simplepoint.plugin.infra.service.InfraActorAccess.ActorScope;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

/**
 * Unified 3D ({@code namespace / group / dataId}) configuration center service combining pluggable
 * {@link ConfigCenterProvider} backends with a shared DB version history, syntax validator,
 * sensitive-key masking, Diff engine, and audited rollback.
 */
@Service
public class InfraConfigCenterServiceImpl implements InfraConfigCenterService {

  private final InfraProviderConfigServiceImpl providerService;
  private final InfraConfigRevisionRepository revisionRepository;
  private final InfraSecretCipher secretCipher;
  private final InfraActorAccess actorAccess;
  private final @Nullable TransactionTemplate writeTx;
  private final Clock clock;
  private final ObjectMapper mapper = new ObjectMapper();

  /** Creates the configuration center governance service. */
  @Autowired
  public InfraConfigCenterServiceImpl(
      final InfraProviderConfigServiceImpl providerService,
      final InfraConfigRevisionRepository revisionRepository,
      final InfraSecretCipher secretCipher,
      final InfraActorAccess actorAccess,
      @Autowired(required = false) @Nullable final PlatformTransactionManager txManager) {
    this(
        providerService,
        revisionRepository,
        secretCipher,
        actorAccess,
        txManager,
        Clock.systemUTC());
  }

  InfraConfigCenterServiceImpl(
      final InfraProviderConfigServiceImpl providerService,
      final InfraConfigRevisionRepository revisionRepository,
      final InfraSecretCipher secretCipher,
      final InfraActorAccess actorAccess,
      final @Nullable PlatformTransactionManager txManager,
      final Clock clock) {
    this.providerService = providerService;
    this.revisionRepository = revisionRepository;
    this.secretCipher = secretCipher;
    this.actorAccess = actorAccess;
    this.writeTx = txManager == null ? null : new TransactionTemplate(txManager);
    this.clock = clock == null ? Clock.systemUTC() : clock;
  }

  @Override
  public Page<ConfigItemSummaryView> queryItems(
      final @Nullable String providerCode,
      final @Nullable String namespace,
      final @Nullable String groupName,
      final Map<String, String> filters,
      final Pageable pageable) {
    actorAccess.requireSystemAuthority("infra.config.view");
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.CONFIG_CENTER, providerCode);
    ConfigCenterProvider adapter = providerService.resolveConfigProvider(runtime.providerType());
    String keyword = filters == null ? null : filters.get("keyword");
    List<RawConfigEntry> entries = adapter.listEntries(runtime, namespace, groupName, keyword);
    Map<String, InfraConfigRevisionEntity> latestByKey = new HashMap<>();
    for (InfraConfigRevisionEntity rev :
        revisionRepository.findLatestRevisionsByProvider(runtime.code())) {
      latestByKey.put(compositeKey(rev.getNamespaceName(), rev.getGroupName(), rev.getDataId()), rev);
    }
    List<ConfigItemSummaryView> summaries =
        entries.stream()
            .map(
                entry -> {
                  InfraConfigRevisionEntity latest =
                      latestByKey.get(
                          compositeKey(entry.namespace(), entry.groupName(), entry.dataId()));
                  return new ConfigItemSummaryView(
                      runtime.code(),
                      entry.namespace(),
                      entry.groupName(),
                      entry.dataId(),
                      entry.format(),
                      latest == null ? 0L : latest.getVersionNo(),
                      secretCipher.containsSensitiveKeys(entry.content()),
                      latest == null ? null : latest.getCreatedAt(),
                      latest == null ? null : latest.getOperatorName());
                })
            .toList();
    Comparator<ConfigItemSummaryView> defaultOrder =
        Comparator.comparing(
                ConfigItemSummaryView::updatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(ConfigItemSummaryView::namespace)
            .thenComparing(ConfigItemSummaryView::groupName)
            .thenComparing(ConfigItemSummaryView::dataId);
    return InfraTableQuerySupport.pageList(summaries, filters, pageable, defaultOrder);
  }

  @Override
  public ConfigItemDetailView getItem(
      final @Nullable String providerCode,
      final String namespace,
      final String groupName,
      final String dataId,
      final boolean revealSecrets) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.config.view");
    boolean canReveal = revealSecrets && actorAccess.hasAuthority(actor, "infra.config.edit");
    String ns = requireKeyPart(namespace, "namespace");
    String grp = requireKeyPart(groupName, "groupName");
    String id = requireKeyPart(dataId, "dataId");
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.CONFIG_CENTER, providerCode);
    RawConfigEntry raw =
        providerService
            .resolveConfigProvider(runtime.providerType())
            .getEntry(runtime, ns, grp, id)
            .orElseThrow(
                () ->
                    new InfraException(
                        404, "INFRA_CONFIG_NOT_FOUND", "infra.error.configNotFound", "配置项不存在"));
    InfraConfigRevisionEntity latest =
        revisionRepository
            .findTopByProviderCodeAndNamespaceNameAndGroupNameAndDataIdOrderByVersionNoDesc(
                runtime.code(), ns, grp, id)
            .orElse(null);
    boolean hasSensitive = secretCipher.containsSensitiveKeys(raw.content());
    boolean masked = hasSensitive && !canReveal;
    String displayed = masked ? secretCipher.maskSensitiveContent(raw.content()) : raw.content();
    return new ConfigItemDetailView(
        runtime.code(),
        raw.namespace(),
        raw.groupName(),
        raw.dataId(),
        raw.format(),
        displayed,
        masked,
        latest == null ? 0L : latest.getVersionNo(),
        InfraSecretCipher.sha256Hex(raw.content()),
        latest == null ? null : latest.getCreatedAt(),
        latest == null ? null : latest.getOperatorName());
  }

  @Override
  public ConfigItemDetailView saveItem(final SaveConfigItemRequest request) {
    final ActorScope actor = actorAccess.requireSystemAuthority("infra.config.edit");
    if (request == null) {
      throw new InfraException(
          400, "INFRA_CONFIG_INVALID", "infra.error.configInvalid", "配置提交内容不能为空");
    }
    String ns = requireKeyPart(request.namespace(), "namespace");
    String grp = requireKeyPart(request.groupName(), "groupName");
    String id = requireKeyPart(request.dataId(), "dataId");
    ConfigFormat format = request.format() == null ? ConfigFormat.PROPERTIES : request.format();
    String content = request.content() == null ? "" : request.content();
    validateSyntax(format, content);

    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(
            ProviderCategory.CONFIG_CENTER, request.providerCode());
    ConfigCenterProvider adapter = providerService.resolveConfigProvider(runtime.providerType());
    // Remote backend write happens strictly outside any local DB transaction.
    adapter.putEntry(runtime, ns, grp, id, format, content);

    InfraConfigRevisionEntity saved =
        inWriteTx(
            () -> {
              InfraConfigRevisionEntity prev =
                  revisionRepository
                      .findTopByProviderCodeAndNamespaceNameAndGroupNameAndDataIdOrderByVersionNoDesc(
                          runtime.code(), ns, grp, id)
                      .orElse(null);
              long nextVer = prev == null ? 1L : prev.getVersionNo() + 1L;
              String action =
                  prev == null || "DELETE".equalsIgnoreCase(prev.getAction()) ? "CREATE" : "UPDATE";
              Instant now = clock.instant();
              InfraConfigRevisionEntity rev =
                  buildRevision(
                      runtime.code(),
                      ns,
                      grp,
                      id,
                      format,
                      nextVer,
                      content,
                      action,
                      InfraActorAccess.trimToNull(request.changeSummary()),
                      actor,
                      now);
              revisionRepository.save(rev);
              providerService.recordAudit(
                  "CONFIG",
                  action,
                  runtime.code() + ":" + compositeKey(ns, grp, id) + "@v" + nextVer,
                  rev.getChangeSummary() == null ? "发布配置" : rev.getChangeSummary(),
                  actor,
                  now);
              return rev;
            });
    boolean masked = secretCipher.containsSensitiveKeys(content);
    return new ConfigItemDetailView(
        runtime.code(),
        ns,
        grp,
        id,
        format,
        masked ? secretCipher.maskSensitiveContent(content) : content,
        masked,
        saved.getVersionNo(),
        saved.getContentSha256(),
        saved.getCreatedAt(),
        saved.getOperatorName());
  }

  @Override
  public void deleteItem(
      final @Nullable String providerCode,
      final String namespace,
      final String groupName,
      final String dataId,
      final String reason) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.config.delete");
    String ns = requireKeyPart(namespace, "namespace");
    String grp = requireKeyPart(groupName, "groupName");
    String id = requireKeyPart(dataId, "dataId");
    String normalizedReason =
        InfraActorAccess.trimToNull(reason) == null ? "删除配置项" : reason.trim();
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.CONFIG_CENTER, providerCode);
    providerService
        .resolveConfigProvider(runtime.providerType())
        .deleteEntry(runtime, ns, grp, id);
    inWriteTx(
        () -> {
          InfraConfigRevisionEntity prev =
              revisionRepository
                  .findTopByProviderCodeAndNamespaceNameAndGroupNameAndDataIdOrderByVersionNoDesc(
                      runtime.code(), ns, grp, id)
                  .orElse(null);
          long nextVer = prev == null ? 1L : prev.getVersionNo() + 1L;
          ConfigFormat fmt =
              prev == null ? ConfigFormat.TEXT : ConfigFormat.valueOf(prev.getFormat());
          Instant now = clock.instant();
          InfraConfigRevisionEntity rev =
              buildRevision(
                  runtime.code(),
                  ns,
                  grp,
                  id,
                  fmt,
                  nextVer,
                  "",
                  "DELETE",
                  normalizedReason,
                  actor,
                  now);
          revisionRepository.save(rev);
          providerService.recordAudit(
              "CONFIG",
              "DELETE",
              runtime.code() + ":" + compositeKey(ns, grp, id) + "@v" + nextVer,
              normalizedReason,
              actor,
              now);
          return null;
        });
  }

  @Override
  public List<ConfigRevisionView> listRevisions(
      final @Nullable String providerCode,
      final String namespace,
      final String groupName,
      final String dataId) {
    actorAccess.requireSystemAuthority("infra.config.view");
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.CONFIG_CENTER, providerCode);
    return revisionRepository
        .findByProviderCodeAndNamespaceNameAndGroupNameAndDataIdOrderByVersionNoDesc(
            runtime.code(),
            requireKeyPart(namespace, "namespace"),
            requireKeyPart(groupName, "groupName"),
            requireKeyPart(dataId, "dataId"))
        .stream()
        .map(this::toMaskedRevisionView)
        .toList();
  }

  @Override
  public ConfigDiffView diffRevisions(
      final @Nullable String providerCode,
      final String namespace,
      final String groupName,
      final String dataId,
      final long fromVersion,
      final long toVersion) {
    actorAccess.requireSystemAuthority("infra.config.view");
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(ProviderCategory.CONFIG_CENTER, providerCode);
    String ns = requireKeyPart(namespace, "namespace");
    String grp = requireKeyPart(groupName, "groupName");
    String id = requireKeyPart(dataId, "dataId");
    InfraConfigRevisionEntity fromRev =
        revisionRepository
            .findByProviderCodeAndNamespaceNameAndGroupNameAndDataIdAndVersionNo(
                runtime.code(), ns, grp, id, fromVersion)
            .orElseThrow(
                () ->
                    new InfraException(
                        404,
                        "INFRA_CONFIG_REVISION_NOT_FOUND",
                        "infra.error.configRevisionNotFound",
                        "对比基准版本不存在"));
    InfraConfigRevisionEntity toRev =
        revisionRepository
            .findByProviderCodeAndNamespaceNameAndGroupNameAndDataIdAndVersionNo(
                runtime.code(), ns, grp, id, toVersion)
            .orElseThrow(
                () ->
                    new InfraException(
                        404,
                        "INFRA_CONFIG_REVISION_NOT_FOUND",
                        "infra.error.configRevisionNotFound",
                        "对比目标版本不存在"));
    String fromText = secretCipher.maskSensitiveContent(fromRev.getContent());
    String toText = secretCipher.maskSensitiveContent(toRev.getContent());
    return new ConfigDiffView(
        fromVersion, toVersion, fromText, toText, computeLineDiff(fromText, toText));
  }

  @Override
  public ConfigItemDetailView rollbackItem(final RollbackConfigRequest request) {
    final ActorScope actor = actorAccess.requireSystemAuthority("infra.config.rollback");
    if (request == null || InfraActorAccess.trimToNull(request.reason()) == null) {
      throw new InfraException(
          400, "INFRA_REASON_REQUIRED", "infra.error.reasonRequired", "回滚操作必须填写原因说明");
    }
    String ns = requireKeyPart(request.namespace(), "namespace");
    String grp = requireKeyPart(request.groupName(), "groupName");
    String id = requireKeyPart(request.dataId(), "dataId");
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(
            ProviderCategory.CONFIG_CENTER, request.providerCode());
    InfraConfigRevisionEntity target =
        revisionRepository
            .findByProviderCodeAndNamespaceNameAndGroupNameAndDataIdAndVersionNo(
                runtime.code(), ns, grp, id, request.targetVersion())
            .orElseThrow(
                () ->
                    new InfraException(
                        404,
                        "INFRA_CONFIG_REVISION_NOT_FOUND",
                        "infra.error.configRevisionNotFound",
                        "目标历史版本不存在"));
    if ("DELETE".equalsIgnoreCase(target.getAction())) {
      throw new InfraException(
          409,
          "INFRA_CONFIG_CANNOT_ROLLBACK_DELETE",
          "infra.error.configCannotRollbackDelete",
          "不能直接回滚到删除标记版本，请选择包含有效内容的版本");
    }
    ConfigFormat format = ConfigFormat.valueOf(target.getFormat());
    String restoredContent = target.getContent() == null ? "" : target.getContent();
    providerService
        .resolveConfigProvider(runtime.providerType())
        .putEntry(runtime, ns, grp, id, format, restoredContent);

    InfraConfigRevisionEntity saved =
        inWriteTx(
            () -> {
              InfraConfigRevisionEntity latest =
                  revisionRepository
                      .findTopByProviderCodeAndNamespaceNameAndGroupNameAndDataIdOrderByVersionNoDesc(
                          runtime.code(), ns, grp, id)
                      .orElse(target);
              long nextVer = latest.getVersionNo() + 1L;
              Instant now = clock.instant();
              String summary =
                  "回滚至 v" + request.targetVersion() + "：" + request.reason().trim();
              InfraConfigRevisionEntity rev =
                  buildRevision(
                      runtime.code(),
                      ns,
                      grp,
                      id,
                      format,
                      nextVer,
                      restoredContent,
                      "ROLLBACK",
                      summary,
                      actor,
                      now);
              revisionRepository.save(rev);
              providerService.recordAudit(
                  "CONFIG",
                  "ROLLBACK",
                  runtime.code() + ":" + compositeKey(ns, grp, id) + "@v" + nextVer,
                  summary,
                  actor,
                  now);
              return rev;
            });
    boolean masked = secretCipher.containsSensitiveKeys(restoredContent);
    return new ConfigItemDetailView(
        runtime.code(),
        ns,
        grp,
        id,
        format,
        masked ? secretCipher.maskSensitiveContent(restoredContent) : restoredContent,
        masked,
        saved.getVersionNo(),
        saved.getContentSha256(),
        saved.getCreatedAt(),
        saved.getOperatorName());
  }

  @Override
  public RefreshConfigResult triggerRefresh(final RefreshConfigRequest request) {
    ActorScope actor = actorAccess.requireSystemAuthority("infra.config.refresh");
    ProviderRuntimeConfig runtime =
        providerService.resolveActiveRuntimeConfig(
            ProviderCategory.CONFIG_CENTER, request == null ? null : request.providerCode());
    String targetService =
        request == null ? null : InfraActorAccess.trimToNull(request.targetService());
    RefreshConfigResult result =
        providerService
            .resolveConfigProvider(runtime.providerType())
            .triggerRefresh(runtime, targetService);
    inWriteTx(
        () -> {
          providerService.recordAudit(
              "CONFIG",
              "TRIGGER_REFRESH",
              runtime.code() + ":" + (targetService == null ? "*" : targetService),
              request == null || InfraActorAccess.trimToNull(request.reason()) == null
                  ? "触发配置刷新"
                  : request.reason().trim(),
              actor,
              clock.instant());
          return null;
        });
    return result;
  }

  List<ConfigRevisionView> listRecentChangesInternal(final int limit) {
    int safeLimit = Math.max(1, Math.min(20, limit));
    return revisionRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, safeLimit)).stream()
        .map(this::toMaskedRevisionView)
        .toList();
  }

  long totalRevisionCountInternal() {
    return revisionRepository.count();
  }

  void validateSyntax(final ConfigFormat format, final String content) {
    if (content == null || content.isBlank() || format == ConfigFormat.TEXT) {
      return;
    }
    try {
      switch (format) {
        case JSON -> mapper.readTree(content);
        case YAML -> {
          LoaderOptions options = new LoaderOptions();
          options.setAllowDuplicateKeys(false);
          options.setMaxAliasesForCollections(50);
          new Yaml(new SafeConstructor(options)).load(content);
        }
        case PROPERTIES -> new Properties().load(new StringReader(content));
        case TEXT -> {
          // Always valid
        }
        default -> {
          // Exhaustive enum fallback
        }
      }
    } catch (Exception ex) {
      throw new InfraException(
          400,
          "INFRA_CONFIG_SYNTAX_INVALID",
          "infra.error.configSyntaxInvalid",
          "配置内容不符合 " + format.name() + " 语法格式");
    }
  }

  private static List<ConfigDiffLine> computeLineDiff(final String fromText, final String toText) {
    String[] a = fromText.isEmpty() ? new String[0] : fromText.split("\\R", -1);
    String[] b = toText.isEmpty() ? new String[0] : toText.split("\\R", -1);
    int max = Math.max(a.length, b.length);
    List<ConfigDiffLine> lines = new ArrayList<>();
    for (int i = 0; i < max; i++) {
      String left = i < a.length ? a[i] : null;
      String right = i < b.length ? b[i] : null;
      if (left != null && left.equals(right)) {
        lines.add(new ConfigDiffLine("UNCHANGED", i + 1, left));
      } else {
        if (left != null) {
          lines.add(new ConfigDiffLine("REMOVED", i + 1, left));
        }
        if (right != null) {
          lines.add(new ConfigDiffLine("ADDED", i + 1, right));
        }
      }
    }
    return lines;
  }

  private InfraConfigRevisionEntity buildRevision(
      final String providerCode,
      final String namespace,
      final String groupName,
      final String dataId,
      final ConfigFormat format,
      final long versionNo,
      final String content,
      final String action,
      final @Nullable String summary,
      final ActorScope actor,
      final Instant now) {
    InfraConfigRevisionEntity entity = new InfraConfigRevisionEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setProviderCode(providerCode);
    entity.setNamespaceName(namespace);
    entity.setGroupName(groupName);
    entity.setDataId(dataId);
    entity.setFormat(format.name());
    entity.setVersionNo(versionNo);
    entity.setContent(content);
    entity.setContentSha256(InfraSecretCipher.sha256Hex(content));
    entity.setAction(action);
    entity.setChangeSummary(summary);
    entity.setOperatorId(actor.userId());
    entity.setOperatorName(actor.operatorName());
    entity.setCreatedAt(now);
    return entity;
  }

  private ConfigRevisionView toMaskedRevisionView(final InfraConfigRevisionEntity rev) {
    ConfigFormat format;
    try {
      format = ConfigFormat.valueOf(rev.getFormat().toUpperCase(Locale.ROOT));
    } catch (Exception ignored) {
      format = ConfigFormat.TEXT;
    }
    return new ConfigRevisionView(
        rev.getId(),
        rev.getProviderCode(),
        rev.getNamespaceName(),
        rev.getGroupName(),
        rev.getDataId(),
        format,
        rev.getVersionNo(),
        secretCipher.maskSensitiveContent(rev.getContent()),
        rev.getContentSha256(),
        rev.getAction(),
        rev.getChangeSummary(),
        rev.getOperatorId(),
        rev.getOperatorName(),
        rev.getCreatedAt());
  }

  private static String requireKeyPart(final @Nullable String value, final String field) {
    String trimmed = InfraActorAccess.trimToNull(value);
    if (trimmed == null || trimmed.length() > 200 || trimmed.contains("..")) {
      throw new InfraException(
          400,
          "INFRA_CONFIG_KEY_INVALID",
          "infra.error.configKeyInvalid",
          "配置标识参数无效: " + field);
    }
    return trimmed;
  }

  private static String compositeKey(
      final String namespace, final String groupName, final String dataId) {
    return namespace + "/" + groupName + "/" + dataId;
  }

  private <T> T inWriteTx(final java.util.function.Supplier<T> action) {
    if (writeTx == null) {
      return action.get();
    }
    return writeTx.execute(status -> action.get());
  }
}
