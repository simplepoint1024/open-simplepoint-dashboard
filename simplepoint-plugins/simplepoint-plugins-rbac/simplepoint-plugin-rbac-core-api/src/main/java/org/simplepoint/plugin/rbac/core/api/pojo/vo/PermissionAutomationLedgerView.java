package org.simplepoint.plugin.rbac.core.api.pojo.vo;

import java.time.Instant;
import java.util.List;
import org.jspecify.annotations.Nullable;

/** Read-only audit ledger entry representing one automated tenant permission transition. */
public record PermissionAutomationLedgerView(
    String operationId,
    String tenantId,
    String operation,
    String status,
    String targetUserId,
    @Nullable String targetUserName,
    @Nullable String targetUserEmail,
    @Nullable String actorId,
    @Nullable String actorName,
    boolean membershipCreated,
    boolean membershipRemoved,
    boolean organizationUpdated,
    @Nullable String organizationId,
    @Nullable String organizationName,
    List<PermissionAutomationRoleSummary> beforeRoles,
    List<PermissionAutomationRoleSummary> grantedRoles,
    List<PermissionAutomationRoleSummary> revokedRoles,
    List<PermissionAutomationRoleSummary> afterRoles,
    @Nullable String sourceModule,
    @Nullable String sourceApplicationId,
    @Nullable String sourcePageId,
    @Nullable String sourceFormId,
    @Nullable String sourceRecordId,
    @Nullable String sourceStepKey,
    Instant completedAt) {}
