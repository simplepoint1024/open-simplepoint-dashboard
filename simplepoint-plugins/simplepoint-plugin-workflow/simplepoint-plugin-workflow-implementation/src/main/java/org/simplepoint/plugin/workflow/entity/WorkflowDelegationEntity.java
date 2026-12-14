package org.simplepoint.plugin.workflow.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Tenant-scoped out-of-office approval proxy rule for automatic task routing. */
@Entity
@Table(
    name = "simpoint_workflow_delegations",
    indexes = {
      @Index(
          name = "idx_workflow_delegation_tenant_delegator",
          columnList = "tenant_id,delegator_id,enabled,start_at,end_at"),
      @Index(
          name = "idx_workflow_delegation_tenant_delegate",
          columnList = "tenant_id,delegate_id,enabled")
    })
@Getter
@Setter
public class WorkflowDelegationEntity {

  @Id
  @Column(length = 36)
  private String id;

  @Column(name = "tenant_id", length = 64, nullable = false, updatable = false)
  private String tenantId;

  @Column(name = "delegator_id", length = 64, nullable = false)
  private String delegatorId;

  @Column(name = "delegate_id", length = 64, nullable = false)
  private String delegateId;

  @Column(name = "definition_key", length = 80)
  private String definitionKey;

  @Column(name = "start_at", nullable = false)
  private Instant startAt;

  @Column(name = "end_at", nullable = false)
  private Instant endAt;

  @Column(nullable = false)
  private boolean enabled = true;

  @Column(length = 500)
  private String reason;

  @Column(name = "created_by", length = 64, nullable = false, updatable = false)
  private String createdBy;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;
}
