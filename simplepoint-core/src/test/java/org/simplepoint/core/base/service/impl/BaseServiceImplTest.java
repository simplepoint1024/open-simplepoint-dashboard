/*
 * Copyright (c) 2025 Jinxu Liu or Organization
 * Licensed under the Apache License, Version 2.0 (the "License");
 */

package org.simplepoint.core.base.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.hutool.core.bean.copier.CopyOptions;
import java.io.Serial;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.api.base.BaseEntity;
import org.simplepoint.api.base.BaseRepository;
import org.simplepoint.api.base.TenantBaseEntity;
import org.simplepoint.api.base.audit.ModifyDataAuditingService;
import org.simplepoint.api.security.generator.JsonSchemaGenerator;
import org.simplepoint.api.security.service.DetailsProviderService;
import org.simplepoint.api.security.service.JsonSchemaDetailsService;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.ResourcePolicyContext;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.AccessDeniedException;

@SuppressWarnings({"unchecked", "rawtypes"})
class BaseServiceImplTest {

  // ---- Stub entity --------------------------------------------------------

  static class StubEntity implements BaseEntity<String> {
    private boolean active;
    @Serial private static final long serialVersionUID = 1L;
    private String id;
    private Instant createdAt;
    private Instant updatedAt;
    private Instant deletedAt;
    private String createdBy;
    private String updatedBy;
    private String createOrgDeptId;
    private String orgId;

    @io.swagger.v3.oas.annotations.media.Schema(minLength = 2, maxLength = 10, pattern = "^[A-Z]+$")
    @jakarta.validation.constraints.Pattern(regexp = "[A-Z]+")
    private String formCode;

    public String getFormCode() {
      return formCode;
    }

    public void setFormCode(String value) {
      formCode = value;
    }

    @jakarta.persistence.Column(precision = 19, scale = 2)
    private java.math.BigDecimal amount;

    public java.math.BigDecimal getAmount() {
      return amount;
    }

    public void setAmount(java.math.BigDecimal value) {
      amount = value;
    }

    @Override
    public String getId() {
      return id;
    }

    @Override
    public void setId(String s) {
      this.id = s;
    }

    @Override
    public Instant getCreatedAt() {
      return createdAt;
    }

    @Override
    public void setCreatedAt(Instant t) {
      this.createdAt = t;
    }

    @Override
    public Instant getUpdatedAt() {
      return updatedAt;
    }

    @Override
    public void setUpdatedAt(Instant t) {
      this.updatedAt = t;
    }

    @Override
    public Instant getDeletedAt() {
      return deletedAt;
    }

    @Override
    public void setDeletedAt(Instant t) {
      this.deletedAt = t;
    }

    @Override
    public String getCreatedBy() {
      return createdBy;
    }

    @Override
    public void setCreatedBy(String s) {
      this.createdBy = s;
    }

    @Override
    public String getUpdatedBy() {
      return updatedBy;
    }

    @Override
    public void setUpdatedBy(String s) {
      this.updatedBy = s;
    }

    @Override
    public String getCreateOrgDeptId() {
      return createOrgDeptId;
    }

    @Override
    public void setCreateOrgDeptId(String s) {
      this.createOrgDeptId = s;
    }

    public String getOrgId() {
      return orgId;
    }

    public void setOrgId(String orgId) {
      this.orgId = orgId;
    }
  }

  // ---- Stub tenant entity -------------------------------------------------

  static class StubTenantEntity extends StubEntity implements TenantBaseEntity<String> {
    private String tenantId;

    @Override
    public String getTenantId() {
      return tenantId;
    }

    @Override
    public void setTenantId(String tenantId) {
      this.tenantId = tenantId;
    }
  }

  // ---- Concrete service under test ----------------------------------------

  static class TestServiceImpl
      extends BaseServiceImpl<BaseRepository<StubEntity, String>, StubEntity, String> {

    AuthorizationContext injectedContext;

    TestServiceImpl(BaseRepository<StubEntity, String> repo, DetailsProviderService dps) {
      super(repo, dps);
    }

    @Override
    public AuthorizationContext getAuthorizationContext() {
      return injectedContext;
    }
  }

  // ---- Fields -------------------------------------------------------------

  private BaseRepository<StubEntity, String> repository;
  private DetailsProviderService detailsProviderService;
  private TestServiceImpl service;

  @BeforeEach
  void setUp() {
    repository = mock(BaseRepository.class);
    detailsProviderService = mock(DetailsProviderService.class);
    service = new TestServiceImpl(repository, detailsProviderService);
    service.injectedContext = new AuthorizationContext();
    service.injectedContext.setDataScopeType("ALL");
  }

  // ---- Tests: delegation to repository -----------------------------------

  @Test
  void declarativeRulesRejectCreateBatchAndEditBeforePersistenceOrAuditing() {
    try (var factory = jakarta.validation.Validation.buildDefaultValidatorFactory()) {
      org.springframework.test.util.ReflectionTestUtils.setField(
          service, "formValidator", factory.getValidator());
      var om = new com.fasterxml.jackson.databind.ObjectMapper();
      setupSchemaGeneratorMocks(StubEntity.class, om);
      detailsProviderService
          .getDialect(JsonSchemaGenerator.class)
          .generateSchema(StubEntity.class)
          .withObject("/properties")
          .putObject("formCode")
          .put("type", "string");
      var before = new StubEntity();
      before.setId("existing");
      before.setFormCode("VALID");
      var incoming = new StubEntity();
      incoming.setId("existing");
      incoming.setFormCode("invalid-secret");
      when(repository.findById("existing")).thenReturn(Optional.of(before));
      var audit = mock(ModifyDataAuditingService.class);
      when(detailsProviderService.getDialects(ModifyDataAuditingService.class))
          .thenReturn(Set.of(audit));
      assertThatThrownBy(() -> service.create(incoming))
          .isInstanceOf(org.simplepoint.core.validation.InvalidFormException.class);
      assertThatThrownBy(() -> service.create(List.of(before, incoming)))
          .isInstanceOf(org.simplepoint.core.validation.InvalidFormException.class);
      assertThatThrownBy(() -> service.modifyById(incoming))
          .isInstanceOf(org.simplepoint.core.validation.InvalidFormException.class);
      assertThat(before.getFormCode()).isEqualTo("VALID");
      verify(repository, never()).save(any());
      verify(repository, never()).saveAll(any());
      verify(repository, never()).updateById(any());
      org.mockito.Mockito.verifyNoInteractions(audit);
    }
  }

  @Test
  void createCannotBypassNonWritablePrimitiveField() {
    service.injectedContext.setFieldPermissions(Map.of("StubEntity#active", "VISIBLE"));
    StubEntity incoming = new StubEntity();
    incoming.active = true;
    assertThatThrownBy(() -> service.create(incoming)).isInstanceOf(AccessDeniedException.class);
    verify(repository, never()).save(any());
  }

  @Test
  void noAuthorizationContextCannotReadOrCreateBusinessRows() {
    service.injectedContext = null;
    when(repository.findById("row")).thenReturn(Optional.of(new StubEntity()));
    assertThat(service.findById("row")).isEmpty();
    assertThatThrownBy(() -> service.create(new StubEntity()))
        .isInstanceOf(AccessDeniedException.class);
    verify(repository, never()).save(any());
  }

  @Test
  void findById_delegatesToRepository() {
    StubEntity entity = new StubEntity();
    when(repository.findById("id-1")).thenReturn(Optional.of(entity));

    Optional<StubEntity> result = service.findById("id-1");

    assertThat(result).contains(entity);
  }

  @Test
  void findAllByIds_delegatesToRepository() {
    StubEntity e1 = new StubEntity();
    when(repository.findAllByIds(any(Iterable.class))).thenReturn(List.of(e1));

    List<StubEntity> result = service.findAllByIds(List.of("a", "b"));

    assertThat(result).containsExactly(e1);
  }

  @Test
  void findAll_delegatesToRepository() {
    StubEntity e = new StubEntity();
    when(repository.limit(any(Map.class), any())).thenReturn((Page) new PageImpl<>(List.of(e)));

    List<StubEntity> result = service.findAll(Map.of("k", "v"));

    assertThat(result).containsExactly(e);
  }

  @Test
  void existsById_delegatesToRepository() {
    StubEntity entity = new StubEntity();
    when(repository.findById("x")).thenReturn(Optional.of(entity));

    assertThat(service.existsById("x")).isTrue();
  }

  @Test
  void exists_delegatesToRepository() {
    StubEntity e = new StubEntity();
    when(repository.exists(e)).thenReturn(false);

    assertThat(service.exists(e)).isFalse();
  }

  @Test
  void count_delegatesToRepository() {
    StubEntity e = new StubEntity();
    when(repository.count(e)).thenReturn(5L);

    assertThat(service.count(e)).isEqualTo(5L);
  }

  @Test
  void flush_delegatesToRepository() {
    service.flush();
    verify(repository).flush();
  }

  @Test
  void removeAll_delegatesToRepository() {
    service.removeAll();
    verify(repository).deleteAll();
  }

  @Test
  void removeById_doesNotDeleteUnverifiedId() {
    when(repository.findById("id-1")).thenReturn(Optional.empty());

    service.removeById("id-1");

    verify(repository, never()).deleteById("id-1");
  }

  @Test
  void removeByIds_whenNoMatchingEntities_doesNotDeleteUnverifiedIds() {
    when(repository.findAllByIds(any())).thenReturn(List.of());

    service.removeByIds(List.of("a", "b"));

    verify(repository, never()).deleteByIds(any());
  }

  // ---- Tests: create -----------------------------------------------------

  @Test
  void create_single_savesAndReturns() {
    StubEntity entity = new StubEntity();
    entity.setId("new-1");
    when(repository.save(entity)).thenReturn(entity);
    when(detailsProviderService.getDialects(ModifyDataAuditingService.class)).thenReturn(Set.of());

    StubEntity result = service.create(entity);

    assertThat(result).isSameAs(entity);
    verify(repository).save(entity);
  }

  @Test
  void create_collection_savesAndReturns() {
    StubEntity e1 = new StubEntity();
    when(repository.saveAll(any())).thenReturn(List.of(e1));
    when(detailsProviderService.getDialects(ModifyDataAuditingService.class)).thenReturn(Set.of());

    List<StubEntity> result = service.create(List.of(e1));

    assertThat(result).containsExactly(e1);
  }

  @Test
  void create_stampsTrustedOwnerAndDepartmentForDataScope() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("user-1");
    ctx.setDataScopeType("SELF");
    ctx.setAttributes(Map.of("X-Org-Dept-Id", "dept-1"));
    service.injectedContext = ctx;
    StubEntity entity = new StubEntity();
    entity.setCreatedBy("forged-user");
    entity.setCreateOrgDeptId("forged-dept");
    when(repository.save(entity)).thenReturn(entity);
    when(detailsProviderService.getDialects(ModifyDataAuditingService.class)).thenReturn(Set.of());

    service.create(entity);

    assertThat(entity.getCreatedBy()).isEqualTo("user-1");
    assertThat(entity.getUpdatedBy()).isEqualTo("user-1");
    assertThat(entity.getCreateOrgDeptId()).isEqualTo("dept-1");
  }

  @Test
  void create_rejectsRowOutsideActiveDepartmentScopeBeforeSaving() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("user-1");
    ctx.setDataScopeType("CUSTOM");
    ctx.setDeptIds(Set.of("dept-allowed"));
    ctx.setAttributes(Map.of("X-Org-Dept-Id", "dept-other"));
    service.injectedContext = ctx;

    assertThatThrownBy(() -> service.create(new StubEntity()))
        .isInstanceOf(AccessDeniedException.class);
    verify(repository, never()).save(any());
  }

  // ---- Tests: tenant ID injection ----------------------------------------

  @Test
  void applyCurrentTenantId_setsIdOnTenantEntity_whenContextPresent() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setDataScopeType("ALL");
    ctx.setAttributes(Map.of("X-Tenant-Id", "tenant-abc"));
    service.injectedContext = ctx;

    StubTenantEntity entity = new StubTenantEntity();
    when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(detailsProviderService.getDialects(ModifyDataAuditingService.class)).thenReturn(Set.of());

    service.create(entity);

    assertThat(entity.getTenantId()).isEqualTo("tenant-abc");
  }

  @Test
  void applyCurrentTenantId_overwritesClientTenantWithCurrentTenant() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setDataScopeType("ALL");
    ctx.setAttributes(Map.of("X-Tenant-Id", "tenant-abc"));
    service.injectedContext = ctx;

    StubTenantEntity entity = new StubTenantEntity();
    entity.setTenantId("existing-tenant");
    when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(detailsProviderService.getDialects(ModifyDataAuditingService.class)).thenReturn(Set.of());

    service.create(entity);

    assertThat(entity.getTenantId()).isEqualTo("tenant-abc");
  }

  @Test
  void applyCurrentTenantId_throwsWhenTenantEntityHasNoTenantContext() {
    service.injectedContext = null;
    StubTenantEntity entity = new StubTenantEntity();

    org.assertj.core.api.Assertions.assertThatThrownBy(() -> service.create(entity))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("Tenant-aware entity requires an active tenant context");

    verify(repository, never()).save(any());
  }

  @Test
  void applyCurrentTenantId_skipsNonTenantEntity() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setDataScopeType("ALL");
    ctx.setAttributes(Map.of("X-Tenant-Id", "tenant-abc"));
    service.injectedContext = ctx;

    StubEntity entity = new StubEntity();
    when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(detailsProviderService.getDialects(ModifyDataAuditingService.class)).thenReturn(Set.of());

    service.create(entity);

    assertThat(entity.getId()).isNull();
  }

  @Test
  void currentTenantId_returnsNull_whenContextIsNull() {
    service.injectedContext = null;
    assertThat(service.currentTenantId()).isNull();
  }

  @Test
  void currentTenantId_returnsNull_whenAttributeBlank() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setAttributes(Map.of("X-Tenant-Id", "  "));
    service.injectedContext = ctx;

    assertThat(service.currentTenantId()).isNull();
  }

  @Test
  void currentTenantId_returnsNull_whenAttributeAbsent() {
    AuthorizationContext ctx = new AuthorizationContext();
    service.injectedContext = ctx;

    assertThat(service.currentTenantId()).isNull();
  }

  // ---- Tests: getModifyDataAuditingServices ------------------------------

  @Test
  void getModifyDataAuditingServices_returnsDialects() {
    ModifyDataAuditingService auditor = mock(ModifyDataAuditingService.class);
    when(detailsProviderService.getDialects(ModifyDataAuditingService.class))
        .thenReturn(Set.of(auditor));

    Collection<ModifyDataAuditingService> services = service.getModifyDataAuditingServices();

    assertThat(services).containsExactly(auditor);
  }

  @Test
  void getModifyDataAuditingServices_returnsEmptySet_whenExceptionThrown() {
    when(detailsProviderService.getDialects(ModifyDataAuditingService.class))
        .thenThrow(new RuntimeException("No beans"));

    Collection<ModifyDataAuditingService> services = service.getModifyDataAuditingServices();

    assertThat(services).isEmpty();
  }

  // ---- Tests: limit ------------------------------------------------------

  @Test
  void limit_delegatesToRepositoryAndCallsValidate() {
    Page<StubEntity> page = new PageImpl<>(List.of());
    JsonSchemaDetailsService jss = mock(JsonSchemaDetailsService.class);
    when(detailsProviderService.getDialect(JsonSchemaDetailsService.class)).thenReturn(jss);
    when(repository.limit(any(), any())).thenReturn((Page) page);

    Page<StubEntity> result = service.limit(Map.of(), PageRequest.of(0, 10));

    assertThat(result).isSameAs(page);
    verify(repository)
        .limit(
            org.mockito.ArgumentMatchers.argThat(
                attributes -> "is:null".equals(attributes.get("deletedAt"))),
            any());
  }

  // ---- Tests: getCopyOptions ---------------------------------------------

  @Test
  void getCopyOptions_returnsNonNull() {
    CopyOptions opts = service.getCopyOptions();
    assertThat(opts).isNotNull();
  }

  // ---- Tests: modifyById -------------------------------------------------

  @Test
  void modifyById_throwsNpe_whenEntityNull() {
    assertThatThrownBy(() -> service.modifyById(null)).isInstanceOf(NullPointerException.class);
  }

  @Test
  void modifyById_throwsNpe_whenEntityIdNull() {
    StubEntity entity = new StubEntity();

    assertThatThrownBy(() -> service.modifyById(entity)).isInstanceOf(NullPointerException.class);
  }

  @Test
  void modifyById_whenEntityNotFound_rejectsUpsert() {
    StubEntity entity = new StubEntity();
    entity.setId("id-99");
    when(repository.findById("id-99")).thenReturn(Optional.empty());
    assertThatThrownBy(() -> service.modifyById(entity))
        .isInstanceOf(java.util.NoSuchElementException.class)
        .hasMessageContaining("id-99");
    verify(repository, never()).updateById(entity);
  }

  // ---- Tests: schema + getJsonSchema + getButtonDeclarationsSchema --------

  @ButtonDeclarations({
    @org.simplepoint.core.annotation.ButtonDeclaration(
        key = "add",
        authority = "test:add",
        type = org.simplepoint.core.enums.ButtonType.PRIMARY)
  })
  static class AnnotatedEntity extends StubEntity {}

  @Test
  void schema_returnsSchemaAndEmptyButtons_forEntityWithoutButtonDeclarations() {
    setupSchemaGeneratorMocks(StubEntity.class, new com.fasterxml.jackson.databind.ObjectMapper());
    service.injectedContext = new AuthorizationContext();

    Map<String, Object> result = service.schema();

    assertThat(result).containsKeys("schema", "buttons");
    assertThat((java.util.Set<?>) result.get("buttons")).isEmpty();
  }

  @Test
  void schema_returnsButtons_whenAdministratorAndClassHasButtonDeclarations() {
    com.fasterxml.jackson.databind.ObjectMapper om =
        new com.fasterxml.jackson.databind.ObjectMapper();
    setupSchemaGeneratorMocks(AnnotatedEntity.class, om);
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setIsAdministrator(true);
    ctx.setResources(java.util.Collections.emptySet());
    service.injectedContext = ctx;

    Map<String, Object> result = service.schema();

    assertThat((java.util.Set<?>) result.get("buttons")).isNotEmpty();
  }

  @Test
  void getButtonDeclarationsSchema_returnsButton_whenPermissionMatches() {
    com.fasterxml.jackson.databind.ObjectMapper om =
        new com.fasterxml.jackson.databind.ObjectMapper();
    setupSchemaGeneratorMocks(AnnotatedEntity.class, om);
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setIsAdministrator(false);
    ctx.setResources(Set.of("test:add"));
    service.injectedContext = ctx;

    Set<Map<String, Object>> result =
        service.getButtonDeclarationsSchema((Class<StubEntity>) (Class<?>) AnnotatedEntity.class);

    assertThat(result).isNotEmpty();
    assertThat(result.iterator().next()).containsEntry("key", "add");
  }

  @Test
  void getButtonDeclarationsSchema_returnsEmpty_whenNoPermissionAndNotAdmin() {
    com.fasterxml.jackson.databind.ObjectMapper om =
        new com.fasterxml.jackson.databind.ObjectMapper();
    setupSchemaGeneratorMocks(AnnotatedEntity.class, om);
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setIsAdministrator(false);
    ctx.setResources(java.util.Collections.emptySet());
    service.injectedContext = ctx;

    Set<Map<String, Object>> result =
        service.getButtonDeclarationsSchema((Class<StubEntity>) (Class<?>) AnnotatedEntity.class);

    assertThat(result).isEmpty();
  }

  @Test
  void extractAnnotationAttributes_returnsAnnotationValues() {
    org.simplepoint.core.annotation.ButtonDeclaration decl =
        AnnotatedEntity.class.getAnnotation(
                org.simplepoint.core.annotation.ButtonDeclarations.class)
            .value()[0];

    Map<String, Object> attrs = service.extractAnnotationAttributes(decl);

    assertThat(attrs).containsEntry("key", "add");
    assertThat(attrs).containsEntry("authority", "test:add");
  }

  @Test
  void getAllFieldNames_returnsFieldsFromSchema() {
    com.fasterxml.jackson.databind.ObjectMapper om =
        new com.fasterxml.jackson.databind.ObjectMapper();
    setupSchemaGeneratorMocks(StubEntity.class, om);
    service.injectedContext = new AuthorizationContext();
    service.injectedContext.setDataScopeType("ALL");

    Set<String> names = service.getAllFieldNames(StubEntity.class);

    assertThat(names).contains("name");
  }

  @Test
  void getJsonSchema_throwsWhenDetailsProviderServiceIsNull() {
    TestServiceImpl svc = new TestServiceImpl(repository, null);
    assertThatThrownBy(() -> svc.getJsonSchema(StubEntity.class))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void getJsonSchema_throwsWhenJsonSchemaDetailsServiceIsNull() {
    when(detailsProviderService.getDialect(JsonSchemaDetailsService.class)).thenReturn(null);
    assertThatThrownBy(() -> service.getJsonSchema(StubEntity.class))
        .isInstanceOf(RuntimeException.class);
  }

  private void setupSchemaGeneratorMocks(
      Class<? extends StubEntity> domainClass, com.fasterxml.jackson.databind.ObjectMapper om) {
    var jss = mock(JsonSchemaDetailsService.class);
    var jsg = mock(org.simplepoint.api.security.generator.JsonSchemaGenerator.class);
    when(detailsProviderService.getDialect(JsonSchemaDetailsService.class)).thenReturn(jss);
    when(detailsProviderService.getDialect(
            org.simplepoint.api.security.generator.JsonSchemaGenerator.class))
        .thenReturn(jsg);
    when(repository.getDomainClass()).thenReturn((Class) domainClass);
    com.fasterxml.jackson.databind.node.ObjectNode schemaNode = om.createObjectNode();
    com.fasterxml.jackson.databind.node.ObjectNode propsNode = om.createObjectNode();
    // Two properties: one with x-order (covers null != null branch), one without (covers null
    // branch)
    propsNode.set("name", om.createObjectNode().put("x-order", 1));
    propsNode.set("code", om.createObjectNode());
    schemaNode.set("properties", propsNode);
    when(jsg.generateSchema(domainClass)).thenReturn(schemaNode);
  }

  @Test
  void modifyById_whenEntityFound_copiesRestrictedFields() {
    com.fasterxml.jackson.databind.ObjectMapper om =
        new com.fasterxml.jackson.databind.ObjectMapper();
    setupSchemaGeneratorMocks(StubEntity.class, om);
    service.injectedContext = new AuthorizationContext();
    service.injectedContext.setDataScopeType("ALL");

    StubEntity existing = new StubEntity();
    existing.setId("id-1");
    existing.setCreatedBy("original-author");

    StubEntity incoming = new StubEntity();
    incoming.setId("id-1");

    when(repository.findById("id-1")).thenReturn(Optional.of(existing));
    when(repository.updateById(incoming)).thenReturn(incoming);
    when(detailsProviderService.getDialects(
            org.simplepoint.api.base.audit.ModifyDataAuditingService.class))
        .thenReturn(Set.of());

    StubEntity result = service.modifyById(incoming);

    assertThat(result).isSameAs(incoming);
    verify(repository).updateById(incoming);
  }

  @Test
  void decimalValidationRejectsAllDataScopeUpdatesBeforeAuditOrRepositoryWrites() {
    var om = new com.fasterxml.jackson.databind.ObjectMapper();
    setupSchemaGeneratorMocks(StubEntity.class, om);
    var generator = detailsProviderService.getDialect(JsonSchemaGenerator.class);
    generator
        .generateSchema(StubEntity.class)
        .withObject("/properties")
        .putObject("amount")
        .put("type", "string");
    var before = new StubEntity();
    before.setId("exact-price");
    before.setAmount(new java.math.BigDecimal("99999999999999999.99"));
    var incoming = new StubEntity();
    incoming.setId(before.getId());
    incoming.setAmount(new java.math.BigDecimal("0.001"));
    when(repository.findById(before.getId())).thenReturn(Optional.of(before));
    var audit = mock(ModifyDataAuditingService.class);
    when(detailsProviderService.getDialects(ModifyDataAuditingService.class))
        .thenReturn(Set.of(audit));
    assertThatThrownBy(() -> service.modifyById(incoming))
        .isInstanceOf(org.simplepoint.core.base.InvalidDecimalValueException.class);
    assertThat(before.getAmount()).isEqualByComparingTo("99999999999999999.99");
    verify(repository, never()).updateById(any());
    verify(audit, never()).modify(any(), any(), any());
    assertThatThrownBy(() -> service.create(incoming))
        .isInstanceOf(org.simplepoint.core.base.InvalidDecimalValueException.class);
    assertThatThrownBy(() -> service.create(List.of(incoming)))
        .isInstanceOf(org.simplepoint.core.base.InvalidDecimalValueException.class);
    verify(repository, never()).save(any());
    verify(repository, never()).saveAll(any());
  }

  @Test
  void removeByIds_whenDataNotEmpty_callsAuditService() {
    StubEntity entity = new StubEntity();
    entity.setId("del-1");
    when(repository.findAllByIds(any())).thenReturn(List.of(entity));
    org.simplepoint.api.base.audit.ModifyDataAuditingService auditor =
        mock(org.simplepoint.api.base.audit.ModifyDataAuditingService.class);
    when(detailsProviderService.getDialects(
            org.simplepoint.api.base.audit.ModifyDataAuditingService.class))
        .thenReturn(Set.of(auditor));

    service.removeByIds(List.of("del-1"));

    verify(repository).deleteByIds(List.of("del-1"));
    verify(auditor).delete(any(), any());
  }

  @Test
  void findById_selfScope_filtersOtherOwner() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("user-1");
    ctx.setDataScopeType("SELF");
    service.injectedContext = ctx;

    StubEntity entity = new StubEntity();
    entity.setId("id-1");
    entity.setCreatedBy("user-2");
    when(repository.findById("id-1")).thenReturn(Optional.of(entity));

    assertThat(service.findById("id-1")).isEmpty();
  }

  @Test
  void findById_filtersSoftDeletedRows() {
    StubEntity entity = new StubEntity();
    entity.setId("deleted-1");
    entity.setDeletedAt(Instant.now());
    when(repository.findById("deleted-1")).thenReturn(Optional.of(entity));

    assertThat(service.findById("deleted-1")).isEmpty();
  }

  @Test
  void findById_deptScope_allowsConfiguredDept() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setDataScopeType("DEPT");
    ctx.setDeptIds(Set.of("dept-1"));
    service.injectedContext = ctx;

    StubEntity entity = new StubEntity();
    entity.setId("id-1");
    entity.setCreateOrgDeptId("dept-1");
    when(repository.findById("id-1")).thenReturn(Optional.of(entity));

    assertThat(service.findById("id-1")).contains(entity);
  }

  @Test
  void removeById_throwsWhenEntityOutsideDataScope() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("user-1");
    ctx.setDataScopeType("SELF");
    service.injectedContext = ctx;

    StubEntity entity = new StubEntity();
    entity.setId("id-1");
    entity.setCreatedBy("user-2");
    when(repository.findById("id-1")).thenReturn(Optional.of(entity));

    assertThatThrownBy(() -> service.removeById("id-1")).isInstanceOf(AccessDeniedException.class);
    verify(repository, never()).deleteById("id-1");
  }

  @Test
  void modifyById_whenDataScopeActiveAndEntityMissing_doesNotUpdate() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("user-1");
    ctx.setDataScopeType("SELF");
    service.injectedContext = ctx;

    StubEntity entity = new StubEntity();
    entity.setId("id-99");
    when(repository.findById("id-99")).thenReturn(Optional.empty());

    assertThatThrownBy(() -> service.modifyById(entity))
        .isInstanceOf(java.util.NoSuchElementException.class);
    verify(repository, never()).updateById(entity);
  }

  @Test
  void create_clearsNonEditableFields() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setDataScopeType("ALL");
    ctx.setFieldPermissions(Map.of("StubEntity#createdBy", "VISIBLE"));
    service.injectedContext = ctx;

    StubEntity entity = new StubEntity();
    entity.setCreatedBy("client-user");
    when(repository.save(entity)).thenReturn(entity);
    when(detailsProviderService.getDialects(ModifyDataAuditingService.class)).thenReturn(Set.of());

    service.create(entity);

    assertThat(entity.getCreatedBy()).isNull();
  }

  @Test
  void create_clearsFieldsProtectedByTheActivePagePolicy() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setDataScopeType("ALL");
    ctx.setResourceFieldPermissions(Map.of("test.page", Map.of("StubEntity#createdBy", "VISIBLE")));
    service.injectedContext = ctx;
    StubEntity entity = new StubEntity();
    entity.setCreatedBy("client-user");
    when(repository.save(entity)).thenReturn(entity);
    when(detailsProviderService.getDialects(ModifyDataAuditingService.class)).thenReturn(Set.of());
    ResourcePolicyContext.set("test.page");
    try {
      service.create(entity);
      assertThat(entity.getCreatedBy()).isNull();
    } finally {
      ResourcePolicyContext.clear();
    }
  }

  @Test
  void explicitPageScopeOverridesInheritedAspectMappingAndAdministratorShortcut() {
    when(repository.getDomainClass()).thenReturn(StubEntity.class);
    TestServiceImpl mapped =
        new TestServiceImpl(repository, detailsProviderService) {
          @Override
          protected String dataScopeDeptField() {
            return "orgId";
          }

          @Override
          protected boolean isDataScopeApplicable() {
            return false;
          }
        };
    mapped.injectedContext = new AuthorizationContext();
    mapped.injectedContext.setUserId("reader");
    mapped.injectedContext.setIsAdministrator(true);
    mapped.injectedContext.setResourceDataScopes(
        Map.of(
            "test.page",
            new org.simplepoint.core.ResourceDataScope("CUSTOM", Set.of("org-a"), false)));
    var previous =
        new org.simplepoint.core.datascopeannotation.DataScopeCondition(
            "ALL", "createOrgDeptId", "createdBy", "reader", Set.of());
    ResourcePolicyContext.set("test.page");
    org.simplepoint.core.datascopeannotation.DataScopeContext.set(previous);
    when(repository.limit(any(), any()))
        .thenAnswer(
            call -> {
              var active = org.simplepoint.core.datascopeannotation.DataScopeContext.get();
              assertThat(active.getScopeType()).isEqualTo("CUSTOM");
              assertThat(active.getDeptField()).isEqualTo("orgId");
              assertThat(active.getDeptIds()).containsExactly("org-a");
              return Page.empty();
            });
    try {
      mapped.limit(Map.of(), PageRequest.of(0, 10));
      assertThat(org.simplepoint.core.datascopeannotation.DataScopeContext.get())
          .isSameAs(previous);
    } finally {
      ResourcePolicyContext.clear();
      org.simplepoint.core.datascopeannotation.DataScopeContext.clear();
    }
  }

  @Test
  void pageRestrictionCannotBeBypassedByInheritedAllScopeDuringBulkDeletion() {
    service.injectedContext = new AuthorizationContext();
    service.injectedContext.setUserId("reader");
    service.injectedContext.setResourceDataScopes(
        Map.of("test.page", new org.simplepoint.core.ResourceDataScope("SELF", Set.of(), false)));
    var other = new StubEntity();
    other.setId("other");
    other.setCreatedBy("someone-else");
    when(repository.findAllByIds(List.of("other"))).thenReturn(List.of(other));
    ResourcePolicyContext.set("test.page");
    org.simplepoint.core.datascopeannotation.DataScopeContext.set(
        new org.simplepoint.core.datascopeannotation.DataScopeCondition(
            "ALL", "createOrgDeptId", "createdBy", "reader", Set.of()));
    try {
      assertThatThrownBy(() -> service.removeByIds(List.of("other")))
          .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
      assertThatThrownBy(service::removeAll)
          .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
      verify(repository, never()).deleteAll();
      verify(repository, never()).deleteByIds(any());
    } finally {
      ResourcePolicyContext.clear();
      org.simplepoint.core.datascopeannotation.DataScopeContext.clear();
    }
  }

  @Test
  void getAuthorizationContext_defaultImpl_returnsFromContextHolder() {
    // Use the real base implementation (no override)
    BaseServiceImpl<BaseRepository<StubEntity, String>, StubEntity, String> realService =
        new BaseServiceImpl<>(repository, detailsProviderService) {};
    // No request context → should return null (not throw)
    org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
    AuthorizationContext ctx = realService.getAuthorizationContext();
    assertThat(ctx).isNull();
  }
}
