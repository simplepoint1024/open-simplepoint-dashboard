package org.simplepoint.plugin.storage.service.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.datascopeannotation.DataScopeCondition;
import org.simplepoint.core.datascopeannotation.DataScopeContext;
import org.simplepoint.plugin.rbac.tenant.api.entity.TenantType;
import org.simplepoint.plugin.rbac.tenant.api.service.TenantService;
import org.simplepoint.plugin.rbac.tenant.api.vo.NamedTenantVo;
import org.simplepoint.plugin.storage.api.entity.ObjectStorageObject;
import org.simplepoint.plugin.storage.api.entity.ObjectStorageTenantQuota;
import org.simplepoint.plugin.storage.api.model.ObjectStoragePlatformType;
import org.simplepoint.plugin.storage.api.model.ObjectStorageProviderDefinition;
import org.simplepoint.plugin.storage.api.model.ObjectStorageSourceContent;
import org.simplepoint.plugin.storage.api.model.ObjectStorageUploadRequest;
import org.simplepoint.plugin.storage.api.properties.ObjectStorageProperties;
import org.simplepoint.plugin.storage.api.repository.ObjectStorageObjectRepository;
import org.simplepoint.plugin.storage.api.repository.ObjectStorageTenantQuotaRepository;
import org.simplepoint.plugin.storage.api.spi.ObjectStorageDriver;
import org.simplepoint.plugin.storage.api.spi.ObjectStorageReadResult;
import org.simplepoint.plugin.storage.api.spi.ObjectStorageWriteRequest;
import org.simplepoint.plugin.storage.api.spi.ObjectStorageWriteResult;
import org.springframework.data.domain.Pageable;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class ObjectStorageObjectServiceImplTest {

  @Mock private ObjectStorageObjectRepository repository;

  @Mock private DetailsProviderService detailsProviderService;

  @Mock private ObjectStorageTenantQuotaRepository quotaRepository;

  @Mock private ObjectStorageDriver driver;

  private AuthorizationContext authorizationContext;

  @BeforeEach
  void setTenantContext() {
    authorizationContext = tenantContext("tenant-demo");
  }

  @AfterEach
  void resetTenantContext() {
    authorizationContext = null;
    org.simplepoint.core.ResourcePolicyContext.clear();
  }

  // ── providers() ──────────────────────────────────────────────────────────

  @Test
  void providersShouldReturnEmptyWhenNoProvidersConfigured() {
    ObjectStorageProperties properties = new ObjectStorageProperties();
    ObjectStorageObjectServiceImpl service = buildService(properties, "app");

    Collection<ObjectStorageProviderDefinition> result = service.providers();

    assertTrue(result.isEmpty());
  }

  @Test
  void providersShouldReturnEmptyWhenProvidersMapIsEmpty() {
    ObjectStorageProperties properties = new ObjectStorageProperties();
    properties.setProviders(Map.of());
    ObjectStorageObjectServiceImpl service = buildService(properties, "app");

    assertTrue(service.providers().isEmpty());
  }

  @Test
  void providersShouldReturnOnlyEnabledProviders() {
    ObjectStorageProperties properties = new ObjectStorageProperties();
    ObjectStorageProperties.ProviderProperties enabled =
        providerProps(ObjectStoragePlatformType.MINIO, true, "b1");
    ObjectStorageProperties.ProviderProperties disabled =
        providerProps(ObjectStoragePlatformType.MINIO, false, "b2");
    properties.setProviders(Map.of("minio", enabled, "disabled-provider", disabled));
    ObjectStorageObjectServiceImpl service = buildService(properties, "app");

    Collection<ObjectStorageProviderDefinition> result = service.providers();

    assertEquals(1, result.size());
    assertEquals("minio", result.iterator().next().getCode());
  }

  @Test
  void providersShouldMarkDefaultProvider() {
    ObjectStorageProperties properties = new ObjectStorageProperties();
    properties.setDefaultProvider("minio");
    ObjectStorageProperties.ProviderProperties p1 =
        providerProps(ObjectStoragePlatformType.MINIO, true, "b1");
    ObjectStorageProperties.ProviderProperties p2 =
        providerProps(ObjectStoragePlatformType.MINIO, true, "b2");
    properties.setProviders(Map.of("minio", p1, "other", p2));
    ObjectStorageObjectServiceImpl service = buildService(properties, "app");

    List<ObjectStorageProviderDefinition> result = List.copyOf(service.providers());

    ObjectStorageProviderDefinition defaultDef =
        result.stream().filter(d -> "minio".equals(d.getCode())).findFirst().orElseThrow();
    assertTrue(defaultDef.getDefaultProvider());
  }

  @Test
  void providersShouldUseCodeAsNameWhenNameIsBlank() {
    ObjectStorageProperties properties = new ObjectStorageProperties();
    ObjectStorageProperties.ProviderProperties p =
        providerProps(ObjectStoragePlatformType.MINIO, true, "bkt");
    p.setName("  ");
    properties.setProviders(Map.of("minio-code", p));
    ObjectStorageObjectServiceImpl service = buildService(properties, "app");

    ObjectStorageProviderDefinition def = service.providers().iterator().next();
    assertEquals("minio-code", def.getName());
  }

  // ── findActiveById ───────────────────────────────────────────────────────

  @Test
  void findActiveByIdShouldDelegateToRepository() {
    ObjectStorageObject obj = new ObjectStorageObject();
    obj.setId("obj-1");
    when(repository.findActiveByIdAndTenantId("obj-1", "tenant-demo")).thenReturn(Optional.of(obj));
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");

    Optional<ObjectStorageObject> result = service.findActiveById("obj-1");

    assertTrue(result.isPresent());
    assertEquals("obj-1", result.get().getId());
  }

  @Test
  void findActiveByIdShouldReturnEmptyWhenNotFound() {
    when(repository.findActiveByIdAndTenantId("missing", "tenant-demo"))
        .thenReturn(Optional.empty());
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");

    assertTrue(service.findActiveById("missing").isEmpty());
  }

  // ── download ─────────────────────────────────────────────────────────────

  @Test
  void downloadShouldThrowWhenObjectNotFound() {
    when(repository.findActiveByIdAndTenantId("absent", "tenant-demo"))
        .thenReturn(Optional.empty());
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");

    assertThrows(NoSuchElementException.class, () -> service.download("absent"));
  }

  @Test
  void downloadShouldReturnReadResultFromDriver() {
    ObjectStorageObject obj = new ObjectStorageObject();
    obj.setId("obj-dl");
    obj.setProviderCode("minio");
    obj.setBucket("demo-bucket");
    obj.setObjectKey("tenant/demo.txt");
    obj.setOriginalFileName("demo.txt");

    when(repository.findActiveByIdAndTenantId("obj-dl", "tenant-demo"))
        .thenReturn(Optional.of(obj));
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    InputStream stream = new ByteArrayInputStream("hello".getBytes());
    ObjectStorageReadResult readResult =
        new ObjectStorageReadResult(stream, "text/plain", 5L, "demo.txt");
    when(driver.read(any(), eq("demo-bucket"), eq("tenant/demo.txt"), eq("demo.txt")))
        .thenReturn(readResult);

    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");
    ObjectStorageReadResult result = service.download("obj-dl");

    assertNotNull(result);
    assertEquals("text/plain", result.getContentType());
  }

  @Test
  void downloadImageShouldAllowImageAcrossWorkspaceContext() {
    ObjectStorageObject obj = new ObjectStorageObject();
    obj.setId("avatar-1");
    obj.setTenantId("original-tenant");
    obj.setProviderCode("minio");
    obj.setBucket("demo-bucket");
    obj.setObjectKey("avatars/user.png");
    obj.setOriginalFileName("avatar.png");
    obj.setContentType("image/png");
    obj.setSourceServiceName("rbac-avatar");
    when(repository.findActiveById("avatar-1")).thenReturn(Optional.of(obj));
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.read(any(), eq("demo-bucket"), eq("avatars/user.png"), eq("avatar.png")))
        .thenReturn(
            new ObjectStorageReadResult(
                new ByteArrayInputStream(new byte[] {1, 2, 3}), "image/png", 3L, "avatar.png"));
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");

    ObjectStorageReadResult result = service.downloadImage("avatar-1");

    assertEquals("image/png", result.getContentType());
  }

  @Test
  void downloadImageShouldAllowOrgTenantImageWithoutHeaderWhenUserIsMember() {
    // Simulate AuthorizationContextServiceImpl defaulting a non-admin <img> request (no X-Tenant-Id
    // header) to the user's personal tenant.
    authorizationContext = tenantContext("personal-tenant");
    TenantService tenantService = org.mockito.Mockito.mock(TenantService.class);
    when(tenantService.getCurrentUserTenants())
        .thenReturn(
            Set.of(
                new NamedTenantVo("personal-tenant", "Personal", TenantType.PERSONAL, null),
                new NamedTenantVo("org-tenant", "Org", TenantType.ORGANIZATION, null)));
    ObjectStorageObject obj = new ObjectStorageObject();
    obj.setId("banner-1");
    obj.setTenantId("org-tenant");
    obj.setProviderCode("minio");
    obj.setBucket("demo-bucket");
    obj.setObjectKey("tenants/org-tenant/banner.jpg");
    obj.setOriginalFileName("banner.jpg");
    obj.setContentType("image/jpeg");
    obj.setSourceServiceName("portal");
    when(repository.findActiveById("banner-1")).thenReturn(Optional.of(obj));
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.read(any(), eq("demo-bucket"), eq("tenants/org-tenant/banner.jpg"), eq("banner.jpg")))
        .thenReturn(
            new ObjectStorageReadResult(
                new ByteArrayInputStream(new byte[] {1, 2, 3}), "image/jpeg", 3L, "banner.jpg"));
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");
    service.setTenantService(tenantService);

    ObjectStorageReadResult result = service.downloadImage("banner-1");

    assertEquals("image/jpeg", result.getContentType());
  }

  @Test
  void downloadImageShouldRejectOtherTenantImageWithoutHeader() {
    authorizationContext = new AuthorizationContext();
    TenantService tenantService = org.mockito.Mockito.mock(TenantService.class);
    when(tenantService.getCurrentUserTenants())
        .thenReturn(
            Set.of(new NamedTenantVo("org-tenant", "Org", TenantType.ORGANIZATION, null)));
    ObjectStorageObject obj = new ObjectStorageObject();
    obj.setId("foreign-banner");
    obj.setTenantId("other-org-tenant");
    obj.setContentType("image/jpeg");
    obj.setSourceServiceName("portal");
    when(repository.findActiveById("foreign-banner")).thenReturn(Optional.of(obj));
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");
    service.setTenantService(tenantService);

    assertThrows(NoSuchElementException.class, () -> service.downloadImage("foreign-banner"));
    verify(driver, never()).read(any(), any(), any(), any());
  }

  @Test
  void downloadImageShouldRejectNonAvatarFromAnotherWorkspace() {
    ObjectStorageObject obj = new ObjectStorageObject();
    obj.setId("form-image-1");
    obj.setTenantId("another-tenant");
    obj.setContentType("image/png");
    obj.setSourceServiceName("json-schema-form");
    when(repository.findActiveById("form-image-1")).thenReturn(Optional.of(obj));
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");

    assertThrows(NoSuchElementException.class, () -> service.downloadImage("form-image-1"));
    verify(driver, never()).read(any(), any(), any(), any());
  }

  @Test
  void downloadImageShouldRejectNonImageObject() {
    ObjectStorageObject obj = new ObjectStorageObject();
    obj.setId("document-1");
    obj.setContentType("text/plain");
    when(repository.findActiveById("document-1")).thenReturn(Optional.of(obj));
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");

    assertThrows(NoSuchElementException.class, () -> service.downloadImage("document-1"));
    verify(driver, never()).read(any(), any(), any(), any());
  }

  @Test
  void downloadSourceShouldVerifyTenantAndSourceAndBoundContent() {
    ObjectStorageObject obj = new ObjectStorageObject();
    obj.setId("obj-source");
    obj.setTenantId("storage-tenant");
    obj.setSourceServiceName("ai");
    obj.setProviderCode("minio");
    obj.setBucket("demo-bucket");
    obj.setObjectKey("tenant/source.md");
    obj.setOriginalFileName("source.md");
    obj.setContentLength(5L);
    when(repository.findActiveByIdAndTenantId("obj-source", "storage-tenant"))
        .thenReturn(Optional.of(obj));
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.read(any(), eq("demo-bucket"), eq("tenant/source.md"), eq("source.md")))
        .thenReturn(
            new ObjectStorageReadResult(
                new ByteArrayInputStream("hello".getBytes(StandardCharsets.UTF_8)),
                "text/markdown",
                5L,
                "source.md"));
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");

    ObjectStorageSourceContent result =
        service.downloadSource("obj-source", "storage-tenant", "ai", 1024L);

    assertEquals("hello", new String(result.content(), StandardCharsets.UTF_8));
    assertEquals("source.md", result.fileName());
    assertEquals(5L, result.contentLength());
  }

  @Test
  void downloadSourceShouldHideObjectOwnedByAnotherSourceService() {
    ObjectStorageObject obj = new ObjectStorageObject();
    obj.setId("obj-source");
    obj.setSourceServiceName("dna");
    when(repository.findActiveByIdAndTenantId("obj-source", "storage-tenant"))
        .thenReturn(Optional.of(obj));
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");

    assertThrows(
        NoSuchElementException.class,
        () -> service.downloadSource("obj-source", "storage-tenant", "ai", 1024L));
    verify(driver, never()).read(any(), any(), any(), any());
  }

  // ── upload – null / empty file ────────────────────────────────────────────

  @Test
  void uploadShouldRejectNullFile() {
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");

    assertThrows(IllegalArgumentException.class, () -> service.upload(null, null));
  }

  @Test
  void uploadShouldRejectEmptyFile() {
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");
    MockMultipartFile empty = new MockMultipartFile("file", new byte[0]);

    assertThrows(IllegalArgumentException.class, () -> service.upload(empty, null));
  }

  @Test
  void uploadShouldRejectMissingTenantContext() {
    authorizationContext = null;
    org.simplepoint.core.ResourcePolicyContext.clear();
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");
    MockMultipartFile file =
        new MockMultipartFile("file", "demo.txt", "text/plain", "hello".getBytes());

    IllegalArgumentException ex =
        assertThrows(IllegalArgumentException.class, () -> service.upload(file, null));

    assertEquals("租户ID不能为空，请选择租户或传递 X-Tenant-Id", ex.getMessage());
  }

  @Test
  void uploadShouldUseAuthenticatedPersonalTenantWhenHeaderIsMissing() {
    authorizationContext = new AuthorizationContext();
    TenantService tenantService = org.mockito.Mockito.mock(TenantService.class);
    when(tenantService.getCurrentUserTenants())
        .thenReturn(Set.of(new NamedTenantVo("personal-tenant", "Personal", TenantType.PERSONAL)));
    when(quotaRepository.findActiveByTenantId("personal-tenant")).thenReturn(Optional.empty());
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.write(any(), any()))
        .thenReturn(
            new ObjectStorageWriteResult(
                "demo-bucket", "tenants/personal-tenant/file.txt", "etag", null));
    when(repository.findActiveByProviderCodeAndBucketAndObjectKey(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");
    service.setTenantService(tenantService);
    MockMultipartFile file =
        new MockMultipartFile("file", "file.txt", "text/plain", "hello".getBytes());

    ObjectStorageObject uploaded = service.upload(file, null);

    assertEquals("personal-tenant", uploaded.getTenantId());
  }

  @Test
  void limitShouldRejectMissingTenantContext() {
    authorizationContext = null;
    org.simplepoint.core.ResourcePolicyContext.clear();
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");

    IllegalArgumentException ex =
        assertThrows(
            IllegalArgumentException.class, () -> service.limit(Map.of(), Pageable.unpaged()));

    assertEquals("租户ID不能为空，请选择租户或传递 X-Tenant-Id", ex.getMessage());
  }

  @Test
  void limitShouldUseExplicitTenantIsolationInsteadOfSelfDataScope() {
    Pageable pageable = Pageable.unpaged();
    DataScopeCondition previous =
        new DataScopeCondition("SELF", "createOrgDeptId", "createdBy", "user-1", Set.of());
    DataScopeContext.set(previous);
    when(repository.limitScoped(any(), any(), eq(pageable)))
        .thenAnswer(
            invocation -> {
              assertTrue(DataScopeContext.get().isAllData());
              Map<String, String> attributes = invocation.getArgument(0);
              Map<String, String> mandatory = invocation.getArgument(1);
              assertTrue(!attributes.containsKey("tenantId"));
              assertEquals("tenant-demo", mandatory.get("tenantId"));
              return org.springframework.data.domain.Page.empty(pageable);
            });
    ObjectStorageObjectServiceImpl service = buildService(configuredProperties(), "app");

    try {
      service.limit(Map.of(), pageable);
      assertEquals(previous, DataScopeContext.get());
    } finally {
      DataScopeContext.clear();
    }
  }

  // ── upload – provider resolution ──────────────────────────────────────────

  @Test
  void uploadShouldThrowWhenNoProvidersConfigured() {
    ObjectStorageObjectServiceImpl service = buildService(new ObjectStorageProperties(), "app");
    MockMultipartFile file = new MockMultipartFile("file", "f.txt", "text/plain", "x".getBytes());

    assertThrows(IllegalStateException.class, () -> service.upload(file, null));
  }

  @Test
  void uploadShouldThrowWhenProviderNotFound() {
    ObjectStorageProperties properties = configuredProperties();
    ObjectStorageObjectServiceImpl service = buildService(properties, "app");

    ObjectStorageUploadRequest request = new ObjectStorageUploadRequest();
    request.setProviderCode("nonexistent");

    MockMultipartFile file = new MockMultipartFile("file", "f.txt", "text/plain", "x".getBytes());

    assertThrows(NoSuchElementException.class, () -> service.upload(file, request));
  }

  @Test
  void uploadShouldThrowWhenProviderIsDisabled() {
    ObjectStorageProperties properties = new ObjectStorageProperties();
    ObjectStorageProperties.ProviderProperties disabled =
        providerProps(ObjectStoragePlatformType.MINIO, false, "bkt");
    properties.setDefaultProvider("minio");
    properties.setProviders(Map.of("minio", disabled));
    ObjectStorageObjectServiceImpl service = buildService(properties, "app");

    MockMultipartFile file = new MockMultipartFile("file", "f.txt", "text/plain", "x".getBytes());

    assertThrows(IllegalStateException.class, () -> service.upload(file, null));
  }

  @Test
  void uploadShouldThrowWhenNoBucketConfigured() {
    final ObjectStorageProperties properties = new ObjectStorageProperties();
    ObjectStorageProperties.ProviderProperties p = new ObjectStorageProperties.ProviderProperties();
    p.setEnabled(true);
    p.setType(ObjectStoragePlatformType.MINIO);
    p.setBucket("  "); // blank bucket
    properties.setDefaultProvider("minio");
    properties.setProviders(Map.of("minio", p));
    ObjectStorageObjectServiceImpl service = buildService(properties, "app");

    MockMultipartFile file = new MockMultipartFile("file", "f.txt", "text/plain", "x".getBytes());

    assertThrows(IllegalStateException.class, () -> service.upload(file, null));
  }

  // ── upload – quota enforcement ────────────────────────────────────────────

  @Test
  void uploadShouldRejectWhenQuotaExceeded() {
    final ObjectStorageProperties properties = configuredProperties();
    ObjectStorageTenantQuota quota = new ObjectStorageTenantQuota();
    quota.setTenantId("tenant-demo");
    quota.setEnabled(true);
    quota.setQuotaBytes(10L);
    when(quotaRepository.findActiveByTenantId("tenant-demo")).thenReturn(Optional.of(quota));
    when(repository.sumActiveContentLengthByTenantId("tenant-demo")).thenReturn(9L);

    ObjectStorageObjectServiceImpl service = buildService(properties, "common");

    MockMultipartFile file =
        new MockMultipartFile("file", "demo.txt", "text/plain", "ab".getBytes());

    assertThrows(IllegalStateException.class, () -> service.upload(file, null));
    verify(driver, never()).write(any(), any());
  }

  @Test
  void uploadShouldAllowWhenWithinQuota() {
    final ObjectStorageProperties properties = configuredProperties();
    ObjectStorageTenantQuota quota = new ObjectStorageTenantQuota();
    quota.setTenantId("tenant-demo");
    quota.setEnabled(true);
    quota.setQuotaBytes(1000L);
    when(quotaRepository.findActiveByTenantId("tenant-demo")).thenReturn(Optional.of(quota));
    when(repository.sumActiveContentLengthByTenantId("tenant-demo")).thenReturn(5L);
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.write(any(), any()))
        .thenReturn(
            new ObjectStorageWriteResult(
                "demo-bucket", "tenant-demo/2025/01/01/uuid-demo.txt", "etag", "http://url"));
    when(repository.findActiveByProviderCodeAndBucketAndObjectKey(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    ObjectStorageObjectServiceImpl service = buildService(properties, "app");
    MockMultipartFile file =
        new MockMultipartFile("file", "demo.txt", "text/plain", "hello".getBytes());

    ObjectStorageObject result = service.upload(file, null);
    assertNotNull(result);
  }

  @Test
  void uploadShouldAllowWhenQuotaIsDisabled() {
    final ObjectStorageProperties properties = configuredProperties();
    ObjectStorageTenantQuota quota = new ObjectStorageTenantQuota();
    quota.setTenantId("tenant-demo");
    quota.setEnabled(false);
    quota.setQuotaBytes(1L); // very small but disabled
    when(quotaRepository.findActiveByTenantId("tenant-demo")).thenReturn(Optional.of(quota));
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.write(any(), any()))
        .thenReturn(
            new ObjectStorageWriteResult(
                "demo-bucket", "tenant-demo/file.txt", "etag", "http://url"));
    when(repository.findActiveByProviderCodeAndBucketAndObjectKey(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    ObjectStorageObjectServiceImpl service = buildService(properties, "app");
    MockMultipartFile file =
        new MockMultipartFile("file", "f.txt", "text/plain", "data".getBytes());

    assertNotNull(service.upload(file, null));
  }

  // ── upload – object key conflict ──────────────────────────────────────────

  @Test
  void uploadShouldThrowWhenObjectKeyAlreadyExists() {
    final ObjectStorageProperties properties = configuredProperties();
    when(quotaRepository.findActiveByTenantId("tenant-demo")).thenReturn(Optional.empty());

    ObjectStorageUploadRequest request = new ObjectStorageUploadRequest();
    request.setObjectKey("existing/key.txt");

    when(repository.findActiveByProviderCodeAndBucketAndObjectKey(
            eq("minio"), eq("demo-bucket"), eq("tenants/tenant-demo/existing/key.txt")))
        .thenReturn(Optional.of(new ObjectStorageObject()));

    ObjectStorageObjectServiceImpl service = buildService(properties, "app");
    MockMultipartFile file =
        new MockMultipartFile("file", "f.txt", "text/plain", "data".getBytes());

    assertThrows(IllegalArgumentException.class, () -> service.upload(file, request));
  }

  // ── upload – metadata persistence ────────────────────────────────────────

  @Test
  void uploadShouldUseDefaultProviderAndPersistMetadata() {
    ObjectStorageProperties properties = configuredProperties();
    when(quotaRepository.findActiveByTenantId("tenant-demo")).thenReturn(Optional.empty());
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.write(any(), any()))
        .thenReturn(
            new ObjectStorageWriteResult(
                "demo-bucket",
                "tenant/demo.txt",
                "etag-1",
                "http://127.0.0.1/demo-bucket/tenant/demo.txt"));
    when(repository.findActiveByProviderCodeAndBucketAndObjectKey(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(repository.save(any())).thenAnswer(invocation -> invocation.getArgument(0));

    ObjectStorageObjectServiceImpl service = buildService(properties, "common");

    MockMultipartFile file =
        new MockMultipartFile("file", "demo.txt", "text/plain", "hello".getBytes());
    ObjectStorageObject object = service.upload(file, null);

    ArgumentCaptor<ObjectStorageWriteRequest> writeRequestCaptor =
        ArgumentCaptor.forClass(ObjectStorageWriteRequest.class);
    verify(driver).write(any(), writeRequestCaptor.capture());
    assertEquals("demo-bucket", writeRequestCaptor.getValue().getBucket());
    assertEquals("demo.txt", object.getOriginalFileName());
    assertEquals("demo-bucket", object.getBucket());
    assertEquals("common", object.getSourceServiceName());
    assertEquals(ObjectStoragePlatformType.MINIO, object.getProviderType());
  }

  @Test
  void uploadShouldUseCustomFileNameFromRequest() {
    final ObjectStorageProperties properties = configuredProperties();
    when(quotaRepository.findActiveByTenantId("tenant-demo")).thenReturn(Optional.empty());
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.write(any(), any()))
        .thenReturn(
            new ObjectStorageWriteResult(
                "demo-bucket", "tenant-demo/custom-name.pdf", "etag", "http://url"));
    when(repository.findActiveByProviderCodeAndBucketAndObjectKey(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    ObjectStorageUploadRequest request = new ObjectStorageUploadRequest();
    request.setFileName("custom-name.pdf");
    request.setSourceServiceName("custom-service");

    ObjectStorageObjectServiceImpl service = buildService(properties, "app");
    MockMultipartFile file =
        new MockMultipartFile("file", "original.txt", "application/pdf", "data".getBytes());

    ObjectStorageObject result = service.upload(file, request);

    assertEquals("custom-name.pdf", result.getOriginalFileName());
    assertEquals("custom-service", result.getSourceServiceName());
  }

  @Test
  void uploadShouldNullifyContentTypeWhenBlank() {
    ObjectStorageProperties properties = configuredProperties();
    when(quotaRepository.findActiveByTenantId("tenant-demo")).thenReturn(Optional.empty());
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.write(any(), any()))
        .thenReturn(new ObjectStorageWriteResult("demo-bucket", "key", "etag", null));
    when(repository.findActiveByProviderCodeAndBucketAndObjectKey(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    ObjectStorageObjectServiceImpl service = buildService(properties, "app");
    // null content type should default to application/octet-stream
    MockMultipartFile file = new MockMultipartFile("file", "f.bin", null, "raw".getBytes());

    ObjectStorageObject result = service.upload(file, null);
    assertEquals("application/octet-stream", result.getContentType());
  }

  @Test
  void uploadShouldSetEtagAndAccessUrlFromWriteResult() {
    ObjectStorageProperties properties = configuredProperties();
    when(quotaRepository.findActiveByTenantId("tenant-demo")).thenReturn(Optional.empty());
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.write(any(), any()))
        .thenReturn(
            new ObjectStorageWriteResult("demo-bucket", "key.txt", "my-etag", "http://access-url"));
    when(repository.findActiveByProviderCodeAndBucketAndObjectKey(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    ObjectStorageObjectServiceImpl service = buildService(properties, "app");
    MockMultipartFile file =
        new MockMultipartFile("file", "f.txt", "text/plain", "data".getBytes());

    ObjectStorageObject result = service.upload(file, null);
    assertEquals("my-etag", result.getETag());
    assertEquals("http://access-url", result.getAccessUrl());
  }

  @Test
  void uploadShouldDeleteObjectWhenSaveFails() {
    ObjectStorageProperties properties = configuredProperties();
    when(quotaRepository.findActiveByTenantId("tenant-demo")).thenReturn(Optional.empty());
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.write(any(), any()))
        .thenReturn(new ObjectStorageWriteResult("demo-bucket", "key.txt", "etag", "http://url"));
    when(repository.findActiveByProviderCodeAndBucketAndObjectKey(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(repository.save(any())).thenThrow(new RuntimeException("DB error"));

    ObjectStorageObjectServiceImpl service = buildService(properties, "app");
    MockMultipartFile file =
        new MockMultipartFile("file", "f.txt", "text/plain", "data".getBytes());

    assertThrows(RuntimeException.class, () -> service.upload(file, null));
    verify(driver).delete(any(), eq("demo-bucket"), eq("key.txt"));
  }

  @Test
  void uploadShouldUseDirectoryFromRequest() {
    final ObjectStorageProperties properties = configuredProperties();
    when(quotaRepository.findActiveByTenantId("tenant-demo")).thenReturn(Optional.empty());
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.write(any(), any()))
        .thenReturn(
            new ObjectStorageWriteResult(
                "demo-bucket", "uploads/tenant-demo/2025/01/01/uuid-f.txt", "etag", "http://url"));
    when(repository.findActiveByProviderCodeAndBucketAndObjectKey(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    ObjectStorageUploadRequest request = new ObjectStorageUploadRequest();
    request.setDirectory("uploads");

    ObjectStorageObjectServiceImpl service = buildService(properties, "app");
    MockMultipartFile file =
        new MockMultipartFile("file", "f.txt", "text/plain", "data".getBytes());

    ObjectStorageObject result = service.upload(file, request);
    assertNotNull(result);
    ArgumentCaptor<ObjectStorageWriteRequest> captor =
        ArgumentCaptor.forClass(ObjectStorageWriteRequest.class);
    verify(driver).write(any(), captor.capture());
    assertTrue(captor.getValue().getObjectKey().startsWith("tenants/tenant-demo/uploads/"));
  }

  @Test
  void uploadShouldAutoSelectSingleEnabledProviderWhenDefaultNotSet() {
    ObjectStorageProperties properties = new ObjectStorageProperties();
    // no defaultProvider set
    ObjectStorageProperties.ProviderProperties p =
        providerProps(ObjectStoragePlatformType.MINIO, true, "bucket-auto");
    properties.setProviders(Map.of("auto-minio", p));

    when(quotaRepository.findActiveByTenantId("tenant-demo")).thenReturn(Optional.empty());
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    when(driver.write(any(), any()))
        .thenReturn(new ObjectStorageWriteResult("bucket-auto", "key.txt", "etag", "http://url"));
    when(repository.findActiveByProviderCodeAndBucketAndObjectKey(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    ObjectStorageObjectServiceImpl service = buildService(properties, "app");
    MockMultipartFile file =
        new MockMultipartFile("file", "f.txt", "text/plain", "data".getBytes());

    ObjectStorageObject result = service.upload(file, null);
    assertEquals("auto-minio", result.getProviderCode());
  }

  @Test
  void hiddenFilenameIsNotLeakedThroughDownloadHeaders() {
    authorizationContext.setResourceFieldPermissions(
        Map.of(
            "storage.objects.view",
            Map.of(ObjectStorageObject.class.getName() + "#originalFileName", "HIDDEN")));
    org.simplepoint.core.ResourcePolicyContext.set("storage.objects.view");
    var object = new ObjectStorageObject();
    object.setId("file");
    object.setProviderCode("minio");
    object.setBucket("bucket");
    object.setObjectKey("key");
    object.setOriginalFileName("confidential.txt");
    when(repository.findActiveByIdAndTenantId("file", "tenant-demo"))
        .thenReturn(Optional.of(object));
    when(driver.supports(ObjectStoragePlatformType.MINIO)).thenReturn(true);
    var expected =
        new ObjectStorageReadResult(
            new ByteArrayInputStream(new byte[0]), "text/plain", 0L, "download");
    when(driver.read(any(), eq("bucket"), eq("key"), eq("download"))).thenReturn(expected);
    assertEquals(expected, buildService(configuredProperties(), "app").download("file"));
  }

  private void restrictToSelf() {
    authorizationContext.setUserId("reader");
    authorizationContext.setResourceDataScopes(
        Map.of(
            "storage.objects.view",
            new org.simplepoint.core.ResourceDataScope("SELF", Set.of(), false)));
    org.simplepoint.core.ResourcePolicyContext.set("storage.objects.view");
  }

  @Test
  void directDownloadAndLookupHonorTheSamePageScopeAsTheList() {
    restrictToSelf();
    var other = new ObjectStorageObject();
    other.setId("other");
    other.setCreatedBy("someone-else");
    when(repository.findActiveByIdAndTenantId("other", "tenant-demo"))
        .thenReturn(Optional.of(other));
    var service = buildService(configuredProperties(), "app");
    assertTrue(service.findActiveById("other").isEmpty());
    assertThrows(
        org.springframework.security.access.AccessDeniedException.class,
        () -> service.download("other"));
    org.mockito.Mockito.verifyNoInteractions(driver);
  }

  @Test
  void mixedBatchIsRejectedBeforeAnyPhysicalFileIsDeleted() {
    restrictToSelf();
    var own = new ObjectStorageObject();
    own.setId("own");
    own.setCreatedBy("reader");
    var other = new ObjectStorageObject();
    other.setId("other");
    other.setCreatedBy("someone-else");
    var ids = List.of("own", "other");
    when(repository.findAllActiveByIdsAndTenantId(ids, "tenant-demo"))
        .thenReturn(List.of(own, other));
    var service = buildService(configuredProperties(), "app");
    assertThrows(
        org.springframework.security.access.AccessDeniedException.class,
        () -> service.removeByIds(ids));
    org.mockito.Mockito.verifyNoInteractions(driver);
    verify(repository, never()).deleteByIds(any());
  }

  @Test
  void deniedUploadNeverCallsTheStorageDriver() {
    authorizationContext.setResourceDataScopes(
        Map.of(
            "storage.objects.view",
            new org.simplepoint.core.ResourceDataScope("DENY", Set.of(), false)));
    org.simplepoint.core.ResourcePolicyContext.set("storage.objects.view");
    var service = buildService(configuredProperties(), "app");
    var file = new MockMultipartFile("file", "file.txt", "text/plain", "body".getBytes());
    assertThrows(
        org.springframework.security.access.AccessDeniedException.class,
        () -> service.upload(file, null));
    org.mockito.Mockito.verifyNoInteractions(driver);
    verify(repository, never()).save(any());
  }

  // ── helpers ───────────────────────────────────────────────────────────────

  private ObjectStorageObjectServiceImpl buildService(
      final ObjectStorageProperties properties, final String applicationName) {
    return new ObjectStorageObjectServiceImpl(
        repository,
        detailsProviderService,
        quotaRepository,
        List.of(driver),
        properties,
        applicationName) {
      @Override
      public AuthorizationContext getAuthorizationContext() {
        return authorizationContext;
      }
    };
  }

  private static AuthorizationContext tenantContext(final String tenantId) {
    AuthorizationContext context = new AuthorizationContext();
    context.setAttributes(Map.of("X-Tenant-Id", tenantId));
    return context;
  }

  static ObjectStorageProperties configuredProperties() {
    ObjectStorageProperties properties = new ObjectStorageProperties();
    properties.setDefaultProvider("minio");
    ObjectStorageProperties.ProviderProperties provider =
        providerProps(ObjectStoragePlatformType.MINIO, true, "demo-bucket");
    provider.setEndpoint("http://127.0.0.1:9000");
    provider.setAccessKey("minio");
    provider.setSecretKey("minio123");
    properties.setProviders(Map.of("minio", provider));
    return properties;
  }

  private static ObjectStorageProperties.ProviderProperties providerProps(
      final ObjectStoragePlatformType type, final boolean enabled, final String bucket) {
    ObjectStorageProperties.ProviderProperties p = new ObjectStorageProperties.ProviderProperties();
    p.setEnabled(enabled);
    p.setType(type);
    p.setBucket(bucket);
    return p;
  }
}
