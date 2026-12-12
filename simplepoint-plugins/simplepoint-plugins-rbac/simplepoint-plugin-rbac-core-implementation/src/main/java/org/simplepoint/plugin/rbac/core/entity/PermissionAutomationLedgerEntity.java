package org.simplepoint.plugin.rbac.core.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import lombok.Getter;
import lombok.Setter;

/** Durable idempotency and audit ledger row for automated permission changes. */
@Getter
@Setter
@Entity
@Table(name = "simpoint_ac_permission_automation_ledger")
public class PermissionAutomationLedgerEntity {

  @Id
  @Column(name = "operation_id", length = 128, nullable = false)
  private String operationId;

  @Column(name = "tenant_id", length = 64, nullable = false)
  private String tenantId;

  @Column(name = "operation", length = 40, nullable = false)
  private String operation;

  @Column(name = "target_user_id", length = 64, nullable = false)
  private String targetUserId;

  @Column(name = "request_fingerprint", length = 64, nullable = false)
  private String requestFingerprint;

  @Column(name = "status", length = 24, nullable = false)
  private String status;

  @Column(name = "membership_created", nullable = false)
  private boolean membershipCreated;

  @Column(name = "membership_removed", nullable = false)
  private boolean membershipRemoved;

  @Column(name = "organization_updated", nullable = false)
  private boolean organizationUpdated;

  @Column(name = "organization_id", length = 64)
  private String organizationId;

  @Column(name = "before_role_ids_json", columnDefinition = "TEXT", nullable = false)
  private String beforeRoleIdsJson;

  @Column(name = "granted_role_ids_json", columnDefinition = "TEXT", nullable = false)
  private String grantedRoleIdsJson;

  @Column(name = "revoked_role_ids_json", columnDefinition = "TEXT", nullable = false)
  private String revokedRoleIdsJson;

  @Column(name = "after_role_ids_json", columnDefinition = "TEXT", nullable = false)
  private String afterRoleIdsJson;

  @Column(name = "actor_id", length = 64)
  private String actorId;

  @Column(name = "source_module", length = 64)
  private String sourceModule;

  @Column(name = "source_json", columnDefinition = "TEXT")
  private String sourceJson;

  @Column(name = "completed_at", nullable = false)
  private Instant completedAt;
}
