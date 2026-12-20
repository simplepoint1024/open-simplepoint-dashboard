package org.simplepoint.plugin.ai.agent.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.simplepoint.plugin.ai.agent.api.AiAgentErrorCode;
import org.simplepoint.plugin.ai.agent.api.AiAgentException;
import org.simplepoint.plugin.ai.agent.api.entity.AiAgentDefinitionEntity;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentModelOption;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentSaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiPageView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiWorkbenchCapabilitiesView;
import org.simplepoint.plugin.ai.agent.api.service.AiAgentService;
import org.simplepoint.plugin.ai.agent.repository.AiAgentDefinitionRepository;
import org.simplepoint.plugin.ai.core.api.entity.AiModelDefinition;
import org.simplepoint.plugin.ai.core.api.model.AiModelType;
import org.simplepoint.plugin.ai.core.api.repository.AiModelDefinitionRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * AI Agent Registry supporting admin-configured switchable model allowlists, user-switchable
 * thinking effort, per-agent auto-execute tool overrides, and multi-surface publication.
 */
@Service
public class AiAgentServiceImpl implements AiAgentService {

  private static final Set<String> CATEGORIES =
      Set.of("GENERAL", "APP", "DNA", "CONTENT", "WORKFLOW", "CUSTOM");
  private static final Set<String> STATUSES = Set.of("DRAFT", "PUBLISHED", "ARCHIVED");
  private static final Set<String> EFFORTS = Set.of("NONE", "LOW", "MEDIUM", "HIGH");
  private static final List<String> ALL_EFFORTS = List.of("NONE", "LOW", "MEDIUM", "HIGH");

  private final AiAgentDefinitionRepository repository;
  private final AiModelDefinitionRepository modelRepository;
  private final AiAgentActorSupport actorSupport;

  /** Creates the AI agent registry service. */
  public AiAgentServiceImpl(
      final AiAgentDefinitionRepository repository,
      final AiModelDefinitionRepository modelRepository,
      final AiAgentActorSupport actorSupport) {
    this.repository = repository;
    this.modelRepository = modelRepository;
    this.actorSupport = actorSupport;
  }

  @Override
  public AiWorkbenchCapabilitiesView capabilities() {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    boolean manage = actor.hasAuthority("ai.workbench.agents.manage");
    return new AiWorkbenchCapabilitiesView(
        actor.scopeType(), actor.tenantId(), manage, manage, manage, manage, true);
  }

  @Override
  @Transactional(readOnly = true)
  public AiPageView<AgentView> page(final Map<String, String> query, final Pageable pageable) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    List<AgentModelOption> models = resolveVisibleChatModels(actor.tenantId());
    List<AgentView> all = mergeVisibleAgents(actor, models);
    List<AgentView> filtered = filterAgents(all, query);
    return AiAgentActorSupport.slicePage(filtered, pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public List<AgentView> listPublishedForSurface(final String surface) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    List<AgentModelOption> models = resolveVisibleChatModels(actor.tenantId());
    String mode = surface == null ? "COPILOT" : surface.trim().toUpperCase(Locale.ROOT);
    return mergeVisibleAgents(actor, models).stream()
        .filter(a -> a.enabled() && "PUBLISHED".equalsIgnoreCase(a.status()))
        .filter(a -> matchesSurface(a, mode))
        .toList();
  }

  private static boolean matchesSurface(final AgentView agent, final String mode) {
    return switch (mode) {
      case "PORTAL" -> agent.publishToPortalWidget();
      case "API" -> agent.publishToApi();
      default -> agent.publishToGlobalCopilot();
    };
  }

  @Override
  @Transactional(readOnly = true)
  public List<AgentModelOption> listAvailableChatModels() {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    return resolveVisibleChatModels(actor.tenantId());
  }

  @Override
  @Transactional(readOnly = true)
  public AgentView detail(final String idOrCode) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    List<AgentModelOption> models = resolveVisibleChatModels(actor.tenantId());
    return mergeVisibleAgents(actor, models).stream()
        .filter(a -> a.id().equals(idOrCode) || a.code().equals(idOrCode))
        .findFirst()
        .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public AgentView create(final AgentSaveCommand command) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    AiAgentActorSupport.requireAuthority(actor, "ai.workbench.agents.manage");
    if (command == null) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "智能体配置不能为空");
    }
    String code =
        AiAgentActorSupport.optionalText(command.code(), 96) != null
            ? command.code().trim()
            : "agent-" + UUID.randomUUID().toString().substring(0, 8);
    repository
        .findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
            actor.scopeType(), actor.tenantId(), code)
        .ifPresent(
            existing -> {
              throw new AiAgentException(
                  AiAgentErrorCode.AI_AGENT_CONFLICT, "智能体编码已存在: " + code);
            });
    AiAgentDefinitionEntity entity = new AiAgentDefinitionEntity();
    entity.setId(UUID.randomUUID().toString());
    entity.setScopeType(actor.scopeType());
    entity.setTenantId(actor.tenantId());
    entity.setCode(code);
    applyFields(entity, command);
    entity.setBuiltin(false);
    entity.setCreatedBy(actor.userId());
    entity.setCreatedByName(actor.displayName());
    Instant now = Instant.now();
    entity.setCreatedAt(now);
    entity.setUpdatedAt(now);
    return decorate(toView(repository.save(entity)), resolveVisibleChatModels(actor.tenantId()));
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public AgentView update(final String id, final AgentSaveCommand command) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    AiAgentActorSupport.requireAuthority(actor, "ai.workbench.agents.manage");
    if (command == null) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "智能体配置不能为空");
    }
    List<AgentModelOption> models = resolveVisibleChatModels(actor.tenantId());
    if (id.startsWith("builtin:")) {
      String code = id.substring("builtin:".length());
      AiAgentDefinitionEntity existing =
          repository
              .findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
                  actor.scopeType(), actor.tenantId(), code)
              .orElse(null);
      if (existing == null) {
        existing = new AiAgentDefinitionEntity();
        existing.setId(UUID.randomUUID().toString());
        existing.setScopeType(actor.scopeType());
        existing.setTenantId(actor.tenantId());
        existing.setCode(code);
        existing.setBuiltin(true);
        existing.setCreatedBy(actor.userId());
        existing.setCreatedByName(actor.displayName());
        existing.setCreatedAt(Instant.now());
      }
      applyFields(existing, command);
      existing.setUpdatedAt(Instant.now());
      return decorate(toView(repository.save(existing)), models);
    }
    AiAgentDefinitionEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
    if (!actor.canManageOwned(entity.getScopeType(), entity.getTenantId())) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED);
    }
    applyFields(entity, command);
    entity.setUpdatedAt(Instant.now());
    return decorate(toView(repository.save(entity)), models);
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void delete(final String id) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    AiAgentActorSupport.requireAuthority(actor, "ai.workbench.agents.manage");
    AiAgentDefinitionEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
    if (!actor.canManageOwned(entity.getScopeType(), entity.getTenantId())) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED);
    }
    if (entity.isBuiltin()) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "平台内置智能体不可删除，可设为停用");
    }
    entity.setDeletedAt(Instant.now());
    entity.setUpdatedAt(Instant.now());
    repository.save(entity);
  }

  List<AgentModelOption> resolveVisibleChatModels(final String tenantId) {
    List<AiModelDefinition> raw =
        tenantId == null
            ? modelRepository.findAllAvailableSystemModels()
            : modelRepository.findAllAvailableForTenant(tenantId);
    return raw.stream()
        .filter(
            m ->
                Boolean.TRUE.equals(m.getEnabled())
                    && Boolean.TRUE.equals(m.getAvailable())
                    && (m.getModelType() == AiModelType.LLM
                        || m.getModelType() == AiModelType.MULTIMODAL))
        .map(
            m ->
                new AgentModelOption(
                    m.getId(),
                    m.getModelId(),
                    m.getDisplayName() != null && !m.getDisplayName().isBlank()
                        ? m.getDisplayName()
                        : m.getModelId(),
                    m.getModelType().name(),
                    m.getScopeType() == null ? "SYSTEM" : m.getScopeType().name()))
        .toList();
  }

  private List<AgentView> mergeVisibleAgents(
      final AiAgentActorSupport.Actor actor, final List<AgentModelOption> models) {
    Map<String, AgentView> merged = new LinkedHashMap<>();
    for (AgentView builtin : AiBuiltinOrchestrationCatalog.builtInAgents()) {
      merged.put(builtin.code(), builtin);
    }
    List<AiAgentDefinitionEntity> persisted = repository.findVisibleForScope(actor.tenantId());
    persisted.stream()
        .filter(e -> "SYSTEM".equalsIgnoreCase(e.getScopeType()))
        .forEach(e -> merged.put(e.getCode(), toView(e)));
    if (actor.tenantId() != null) {
      persisted.stream()
          .filter(e -> "TENANT".equalsIgnoreCase(e.getScopeType()))
          .forEach(e -> merged.put(e.getCode(), toView(e)));
    }
    List<AgentView> out = new ArrayList<>(merged.size());
    for (AgentView v : merged.values()) {
      out.add(decorate(v, models));
    }
    return out;
  }

  private AgentView decorate(final AgentView raw, final List<AgentModelOption> allVisibleModels) {
    List<AgentModelOption> switchable;
    if (raw.allowedModelIds() != null && !raw.allowedModelIds().isEmpty()) {
      Set<String> allowed = Set.copyOf(raw.allowedModelIds());
      switchable =
          allVisibleModels.stream()
              .filter(m -> allowed.contains(m.id()) || allowed.contains(m.modelId()))
              .toList();
      if (switchable.isEmpty()) {
        switchable = allVisibleModels;
      }
    } else {
      switchable = allVisibleModels;
    }

    AgentModelOption effectiveDefault = null;
    if (raw.defaultModelId() != null && !raw.defaultModelId().isBlank()) {
      effectiveDefault =
          allVisibleModels.stream()
              .filter(
                  m ->
                      m.id().equals(raw.defaultModelId())
                          || m.modelId().equalsIgnoreCase(raw.defaultModelId()))
              .findFirst()
              .orElse(null);
    }
    if (effectiveDefault == null && !switchable.isEmpty()) {
      effectiveDefault =
          switchable.stream()
              .filter(m -> m.modelId().toLowerCase(Locale.ROOT).contains("mimo"))
              .findFirst()
              .orElse(switchable.getFirst());
    }

    return new AgentView(
        raw.id(),
        raw.scopeType(),
        raw.tenantId(),
        raw.code(),
        raw.name(),
        raw.avatarIcon(),
        raw.description(),
        raw.category(),
        raw.systemPrompt(),
        effectiveDefault != null ? effectiveDefault.id() : raw.defaultModelId(),
        effectiveDefault != null ? effectiveDefault.displayName() : raw.defaultModelName(),
        raw.allowedModelIds(),
        switchable,
        raw.allowUserModelSwitch(),
        raw.defaultThinkingEffort(),
        raw.allowedThinkingEfforts().isEmpty() ? ALL_EFFORTS : raw.allowedThinkingEfforts(),
        raw.allowUserThinkingSwitch(),
        raw.temperature(),
        raw.maxOutputTokens(),
        raw.maxToolSteps(),
        raw.skillCodes(),
        raw.toolCodes(),
        raw.autoExecuteToolCodes(),
        raw.knowledgeBaseIds(),
        raw.memoryEnabled(),
        raw.publishToGlobalCopilot(),
        raw.publishToPortalWidget(),
        raw.publishToApi(),
        raw.welcomeMessage(),
        raw.suggestedPrompts(),
        raw.status(),
        raw.enabled(),
        raw.builtin(),
        raw.createdByName(),
        raw.createdAt(),
        raw.updatedAt());
  }

  private static List<AgentView> filterAgents(
      final List<AgentView> all, final Map<String, String> query) {
    if (query == null || query.isEmpty()) {
      return all;
    }
    String codeQ = AiAgentActorSupport.stripFilterPrefix(query.get("code")).toLowerCase(Locale.ROOT);
    String nameQ = AiAgentActorSupport.stripFilterPrefix(query.get("name")).toLowerCase(Locale.ROOT);
    String catQ = AiAgentActorSupport.stripFilterPrefix(query.get("category"));
    String statusQ = AiAgentActorSupport.stripFilterPrefix(query.get("status"));
    String enabledQ = AiAgentActorSupport.stripFilterPrefix(query.get("enabled"));
    return all.stream()
        .filter(a -> codeQ.isEmpty() || a.code().toLowerCase(Locale.ROOT).contains(codeQ))
        .filter(a -> nameQ.isEmpty() || a.name().toLowerCase(Locale.ROOT).contains(nameQ))
        .filter(a -> catQ.isEmpty() || a.category().equalsIgnoreCase(catQ))
        .filter(a -> statusQ.isEmpty() || a.status().equalsIgnoreCase(statusQ))
        .filter(a -> enabledQ.isEmpty() || a.enabled() == Boolean.parseBoolean(enabledQ))
        .toList();
  }

  private void applyFields(final AiAgentDefinitionEntity entity, final AgentSaveCommand cmd) {
    entity.setName(AiAgentActorSupport.requireText(cmd.name(), "智能体名称", 160));
    entity.setAvatarIcon(
        AiAgentActorSupport.optionalText(cmd.avatarIcon(), 64) != null
            ? cmd.avatarIcon().trim()
            : "RobotOutlined");
    entity.setDescription(AiAgentActorSupport.optionalText(cmd.description(), 1000));
    entity.setCategory(AiAgentActorSupport.normalizeEnum(cmd.category(), CATEGORIES, "GENERAL"));
    entity.setSystemPrompt(AiAgentActorSupport.requireText(cmd.systemPrompt(), "系统人设提示词", 40000));
    entity.setDefaultModelId(AiAgentActorSupport.optionalText(cmd.defaultModelId(), 64));
    entity.setAllowedModelIdsJson(
        AiAgentActorSupport.writeJson(
            cmd.allowedModelIds() == null ? List.of() : cmd.allowedModelIds()));
    entity.setAllowUserModelSwitch(
        cmd.allowUserModelSwitch() == null || Boolean.TRUE.equals(cmd.allowUserModelSwitch()));
    entity.setDefaultThinkingEffort(
        AiAgentActorSupport.normalizeEnum(cmd.defaultThinkingEffort(), EFFORTS, "MEDIUM"));
    List<String> allowedEfforts =
        cmd.allowedThinkingEfforts() == null || cmd.allowedThinkingEfforts().isEmpty()
            ? ALL_EFFORTS
            : cmd.allowedThinkingEfforts().stream()
                .map(e -> AiAgentActorSupport.normalizeEnum(e, EFFORTS, "MEDIUM"))
                .distinct()
                .toList();
    entity.setAllowedThinkingEffortsJson(AiAgentActorSupport.writeJson(allowedEfforts));
    entity.setAllowUserThinkingSwitch(
        cmd.allowUserThinkingSwitch() == null
            || Boolean.TRUE.equals(cmd.allowUserThinkingSwitch()));
    entity.setTemperature(cmd.temperature());
    entity.setMaxOutputTokens(cmd.maxOutputTokens());
    entity.setMaxToolSteps(
        cmd.maxToolSteps() == null ? 8 : Math.max(1, Math.min(20, cmd.maxToolSteps())));
    entity.setSkillCodesJson(
        AiAgentActorSupport.writeJson(cmd.skillCodes() == null ? List.of() : cmd.skillCodes()));
    entity.setToolCodesJson(
        AiAgentActorSupport.writeJson(cmd.toolCodes() == null ? List.of() : cmd.toolCodes()));
    entity.setAutoExecuteToolCodesJson(
        AiAgentActorSupport.writeJson(
            cmd.autoExecuteToolCodes() == null ? List.of() : cmd.autoExecuteToolCodes()));
    entity.setKnowledgeBaseIdsJson(
        AiAgentActorSupport.writeJson(
            cmd.knowledgeBaseIds() == null ? List.of() : cmd.knowledgeBaseIds()));
    entity.setMemoryEnabled(cmd.memoryEnabled() == null || Boolean.TRUE.equals(cmd.memoryEnabled()));
    entity.setPublishToGlobalCopilot(
        cmd.publishToGlobalCopilot() == null || Boolean.TRUE.equals(cmd.publishToGlobalCopilot()));
    entity.setPublishToPortalWidget(
        cmd.publishToPortalWidget() == null || Boolean.TRUE.equals(cmd.publishToPortalWidget()));
    entity.setPublishToApi(cmd.publishToApi() == null || Boolean.TRUE.equals(cmd.publishToApi()));
    entity.setWelcomeMessage(AiAgentActorSupport.optionalText(cmd.welcomeMessage(), 500));
    entity.setSuggestedPromptsJson(
        AiAgentActorSupport.writeJson(
            cmd.suggestedPrompts() == null ? List.of() : cmd.suggestedPrompts()));
    entity.setStatus(AiAgentActorSupport.normalizeEnum(cmd.status(), STATUSES, "PUBLISHED"));
    entity.setEnabled(cmd.enabled() == null || Boolean.TRUE.equals(cmd.enabled()));
  }

  private static AgentView toView(final AiAgentDefinitionEntity e) {
    return new AgentView(
        e.getId(),
        e.getScopeType(),
        e.getTenantId(),
        e.getCode(),
        e.getName(),
        e.getAvatarIcon(),
        e.getDescription(),
        e.getCategory(),
        e.getSystemPrompt(),
        e.getDefaultModelId(),
        null,
        AiAgentActorSupport.readStringList(e.getAllowedModelIdsJson()),
        List.of(),
        e.isAllowUserModelSwitch(),
        e.getDefaultThinkingEffort(),
        AiAgentActorSupport.readStringList(e.getAllowedThinkingEffortsJson()),
        e.isAllowUserThinkingSwitch(),
        e.getTemperature(),
        e.getMaxOutputTokens(),
        e.getMaxToolSteps(),
        AiAgentActorSupport.readStringList(e.getSkillCodesJson()),
        AiAgentActorSupport.readStringList(e.getToolCodesJson()),
        AiAgentActorSupport.readStringList(e.getAutoExecuteToolCodesJson()),
        AiAgentActorSupport.readStringList(e.getKnowledgeBaseIdsJson()),
        e.isMemoryEnabled(),
        e.isPublishToGlobalCopilot(),
        e.isPublishToPortalWidget(),
        e.isPublishToApi(),
        e.getWelcomeMessage(),
        AiAgentActorSupport.readStringList(e.getSuggestedPromptsJson()),
        e.getStatus(),
        e.isEnabled(),
        e.isBuiltin(),
        e.getCreatedByName(),
        e.getCreatedAt(),
        e.getUpdatedAt());
  }
}
