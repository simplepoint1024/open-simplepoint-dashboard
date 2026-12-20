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
import org.simplepoint.plugin.ai.agent.api.entity.AiSkillDefinitionEntity;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiPageView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiWorkbenchCapabilitiesView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillImportMarkdownCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillMarkdownExportView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillSaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillView;
import org.simplepoint.plugin.ai.agent.api.service.AiSkillService;
import org.simplepoint.plugin.ai.agent.repository.AiSkillDefinitionRepository;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** AI Skill Registry with visual design lifecycle and standard SKILL.md import/export. */
@Service
public class AiSkillServiceImpl implements AiSkillService {

  private static final Set<String> CATEGORIES =
      Set.of("GENERAL", "APP", "DNA", "CONTENT", "WORKFLOW", "CUSTOM");
  private static final Set<String> STATUSES = Set.of("DRAFT", "PUBLISHED", "ARCHIVED");

  private final AiSkillDefinitionRepository repository;
  private final AiAgentActorSupport actorSupport;

  /** Creates the AI skill service backed by the skill definition repository. */
  public AiSkillServiceImpl(
      final AiSkillDefinitionRepository repository, final AiAgentActorSupport actorSupport) {
    this.repository = repository;
    this.actorSupport = actorSupport;
  }

  @Override
  public AiWorkbenchCapabilitiesView capabilities() {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    boolean manage = actor.hasAuthority("ai.workbench.skills.manage");
    return new AiWorkbenchCapabilitiesView(
        actor.scopeType(), actor.tenantId(), manage, manage, manage, manage, true);
  }

  @Override
  @Transactional(readOnly = true)
  public AiPageView<SkillView> page(final Map<String, String> query, final Pageable pageable) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    List<SkillView> all = mergeVisibleSkills(actor);
    List<SkillView> filtered = filterSkills(all, query);
    return AiAgentActorSupport.slicePage(filtered, pageable);
  }

  @Override
  @Transactional(readOnly = true)
  public List<SkillView> listAvailable() {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    return mergeVisibleSkills(actor).stream()
        .filter(s -> s.enabled() && "PUBLISHED".equalsIgnoreCase(s.status()))
        .toList();
  }

  @Override
  @Transactional(readOnly = true)
  public SkillView detail(final String idOrCode) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    return mergeVisibleSkills(actor).stream()
        .filter(s -> s.id().equals(idOrCode) || s.code().equals(idOrCode))
        .findFirst()
        .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public SkillView create(final SkillSaveCommand command) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    AiAgentActorSupport.requireAuthority(actor, "ai.workbench.skills.manage");
    if (command == null) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "技能内容不能为空");
    }
    String code =
        AiAgentActorSupport.optionalText(command.code(), 96) != null
            ? command.code().trim()
            : "skill." + UUID.randomUUID().toString().substring(0, 8);
    repository
        .findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
            actor.scopeType(), actor.tenantId(), code)
        .ifPresent(
            existing -> {
              throw new AiAgentException(
                  AiAgentErrorCode.AI_AGENT_CONFLICT, "技能编码已存在: " + code);
            });
    AiSkillDefinitionEntity entity = new AiSkillDefinitionEntity();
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
    return toView(repository.save(entity));
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public SkillView update(final String id, final SkillSaveCommand command) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    AiAgentActorSupport.requireAuthority(actor, "ai.workbench.skills.manage");
    if (command == null) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "技能内容不能为空");
    }
    if (id.startsWith("builtin:")) {
      String code = id.substring("builtin:".length());
      AiSkillDefinitionEntity existing =
          repository
              .findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
                  actor.scopeType(), actor.tenantId(), code)
              .orElse(null);
      if (existing == null) {
        existing = new AiSkillDefinitionEntity();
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
      return toView(repository.save(existing));
    }
    AiSkillDefinitionEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
    if (!actor.canManageOwned(entity.getScopeType(), entity.getTenantId())) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED);
    }
    applyFields(entity, command);
    entity.setUpdatedAt(Instant.now());
    return toView(repository.save(entity));
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public SkillView importMarkdown(final SkillImportMarkdownCommand command) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    AiAgentActorSupport.requireAuthority(actor, "ai.workbench.skills.manage");
    if (command == null || command.markdown() == null || command.markdown().isBlank()) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "导入的 SKILL.md 不能为空");
    }
    SkillSaveCommand parsed = AiSkillMarkdownCodec.parse(command.markdown());
    AiSkillDefinitionEntity existing =
        repository
            .findFirstByScopeTypeAndTenantIdAndCodeAndDeletedAtIsNull(
                actor.scopeType(), actor.tenantId(), parsed.code())
            .orElse(null);
    if (existing != null) {
      if (Boolean.FALSE.equals(command.overwriteExisting())) {
        throw new AiAgentException(
            AiAgentErrorCode.AI_AGENT_CONFLICT, "已存在同编码技能: " + parsed.code());
      }
      applyFields(existing, parsed);
      existing.setUpdatedAt(Instant.now());
      return toView(repository.save(existing));
    }
    return create(parsed);
  }

  @Override
  @Transactional(readOnly = true)
  public SkillMarkdownExportView exportMarkdown(final String idOrCode) {
    SkillView skill = detail(idOrCode);
    String safeFile = skill.code().replaceAll("[^A-Za-z0-9._-]+", "-") + ".SKILL.md";
    return new SkillMarkdownExportView(safeFile, AiSkillMarkdownCodec.serialize(skill));
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void delete(final String id) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    AiAgentActorSupport.requireAuthority(actor, "ai.workbench.skills.manage");
    AiSkillDefinitionEntity entity =
        repository
            .findByIdAndDeletedAtIsNull(id)
            .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
    if (!actor.canManageOwned(entity.getScopeType(), entity.getTenantId())) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED);
    }
    if (entity.isBuiltin()) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "平台内置技能不可删除，可设为停用");
    }
    entity.setDeletedAt(Instant.now());
    entity.setUpdatedAt(Instant.now());
    repository.save(entity);
  }

  private List<SkillView> mergeVisibleSkills(final AiAgentActorSupport.Actor actor) {
    Map<String, SkillView> merged = new LinkedHashMap<>();
    for (SkillView builtin : AiBuiltinOrchestrationCatalog.builtInSkills()) {
      merged.put(builtin.code(), builtin);
    }
    List<AiSkillDefinitionEntity> persisted = repository.findVisibleForScope(actor.tenantId());
    persisted.stream()
        .filter(e -> "SYSTEM".equalsIgnoreCase(e.getScopeType()))
        .forEach(e -> merged.put(e.getCode(), toView(e)));
    if (actor.tenantId() != null) {
      persisted.stream()
          .filter(e -> "TENANT".equalsIgnoreCase(e.getScopeType()))
          .forEach(e -> merged.put(e.getCode(), toView(e)));
    }
    return new ArrayList<>(merged.values());
  }

  private static List<SkillView> filterSkills(
      final List<SkillView> all, final Map<String, String> query) {
    if (query == null || query.isEmpty()) {
      return all;
    }
    String codeQ = AiAgentActorSupport.stripFilterPrefix(query.get("code")).toLowerCase(Locale.ROOT);
    String nameQ = AiAgentActorSupport.stripFilterPrefix(query.get("name")).toLowerCase(Locale.ROOT);
    String catQ = AiAgentActorSupport.stripFilterPrefix(query.get("category"));
    String statusQ = AiAgentActorSupport.stripFilterPrefix(query.get("status"));
    String enabledQ = AiAgentActorSupport.stripFilterPrefix(query.get("enabled"));
    return all.stream()
        .filter(s -> codeQ.isEmpty() || s.code().toLowerCase(Locale.ROOT).contains(codeQ))
        .filter(s -> nameQ.isEmpty() || s.name().toLowerCase(Locale.ROOT).contains(nameQ))
        .filter(s -> catQ.isEmpty() || s.category().equalsIgnoreCase(catQ))
        .filter(s -> statusQ.isEmpty() || s.status().equalsIgnoreCase(statusQ))
        .filter(s -> enabledQ.isEmpty() || s.enabled() == Boolean.parseBoolean(enabledQ))
        .toList();
  }

  private void applyFields(final AiSkillDefinitionEntity entity, final SkillSaveCommand cmd) {
    entity.setName(AiAgentActorSupport.requireText(cmd.name(), "技能名称", 160));
    entity.setDescription(AiAgentActorSupport.optionalText(cmd.description(), 1000));
    entity.setCategory(AiAgentActorSupport.normalizeEnum(cmd.category(), CATEGORIES, "CUSTOM"));
    entity.setSkillVersion(
        AiAgentActorSupport.optionalText(cmd.skillVersion(), 32) != null
            ? cmd.skillVersion().trim()
            : "1.0.0");
    entity.setStatus(AiAgentActorSupport.normalizeEnum(cmd.status(), STATUSES, "PUBLISHED"));
    entity.setTriggerHintsJson(
        AiAgentActorSupport.writeJson(cmd.triggerHints() == null ? List.of() : cmd.triggerHints()));
    entity.setInstructionsMarkdown(
        AiAgentActorSupport.requireText(cmd.instructionsMarkdown(), "技能指令正文", 60000));
    entity.setBoundToolCodesJson(
        AiAgentActorSupport.writeJson(
            cmd.boundToolCodes() == null ? List.of() : cmd.boundToolCodes()));
    entity.setBoundKnowledgeBaseIdsJson(
        AiAgentActorSupport.writeJson(
            cmd.boundKnowledgeBaseIds() == null ? List.of() : cmd.boundKnowledgeBaseIds()));
    entity.setInputSchemaJson(AiAgentActorSupport.optionalText(cmd.inputSchemaJson(), 15000));
    entity.setOutputSchemaJson(AiAgentActorSupport.optionalText(cmd.outputSchemaJson(), 15000));
    entity.setTagsJson(AiAgentActorSupport.writeJson(cmd.tags() == null ? List.of() : cmd.tags()));
    entity.setEnabled(cmd.enabled() == null || Boolean.TRUE.equals(cmd.enabled()));
  }

  private static SkillView toView(final AiSkillDefinitionEntity e) {
    return new SkillView(
        e.getId(),
        e.getScopeType(),
        e.getTenantId(),
        e.getCode(),
        e.getName(),
        e.getDescription(),
        e.getCategory(),
        e.getSkillVersion(),
        e.getStatus(),
        AiAgentActorSupport.readStringList(e.getTriggerHintsJson()),
        e.getInstructionsMarkdown(),
        AiAgentActorSupport.readStringList(e.getBoundToolCodesJson()),
        AiAgentActorSupport.readStringList(e.getBoundKnowledgeBaseIdsJson()),
        e.getInputSchemaJson(),
        e.getOutputSchemaJson(),
        AiAgentActorSupport.readStringList(e.getTagsJson()),
        e.isEnabled(),
        e.isBuiltin(),
        e.getCreatedByName(),
        e.getCreatedAt(),
        e.getUpdatedAt());
  }
}
