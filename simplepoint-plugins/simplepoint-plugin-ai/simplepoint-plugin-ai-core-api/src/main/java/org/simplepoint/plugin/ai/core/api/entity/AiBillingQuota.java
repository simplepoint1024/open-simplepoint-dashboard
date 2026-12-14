package org.simplepoint.plugin.ai.core.api.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;
import org.simplepoint.plugin.ai.core.api.model.AiResourceScope;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaActionMode;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaPeriod;
import org.simplepoint.plugin.ai.core.api.vo.AiBillingModels.QuotaTargetType;

/** Scope-isolated token and cost budget quota enforced on the AI model gateway. */
@Getter
@Setter
@Entity
@Table(
    name = "simpoint_ai_billing_quotas",
    indexes = {
      @Index(
          name = "idx_simpoint_ai_billing_quota_scope",
          columnList = "scope_type, tenant_id, enabled")
    })
public class AiBillingQuota {

  @Id
  @Column(name = "id", length = 36, nullable = false)
  private String id;

  @Enumerated(EnumType.STRING)
  @Column(name = "scope_type", length = 16, nullable = false)
  private AiResourceScope scopeType;

  @Column(name = "tenant_id", length = 64)
  private String tenantId;

  @Column(name = "name", length = 128, nullable = false)
  private String name;

  @Enumerated(EnumType.STRING)
  @Column(name = "target_type", length = 24, nullable = false)
  private QuotaTargetType targetType;

  @Column(name = "target_ref", length = 256)
  private String targetRef;

  @Enumerated(EnumType.STRING)
  @Column(name = "period", length = 16, nullable = false)
  private QuotaPeriod period;

  @Column(name = "token_limit")
  private Long tokenLimit;

  @Column(name = "cost_limit", precision = 24, scale = 6)
  private BigDecimal costLimit;

  @Column(name = "currency", length = 3, nullable = false)
  private String currency = "USD";

  @Enumerated(EnumType.STRING)
  @Column(name = "action_mode", length = 16, nullable = false)
  private QuotaActionMode actionMode = QuotaActionMode.BLOCK;

  @Column(name = "enabled", nullable = false)
  private boolean enabled = true;

  @Column(name = "description", length = 512)
  private String description;

  @Column(name = "created_by", length = 255)
  private String createdBy;

  @Column(name = "updated_by", length = 255)
  private String updatedBy;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;
}
