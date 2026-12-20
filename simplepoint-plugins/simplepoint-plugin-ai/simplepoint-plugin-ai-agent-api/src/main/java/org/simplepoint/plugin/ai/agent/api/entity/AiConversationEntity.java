package org.simplepoint.plugin.ai.agent.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Persistent user conversation thread with an AI Agent. */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_ai_conversations",
    indexes = {
      @Index(name = "idx_ai_conv_owner", columnList = "scope_type, tenant_id, user_id, last_message_at")
    })
public class AiConversationEntity {

  @Id
  @Column(length = 64, nullable = false)
  private String id;

  @Column(name = "scope_type", length = 24, nullable = false)
  private String scopeType = "TENANT";

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "user_id", length = 128, nullable = false)
  private String userId;

  @Column(name = "user_name", length = 160)
  private String userName;

  @Column(name = "agent_id", length = 64, nullable = false)
  private String agentId;

  @Column(name = "agent_code", length = 96, nullable = false)
  private String agentCode;

  @Column(name = "agent_name", length = 160, nullable = false)
  private String agentName;

  @Column(name = "title", length = 240, nullable = false)
  private String title;

  @Column(name = "selected_model_id", length = 64)
  private String selectedModelId;

  @Column(name = "thinking_effort", length = 16)
  private String thinkingEffort;

  @Column(name = "page_context_json", columnDefinition = "text")
  private String pageContextJson;

  @Column(name = "message_count", nullable = false)
  private int messageCount;

  @Column(name = "total_input_tokens", nullable = false)
  private long totalInputTokens;

  @Column(name = "total_output_tokens", nullable = false)
  private long totalOutputTokens;

  @Column(name = "last_message_at", nullable = false)
  private Instant lastMessageAt;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;
}
