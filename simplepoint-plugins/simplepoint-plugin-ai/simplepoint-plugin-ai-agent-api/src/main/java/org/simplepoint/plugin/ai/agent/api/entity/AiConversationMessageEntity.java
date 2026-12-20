package org.simplepoint.plugin.ai.agent.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Persistent conversation message capturing assistant output, reasoning trace, tool traces, citations, and client actions. */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_ai_conversation_messages",
    indexes = {
      @Index(name = "idx_ai_msg_conv", columnList = "conversation_id, created_at")
    })
public class AiConversationMessageEntity {

  @Id
  @Column(length = 64, nullable = false)
  private String id;

  @Column(name = "conversation_id", length = 64, nullable = false)
  private String conversationId;

  @Column(name = "role", length = 24, nullable = false)
  private String role;

  @Column(name = "content", columnDefinition = "text")
  private String content;

  @Column(name = "reasoning_content", columnDefinition = "text")
  private String reasoningContent;

  @Column(name = "model_id", length = 128)
  private String modelId;

  @Column(name = "thinking_effort", length = 16)
  private String thinkingEffort;

  @Column(name = "tool_traces_json", columnDefinition = "text")
  private String toolTracesJson;

  @Column(name = "citations_json", columnDefinition = "text")
  private String citationsJson;

  @Column(name = "client_actions_json", columnDefinition = "text")
  private String clientActionsJson;

  @Column(name = "attachments_json", columnDefinition = "text")
  private String attachmentsJson;

  @Column(name = "pending_action_id", length = 64)
  private String pendingActionId;

  @Column(name = "input_tokens")
  private Integer inputTokens;

  @Column(name = "output_tokens")
  private Integer outputTokens;

  @Column(name = "duration_millis")
  private Long durationMillis;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;
}
