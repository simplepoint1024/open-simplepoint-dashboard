package org.simplepoint.plugin.contacts.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.core.query.InvalidQueryException;
import org.simplepoint.plugin.contacts.api.ContactsException;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectionTestResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorInput;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorType;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryConnectorView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryDepartmentRecord;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryFetchResult;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncExecutionView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncLogView;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncMode;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectorySyncStatus;
import org.simplepoint.plugin.contacts.api.DirectorySyncModels.DirectoryUserRecord;
import org.simplepoint.plugin.contacts.api.ExternalDirectoryConnector;
import org.simplepoint.plugin.contacts.api.entity.DirectoryConnectorEntity;
import org.simplepoint.plugin.contacts.api.entity.DirectorySyncLogEntity;
import org.simplepoint.plugin.contacts.api.entity.ExternalContactEntity;
import org.simplepoint.plugin.contacts.repository.ContactsDirectorySyncRepository;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.simplepoint.plugin.rbac.tenant.api.vo.ContactsDirectoryModels.TenantSummary;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Unit tests for {@link ContactsDirectorySyncServiceImpl} and {@link ContactsCredentialCipher}. */
class ContactsDirectorySyncServiceImplTest {

  private static final Instant FIXED_NOW = Instant.parse("2026-12-20T06:00:00Z");

  private ContactsDirectorySyncRepository repository;
  private ContactsDirectory directory;
  private ContactsCredentialCipher cipher;
  private DirectoryEndpointSafetyValidator validator;
  private ExternalDirectoryConnector wecomConnector;
  private ContactsDirectorySyncServiceImpl service;
  private MockedStatic<AuthorizationContextHolder> holderMock;

  @BeforeEach
  void setUp() {
    repository = mock(ContactsDirectorySyncRepository.class);
    directory = mock(ContactsDirectory.class);
    cipher = new ContactsCredentialCipher("test-contacts-master-key-2026");
    validator = new DirectoryEndpointSafetyValidator(Set.of("127.0.0.1"));
    wecomConnector = mock(ExternalDirectoryConnector.class);
    when(wecomConnector.type()).thenReturn(DirectoryConnectorType.WECOM);
    when(wecomConnector.defaultEndpointUrl()).thenReturn("https://qyapi.weixin.qq.com");

    service =
        new ContactsDirectorySyncServiceImpl(
            repository,
            directory,
            cipher,
            validator,
            List.of(wecomConnector),
            null,
            Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    holderMock = mockStatic(AuthorizationContextHolder.class);
  }

  @AfterEach
  void tearDown() {
    if (holderMock != null) {
      holderMock.close();
    }
    SecurityContextHolder.clearContext();
  }

  @Test
  void credentialCipherEncryptsDecryptsAndMasksWithoutLeakingPlaintext() {
    String c1 = cipher.encrypt("super-secret-token-9876");
    String c2 = cipher.encrypt("super-secret-token-9876");
    assertTrue(c1.startsWith("v1:"));
    assertNotEquals(c1, c2);
    assertEquals("super-secret-token-9876", cipher.decrypt(c1));
    assertEquals("sup****9876", cipher.maskEncryptedSecret(c1));

    ContactsCredentialCipher otherKey = new ContactsCredentialCipher("wrong-key");
    assertThrows(ContactsException.class, () -> otherKey.decrypt(c1));
    assertEquals("****", otherKey.maskEncryptedSecret(c1));
  }

  @Test
  void crudEncryptsAndMasksSecretPreservesSecretOnUpdateAndEnforcesTenantIsolation() {
    setScope("u-admin", AuthorizationScopeType.TENANT, "t-org", "contacts.manage");
    when(directory.findTenant("t-org"))
        .thenReturn(
            Optional.of(new TenantSummary("t-org", "Acme Corp", "ORGANIZATION", null, "u-owner")));

    Map<String, DirectoryConnectorEntity> store = new LinkedHashMap<>();
    when(repository.findConnectorByCode(eq("t-org"), any()))
        .thenAnswer(
            inv -> {
              String code = inv.getArgument(1);
              return store.values().stream()
                  .filter(c -> c.getDeletedAt() == null && c.getCode().equalsIgnoreCase(code))
                  .findFirst();
            });
    when(repository.saveConnector(any()))
        .thenAnswer(
            inv -> {
              DirectoryConnectorEntity e = inv.getArgument(0);
              store.put(e.getId(), e);
              return e;
            });
    when(repository.findConnector(eq("t-org"), any()))
        .thenAnswer(inv -> Optional.ofNullable(store.get(inv.getArgument(1))));

    DirectoryConnectorView created =
        service.createConnector(
            new DirectoryConnectorInput(
                "wecom-hq",
                "总部企业微信",
                DirectoryConnectorType.WECOM,
                null,
                "ww123456",
                null,
                "secret-abcdefgh",
                null,
                null,
                null,
                "{\"phone\":\"mobile\"}",
                DirectorySyncMode.MERGE_EXTERNAL_CONTACTS,
                true));

    assertEquals("wecom-hq", created.code());
    assertEquals("https://qyapi.weixin.qq.com", created.endpointUrl());
    assertTrue(created.secretConfigured());
    assertEquals("sec****efgh", created.secretPreview());
    assertFalse(created.secretPreview().contains("secret-abcdefgh"));

    DirectoryConnectorEntity stored = store.get(created.id());
    assertTrue(stored.getEncryptedSecret().startsWith("v1:"));
    assertNotEquals("secret-abcdefgh", stored.getEncryptedSecret());

    // Duplicate code rejected with 409
    ContactsException dup =
        assertThrows(
            ContactsException.class,
            () ->
                service.createConnector(
                    new DirectoryConnectorInput(
                        "wecom-hq",
                        "Duplicate",
                        DirectoryConnectorType.WECOM,
                        null,
                        "ww123456",
                        null,
                        "other-secret",
                        null,
                        null,
                        null,
                        null,
                        DirectorySyncMode.DRY_RUN,
                        true)));
    assertEquals(409, dup.httpStatus());

    // Update omitting secret preserves existing encrypted secret
    String originalCiphertext = stored.getEncryptedSecret();
    DirectoryConnectorView updated =
        service.updateConnector(
            created.id(),
            new DirectoryConnectorInput(
                "wecom-hq",
                "总部企业微信（已更新）",
                DirectoryConnectorType.WECOM,
                null,
                "ww123456",
                null,
                null,
                null,
                null,
                null,
                null,
                DirectorySyncMode.MERGE_EXTERNAL_CONTACTS,
                true));
    assertEquals("总部企业微信（已更新）", updated.name());
    assertEquals(originalCiphertext, store.get(created.id()).getEncryptedSecret());

    // Ordinary directory viewer cannot view or mutate enterprise directory connectors
    setScope("u-employee", AuthorizationScopeType.TENANT, "t-org", "contacts.directory.view");
    assertThrows(AccessDeniedException.class, () -> service.getConnector(created.id()));
    assertThrows(AccessDeniedException.class, () -> service.deleteConnector(created.id()));

    // Connector read-only viewer can inspect connectors but cannot mutate them
    setScope("u-viewer", AuthorizationScopeType.TENANT, "t-org", "contacts.connectors.view");
    assertThrows(AccessDeniedException.class, () -> service.deleteConnector(created.id()));
    assertEquals(created.id(), service.getConnector(created.id()).id());
  }

  @Test
  void previewSyncMergeSyncIdempotencyAndFailureLogsWorkEndToEnd() {
    setScope("u-admin", AuthorizationScopeType.TENANT, "t-org", "contacts.manage");
    when(directory.findTenant("t-org"))
        .thenReturn(
            Optional.of(new TenantSummary("t-org", "Acme Corp", "ORGANIZATION", null, "u-owner")));

    DirectoryConnectorEntity connector = new DirectoryConnectorEntity();
    connector.setId("conn-1");
    connector.setTenantId("t-org");
    connector.setCode("wecom-1");
    connector.setName("企业微信通讯录");
    connector.setConnectorType(DirectoryConnectorType.WECOM.name());
    connector.setEndpointUrl("https://qyapi.weixin.qq.com");
    connector.setCorpOrTenantId("ww-corp");
    connector.setEncryptedSecret(cipher.encrypt("wecom-real-secret"));
    connector.setSyncMode(DirectorySyncMode.MERGE_EXTERNAL_CONTACTS.name());
    connector.setEnabled(true);
    connector.setCreatedAt(FIXED_NOW);
    connector.setUpdatedAt(FIXED_NOW);

    Map<String, ExternalContactEntity> externalStore = new LinkedHashMap<>();
    List<DirectorySyncLogEntity> logStore = new ArrayList<>();

    when(repository.findConnector("t-org", "conn-1")).thenReturn(Optional.of(connector));
    when(repository.saveConnector(any())).thenAnswer(inv -> inv.getArgument(0));
    when(repository.saveSyncLog(any()))
        .thenAnswer(
            inv -> {
              DirectorySyncLogEntity log = inv.getArgument(0);
              logStore.add(log);
              return log;
            });
    when(repository.findSyncedExternalContactsByPrefix("TENANT:t-org", "WECOM:wecom-1:"))
        .thenAnswer(inv -> new ArrayList<>(externalStore.values()));
    when(repository.saveExternalContact(any()))
        .thenAnswer(
            inv -> {
              ExternalContactEntity e = inv.getArgument(0);
              externalStore.put(e.getExternalSourceKey(), e);
              return e;
            });

    when(wecomConnector.testConnection(any()))
        .thenReturn(
            new DirectoryConnectionTestResult(
                "conn-1", DirectoryConnectorType.WECOM, true, 12L, 1, 2, "ok", FIXED_NOW));
    DirectoryConnectionTestResult testResult = service.testConnection("conn-1");
    assertTrue(testResult.reachable());

    DirectoryFetchResult firstFetch =
        new DirectoryFetchResult(
            List.of(new DirectoryDepartmentRecord("10", "研发部", null, 1)),
            List.of(
                new DirectoryUserRecord(
                    "u-ext-1", "张三", "10", "研发部", "工程师", "13800001111", "zs@acme.cn", "E01", true),
                new DirectoryUserRecord(
                    "u-ext-2", "李四", "10", "研发部", "架构师", "13800002222", "ls@acme.cn", "E02", true)));
    when(wecomConnector.fetchDirectory(any())).thenReturn(firstFetch);

    // 1. Dry-run preview must NOT write ExternalContactEntity rows
    DirectorySyncExecutionView preview = service.previewSync("conn-1");
    assertEquals(DirectorySyncMode.DRY_RUN, preview.mode());
    assertEquals(DirectorySyncStatus.SUCCEEDED, preview.status());
    assertEquals(2, preview.createdCount());
    assertEquals(0, preview.updatedCount());
    assertEquals(0, preview.skippedCount());
    assertTrue(externalStore.isEmpty());
    verify(repository, never()).saveExternalContact(any());

    // 2. Live sync creates both contacts idempotently
    DirectorySyncExecutionView live1 = service.executeSync("conn-1");
    assertEquals(DirectorySyncMode.MERGE_EXTERNAL_CONTACTS, live1.mode());
    assertEquals(DirectorySyncStatus.SUCCEEDED, live1.status());
    assertEquals(2, live1.createdCount());
    assertEquals(2, externalStore.size());
    assertEquals("WECOM:wecom-1:u-ext-1", externalStore.get("WECOM:wecom-1:u-ext-1").getExternalSourceKey());

    // 3. Re-running with 1 updated user and 1 unchanged user -> updated=1, skipped=1, created=0
    DirectoryFetchResult secondFetch =
        new DirectoryFetchResult(
            List.of(new DirectoryDepartmentRecord("10", "研发部", null, 1)),
            List.of(
                new DirectoryUserRecord(
                    "u-ext-1", "张三", "10", "研发部", "高级工程师", "13800001111", "zs@acme.cn", "E01", true),
                new DirectoryUserRecord(
                    "u-ext-2", "李四", "10", "研发部", "架构师", "13800002222", "ls@acme.cn", "E02", true)));
    when(wecomConnector.fetchDirectory(any())).thenReturn(secondFetch);

    DirectorySyncExecutionView live2 = service.executeSync("conn-1");
    assertEquals(0, live2.createdCount());
    assertEquals(1, live2.updatedCount());
    assertEquals(1, live2.skippedCount());
    assertEquals("高级工程师", externalStore.get("WECOM:wecom-1:u-ext-1").getJobTitle());

    // 4. Remote failure records FAILED log cleanly without crashing
    when(wecomConnector.fetchDirectory(any()))
        .thenThrow(
            new ContactsException(
                502, "CONTACTS_DIRECTORY_REMOTE_ERROR", "contacts.error.directoryRemoteError", "上游超时"));
    DirectorySyncExecutionView failed = service.executeSync("conn-1");
    assertEquals(DirectorySyncStatus.FAILED, failed.status());
    assertEquals("上游超时", failed.errorMessage());
    assertEquals("FAILED", connector.getLastSyncStatus());
    assertEquals(4, logStore.size());

    // 5. Paging sync logs delegates cleanly to repository
    PageRequest pageable = PageRequest.of(0, 50);
    when(repository.querySyncLogsPage(eq("t-org"), eq("conn-1"), eq(Map.of()), eq(pageable)))
        .thenReturn(new PageImpl<>(logStore, pageable, logStore.size()));
    Page<DirectorySyncLogView> logPage = service.querySyncLogsPage("conn-1", Map.of(), pageable);
    assertEquals(4, logPage.getTotalElements());
    assertNotNull(logPage.getContent().getFirst().id());

    // 6. Query validator rejects secret inference queries on DirectoryConnectorEntity
    assertThrows(
        InvalidQueryException.class,
        () ->
            ContactsDirectorySyncRepository.sanitizeAndValidateFilters(
                DirectoryConnectorEntity.class, Map.of("encryptedSecret", "like:v1:")));
  }

  private void setScope(
      final String userId,
      final AuthorizationScopeType scopeType,
      final String tenantId,
      final String... authorities) {
    AuthorizationContext ctx = mock(AuthorizationContext.class);
    when(ctx.getUserId()).thenReturn(userId);
    when(ctx.getScopeType()).thenReturn(scopeType);
    when(ctx.getAttribute("X-Tenant-Id")).thenReturn(tenantId);
    holderMock.when(AuthorizationContextHolder::getContext).thenReturn(ctx);
    SecurityContextHolder.getContext()
        .setAuthentication(new TestingAuthenticationToken(userId, "n/a", authorities));
  }
}
