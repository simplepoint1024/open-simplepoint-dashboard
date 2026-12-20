package org.simplepoint.plugin.ai.agent.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Durable HITL confirmation record for write/high-risk AI tool calls awaiting user approval. */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_ai_pending_actions",
    indexes = {
      @Index(name = "idx_ai_action_conv", columnList = "conversation_id, status")
    })
public class AiPendingToolActionEntity {

  @Id
  @Column(length = 64, nullable = false)
  private String id;

  @Column(name = "conversation_id", length = 64, nullable = false)
  private String conversationId;

  @Column(name = "message_id", length = 64)
  private String messageId;

  @Column(name = "agent_id", length = 64, nullable = false)
  private String agentId;

  @Column(name = "user_id", length = 128, nullable = false)
  private String userId;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "tool_code", length = 96, nullable = false)
  private String toolCode;

  @Column(name = "tool_name", length = 160, nullable = false)
  private String toolName;

  @Column(name = "risk_level", length = 24, nullable = false)
  private String riskLevel;

  @Column(name = "arguments_json", columnDefinition = "text", nullable = false)
  private String argumentsJson;

  @Column(name = "preview_summary", length = 1000)
  private String previewSummary;

  @Column(name = "status", length = 24, nullable = false)
  private String status = "PENDING";

  @Column(name = "result_json", columnDefinition = "text")
  private String resultJson;

  @Column(name = "decided_at")
  private Instant decidedAt;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;
}
