package org.simplepoint.plugin.contacts.service;

import java.time.Instant;
import java.util.UUID;
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;
import org.simplepoint.plugin.contacts.api.ContactsSyncPort;
import org.simplepoint.plugin.contacts.api.entity.ContactMemberProfileEntity;
import org.simplepoint.plugin.contacts.repository.ContactsRepository;
import org.simplepoint.remoting.RemoteProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Trusted RPC provider syncing HR employee master attributes into enterprise directory cards. */
@Service
@RemoteProvider
public class ContactsSyncPortImpl implements ContactsSyncPort {

  private final ContactsRepository repository;

  /** Creates the contacts sync provider backed by the module-owned repository. */
  public ContactsSyncPortImpl(final ContactsRepository repository) {
    this.repository = repository;
  }

  @Override
  @Transactional
  public ProfileSyncReceipt upsertMemberProfile(final ContactsMemberSyncCommand command) {
    if (command == null
        || isBlank(command.tenantId())
        || isBlank(command.userId())) {
      throw new IllegalArgumentException("tenantId and userId are required");
    }
    String tenantId = command.tenantId().trim();
    String userId = command.userId().trim();
    Instant now = Instant.now();
    String actor = isBlank(command.actorId()) ? "system" : command.actorId().trim();

    ContactMemberProfileEntity profile =
        repository.findProfile(tenantId, userId).orElse(null);
    if (profile == null) {
      profile = new ContactMemberProfileEntity();
      profile.setId(UUID.randomUUID().toString());
      profile.setTenantId(tenantId);
      profile.setUserId(userId);
      profile.setPhoneVisibility(FieldVisibility.MASKED.name());
      profile.setEmailVisibility(FieldVisibility.VISIBLE.name());
      profile.setCreatedAt(now);
      profile.setCreatedBy(actor);
    }
    if (!isBlank(command.employeeNo())) {
      profile.setEmployeeNo(trimMax(command.employeeNo(), 64));
    }
    if (!isBlank(command.jobTitle())) {
      profile.setJobTitle(trimMax(command.jobTitle(), 120));
    }
    if (!isBlank(command.workPhone())) {
      profile.setWorkPhone(trimMax(command.workPhone(), 40));
    }
    if (!isBlank(command.workEmail())) {
      profile.setWorkEmail(trimMax(command.workEmail(), 128));
    }
    if (!isBlank(command.workLocation())) {
      profile.setWorkLocation(trimMax(command.workLocation(), 160));
    }
    profile.setUpdatedAt(now);
    profile.setUpdatedBy(actor);
    repository.saveProfile(profile);
    return new ProfileSyncReceipt(tenantId, userId, "SYNCED");
  }

  @Override
  @Transactional
  public ProfileSyncReceipt clearMemberProfile(final String tenantId, final String userId) {
    if (isBlank(tenantId) || isBlank(userId)) {
      throw new IllegalArgumentException("tenantId and userId are required");
    }
    int deleted = repository.deleteProfile(tenantId.trim(), userId.trim());
    return new ProfileSyncReceipt(
        tenantId.trim(), userId.trim(), deleted > 0 ? "CLEARED" : "NOOP");
  }

  private static boolean isBlank(final String s) {
    return s == null || s.isBlank();
  }

  private static String trimMax(final String s, final int max) {
    String t = s.trim();
    return t.length() <= max ? t : t.substring(0, max);
  }
}
