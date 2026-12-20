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

/** Unified AI Tool definition or governance override (confirmation policy, risk tier, enablement). */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_ai_tool_definitions",
    indexes = {
      @Index(name = "idx_ai_tool_scope_code", columnList = "scope_type, tenant_id, code, deleted_at")
    })
public class AiToolDefinitionEntity {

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

  @Column(name = "source_type", length = 32, nullable = false)
  private String sourceType = "HTTP";

  @Column(name = "category", length = 32, nullable = false)
  private String category = "CUSTOM";

  @Column(name = "risk_level", length = 24, nullable = false)
  private String riskLevel = "READ";

  @Column(name = "confirmation_policy", length = 24, nullable = false)
  private String confirmationPolicy = "HITL_CONFIRM";

  @Column(name = "input_schema_json", columnDefinition = "text")
  private String inputSchemaJson;

  @Column(name = "execution_config_json", columnDefinition = "text")
  private String executionConfigJson;

  @Column(name = "required_authority", length = 128)
  private String requiredAuthority;

  @Column(name = "timeout_seconds", nullable = false)
  private int timeoutSeconds = 30;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

  @Column(name = "builtin", nullable = false)
  private boolean builtin;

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
