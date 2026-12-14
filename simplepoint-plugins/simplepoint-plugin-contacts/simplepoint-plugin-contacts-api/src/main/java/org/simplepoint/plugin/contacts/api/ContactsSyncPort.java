package org.simplepoint.plugin.contacts.api;

import org.simplepoint.remoting.RemoteContract;
import org.simplepoint.remoting.RemoteOperation;

/**
 * Trusted cross-module synchronization contract allowing HR lifecycle workflows (onboarding,
 * regularization, transfer, offboarding) to keep enterprise directory member cards authoritative.
 */
@RemoteContract(name = "contacts.sync", version = "1")
public interface ContactsSyncPort {

  /** Idempotent member work-profile upsert command. */
  record ContactsMemberSyncCommand(
      String tenantId,
      String actorId,
      String userId,
      String employeeNo,
      String jobTitle,
      String workPhone,
      String workEmail,
      String workLocation) {}

  /** Synchronization outcome receipt. */
  record ProfileSyncReceipt(String tenantId, String userId, String status) {}

  /** Idempotently upserts a member's tenant-scoped directory card while preserving privacy settings. */
  @RemoteOperation(idempotent = true)
  ProfileSyncReceipt upsertMemberProfile(ContactsMemberSyncCommand command);

  /** Clears a member's tenant-scoped directory card on offboarding. */
  @RemoteOperation(idempotent = true)
  ProfileSyncReceipt clearMemberProfile(String tenantId, String userId);
}
