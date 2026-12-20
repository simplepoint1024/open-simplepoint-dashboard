package org.simplepoint.plugin.ai.agent.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Transparent, user-editable long-term memory entry isolated by tenant and user. */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_ai_user_memories",
    indexes = {
      @Index(name = "idx_ai_mem_owner", columnList = "tenant_id, user_id, agent_id")
    })
public class AiUserMemoryEntity {

  @Id
  @Column(length = 64, nullable = false)
  private String id;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "user_id", length = 128, nullable = false)
  private String userId;

  @Column(name = "agent_id", length = 64)
  private String agentId;

  @Column(name = "memory_key", length = 120, nullable = false)
  private String memoryKey;

  @Column(name = "memory_value", length = 1000, nullable = false)
  private String memoryValue;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;
}
