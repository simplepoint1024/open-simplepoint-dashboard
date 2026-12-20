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

/**
 * Governed AI Agent definition combining model allowlists, user-switchable thinking effort,
 * persona prompt, skills, tool bindings, per-agent auto-execute overrides, knowledge bases, and
 * multi-surface publication flags.
 */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_ai_agent_definitions",
    indexes = {
      @Index(name = "idx_ai_agent_scope_code", columnList = "scope_type, tenant_id, code, deleted_at")
    })
public class AiAgentDefinitionEntity {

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

  @Column(name = "avatar_icon", length = 64)
  private String avatarIcon = "RobotOutlined";

  @Column(name = "description", length = 1000)
  private String description;

  @Column(name = "category", length = 32, nullable = false)
  private String category = "GENERAL";

  @Column(name = "system_prompt", columnDefinition = "text", nullable = false)
  private String systemPrompt;

  @Column(name = "default_model_id", length = 64)
  private String defaultModelId;

  @Column(name = "allowed_model_ids_json", columnDefinition = "text")
  private String allowedModelIdsJson;

  @Column(name = "allow_user_model_switch", nullable = false)
  private boolean allowUserModelSwitch = true;

  @Column(name = "default_thinking_effort", length = 16, nullable = false)
  private String defaultThinkingEffort = "MEDIUM";

  @Column(name = "allowed_thinking_efforts_json", columnDefinition = "text")
  private String allowedThinkingEffortsJson;

  @Column(name = "allow_user_thinking_switch", nullable = false)
  private boolean allowUserThinkingSwitch = true;

  @Column(name = "temperature")
  private Double temperature;

  @Column(name = "max_output_tokens")
  private Integer maxOutputTokens;

  @Column(name = "max_tool_steps", nullable = false)
  private int maxToolSteps = 8;

  @Column(name = "skill_codes_json", columnDefinition = "text")
  private String skillCodesJson;

  @Column(name = "tool_codes_json", columnDefinition = "text")
  private String toolCodesJson;

  @Column(name = "auto_execute_tool_codes_json", columnDefinition = "text")
  private String autoExecuteToolCodesJson;

  @Column(name = "knowledge_base_ids_json", columnDefinition = "text")
  private String knowledgeBaseIdsJson;

  @Column(name = "memory_enabled", nullable = false)
  private boolean memoryEnabled = true;

  @Column(name = "publish_to_global_copilot", nullable = false)
  private boolean publishToGlobalCopilot = true;

  @Column(name = "publish_to_portal_widget", nullable = false)
  private boolean publishToPortalWidget = true;

  @Column(name = "publish_to_api", nullable = false)
  private boolean publishToApi = true;

  @Column(name = "welcome_message", length = 500)
  private String welcomeMessage;

  @Column(name = "suggested_prompts_json", columnDefinition = "text")
  private String suggestedPromptsJson;

  @Column(name = "status", length = 24, nullable = false)
  private String status = "PUBLISHED";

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
