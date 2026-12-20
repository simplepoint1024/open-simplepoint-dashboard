package org.simplepoint.plugin.ai.agent.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Reusable, progressively-disclosed AI Skill compatible with standard SKILL.md import/export. */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_ai_skill_definitions",
    indexes = {
      @Index(name = "idx_ai_skill_scope_code", columnList = "scope_type, tenant_id, code, deleted_at")
    })
public class AiSkillDefinitionEntity {

  @Id
  @Column(length = 64, nullable = false)
  private String id;

  @Column(name = "scope_type", length = 24, nullable = false)
  private String scopeType = "TENANT";

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "code", length = 96, nullable = false)
  private String code;

  @Column(name = "name", length = 160, nullable = false)
  private String name;

  @Column(name = "description", length = 1000)
  private String description;

  @Column(name = "category", length = 32, nullable = false)
  private String category = "CUSTOM";

  @Column(name = "skill_version", length = 32, nullable = false)
  private String skillVersion = "1.0.0";

  @Column(name = "status", length = 24, nullable = false)
  private String status = "PUBLISHED";

  @Column(name = "trigger_hints_json", columnDefinition = "text")
  private String triggerHintsJson;

  @Column(name = "instructions_markdown", columnDefinition = "text", nullable = false)
  private String instructionsMarkdown;

  @Column(name = "bound_tool_codes_json", columnDefinition = "text")
  private String boundToolCodesJson;

  @Column(name = "bound_kb_ids_json", columnDefinition = "text")
  private String boundKnowledgeBaseIdsJson;

  @Column(name = "input_schema_json", columnDefinition = "text")
  private String inputSchemaJson;

  @Column(name = "output_schema_json", columnDefinition = "text")
  private String outputSchemaJson;

  @Column(name = "tags_json", columnDefinition = "text")
  private String tagsJson;

  @Column(name = "builtin", nullable = false)
  private boolean builtin;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

  @Column(name = "created_by", length = 128)
  private String createdBy;

  @Column(name = "created_by_name", length = 160)
  private String createdByName;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  @Version
  private Long version;
}
