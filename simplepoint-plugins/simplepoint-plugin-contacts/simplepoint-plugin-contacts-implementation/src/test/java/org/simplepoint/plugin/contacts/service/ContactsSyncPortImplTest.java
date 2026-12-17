package org.simplepoint.plugin.contacts.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.plugin.contacts.api.ContactsModels.FieldVisibility;
import org.simplepoint.plugin.contacts.api.ContactsSyncPort.ContactsMemberSyncCommand;
import org.simplepoint.plugin.contacts.api.ContactsSyncPort.ProfileSyncReceipt;
import org.simplepoint.plugin.contacts.api.entity.ContactMemberProfileEntity;
import org.simplepoint.plugin.contacts.repository.ContactsRepository;

class ContactsSyncPortImplTest {

  private ContactsRepository repository;
  private ContactsSyncPortImpl syncPort;

  @BeforeEach
  void setUp() {
    repository = mock(ContactsRepository.class);
    syncPort = new ContactsSyncPortImpl(repository);
  }

  @Test
  void upsertMemberProfileRejectsMissingCommandOrKeys() {
    assertThrows(IllegalArgumentException.class, () -> syncPort.upsertMemberProfile(null));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            syncPort.upsertMemberProfile(
                new ContactsMemberSyncCommand("  ", "hr", "u-1", "E1", null, null, null, null)));
    assertThrows(
        IllegalArgumentException.class,
        () ->
            syncPort.upsertMemberProfile(
                new ContactsMemberSyncCommand("t-1", "hr", " ", "E1", null, null, null, null)));
  }

  @Test
  void upsertMemberProfileCreatesNewProfileWithDefaultPrivacyAndLengthCaps() {
    when(repository.findProfile("t-1", "u-1")).thenReturn(Optional.empty());
    when(repository.saveProfile(any())).thenAnswer(inv -> inv.getArgument(0));

    String longEmpNo = "E".repeat(80);
    String longJob = "J".repeat(150);
    String longPhone = "1".repeat(55);
    String longEmail = "a".repeat(140);
    String longLoc = "L".repeat(200);

    ProfileSyncReceipt receipt =
        syncPort.upsertMemberProfile(
            new ContactsMemberSyncCommand(
                " t-1 ",
                "   ",
                " u-1 ",
                " " + longEmpNo + " ",
                longJob,
                longPhone,
                longEmail,
                longLoc));

    assertEquals("t-1", receipt.tenantId());
    assertEquals("u-1", receipt.userId());
    assertEquals("SYNCED", receipt.status());

    ArgumentCaptor<ContactMemberProfileEntity> captor =
        ArgumentCaptor.forClass(ContactMemberProfileEntity.class);
    verify(repository).saveProfile(captor.capture());
    ContactMemberProfileEntity saved = captor.getValue();
    assertNotNull(saved.getId());
    assertEquals("t-1", saved.getTenantId());
    assertEquals("u-1", saved.getUserId());
    assertEquals(FieldVisibility.MASKED.name(), saved.getPhoneVisibility());
    assertEquals(FieldVisibility.VISIBLE.name(), saved.getEmailVisibility());
    assertEquals("system", saved.getCreatedBy());
    assertEquals("system", saved.getUpdatedBy());
    assertEquals(64, saved.getEmployeeNo().length());
    assertEquals(120, saved.getJobTitle().length());
    assertEquals(40, saved.getWorkPhone().length());
    assertEquals(128, saved.getWorkEmail().length());
    assertEquals(160, saved.getWorkLocation().length());
  }

  @Test
  void upsertMemberProfileMergesNonBlankFieldsAndPreservesExistingPrivacy() {
    ContactMemberProfileEntity existing = new ContactMemberProfileEntity();
    existing.setId("prof-1");
    existing.setTenantId("t-1");
    existing.setUserId("u-1");
    existing.setEmployeeNo("E001");
    existing.setJobTitle("工程师");
    existing.setWorkPhone("010-12345678");
    existing.setWorkEmail("old@acme.com");
    existing.setWorkLocation("北京");
    existing.setPhoneVisibility(FieldVisibility.HIDDEN.name());
    existing.setEmailVisibility(FieldVisibility.MASKED.name());
    existing.setCreatedBy("hr-init");

    when(repository.findProfile("t-1", "u-1")).thenReturn(Optional.of(existing));
    when(repository.saveProfile(any())).thenAnswer(inv -> inv.getArgument(0));

    ProfileSyncReceipt receipt =
        syncPort.upsertMemberProfile(
            new ContactsMemberSyncCommand(
                "t-1", " hr-sync ", "u-1", "  ", "资深架构师", null, "", "上海"));

    assertEquals("SYNCED", receipt.status());
    assertEquals("E001", existing.getEmployeeNo());
    assertEquals("资深架构师", existing.getJobTitle());
    assertEquals("010-12345678", existing.getWorkPhone());
    assertEquals("old@acme.com", existing.getWorkEmail());
    assertEquals("上海", existing.getWorkLocation());
    assertEquals(FieldVisibility.HIDDEN.name(), existing.getPhoneVisibility());
    assertEquals(FieldVisibility.MASKED.name(), existing.getEmailVisibility());
    assertEquals("hr-init", existing.getCreatedBy());
    assertEquals("hr-sync", existing.getUpdatedBy());

    // Blank jobTitle and workLocation leave existing values untouched
    ProfileSyncReceipt blankMerge =
        syncPort.upsertMemberProfile(
            new ContactsMemberSyncCommand(
                "t-1", "hr-sync-2", "u-1", "E002", "   ", "021-8888", "new@acme.com", " "));
    assertEquals("SYNCED", blankMerge.status());
    assertEquals("E002", existing.getEmployeeNo());
    assertEquals("资深架构师", existing.getJobTitle());
    assertEquals("021-8888", existing.getWorkPhone());
    assertEquals("new@acme.com", existing.getWorkEmail());
    assertEquals("上海", existing.getWorkLocation());
  }

  @Test
  void clearMemberProfileHandlesClearedNoopAndInvalidArgs() {
    assertThrows(IllegalArgumentException.class, () -> syncPort.clearMemberProfile("", "u-1"));
    assertThrows(IllegalArgumentException.class, () -> syncPort.clearMemberProfile("t-1", null));

    when(repository.deleteProfile("t-1", "u-1")).thenReturn(1);
    ProfileSyncReceipt cleared = syncPort.clearMemberProfile(" t-1 ", " u-1 ");
    assertEquals("t-1", cleared.tenantId());
    assertEquals("u-1", cleared.userId());
    assertEquals("CLEARED", cleared.status());

    when(repository.deleteProfile("t-1", "u-2")).thenReturn(0);
    ProfileSyncReceipt noop = syncPort.clearMemberProfile("t-1", "u-2");
    assertEquals("NOOP", noop.status());
  }
}
