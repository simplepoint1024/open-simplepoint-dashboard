package org.simplepoint.plugin.content.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.AuthorizationScopeType;
import org.simplepoint.plugin.ai.knowledge.api.service.AiKnowledgeSyncPort;
import org.simplepoint.plugin.ai.knowledge.api.vo.AiKnowledgeSyncModels.UpsertDocumentResult;
import org.simplepoint.plugin.content.api.entity.ContentPolicyEntity;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyReviseCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicySaveCommand;
import org.simplepoint.plugin.content.api.model.ContentModels.PolicyView;
import org.simplepoint.plugin.content.repository.ContentPolicyRepository;
import org.simplepoint.plugin.content.repository.ContentPolicyRevisionRepository;
import org.simplepoint.plugin.content.repository.ContentReceiptRepository;
import org.simplepoint.plugin.notification.api.service.NotificationDeliveryService;
import org.simplepoint.plugin.rbac.tenant.api.service.ContactsDirectory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

class ContentDomainServicesTest {

  private ContentPolicyRepository policyRepository;
  private ContentPolicyRevisionRepository revisionRepository;
  private ContentReceiptRepository receiptRepository;
  private AiKnowledgeSyncPort knowledgeSyncPort;
  private ContentPolicyServiceImpl policyService;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    AuthorizationContext ctx = new AuthorizationContext();
    ctx.setUserId("user-admin");
    ctx.setIsAdministrator(true);
    ctx.setScopeType(AuthorizationScopeType.TENANT);
    ctx.setAttributes(java.util.Map.of("X-Tenant-Id", "tenant-1", "X-User-Name", "测试管理员"));
    ctx.setResources(
        Set.of(
            "content.policies.view",
            "content.policies.create",
            "content.policies.edit",
            "content.policies.publish",
            "content.policies.manage"));
    org.simplepoint.core.RequestContextHolder.setContext(
        org.simplepoint.core.RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, ctx);

    policyRepository = mock(ContentPolicyRepository.class);
    revisionRepository = mock(ContentPolicyRevisionRepository.class);
    receiptRepository = mock(ContentReceiptRepository.class);
    knowledgeSyncPort = mock(AiKnowledgeSyncPort.class);
    NotificationDeliveryService notificationDelivery = mock(NotificationDeliveryService.class);
    ContactsDirectory contactsDirectory = mock(ContactsDirectory.class);
    ObjectProvider<AiKnowledgeSyncPort> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(knowledgeSyncPort);
    PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
    when(txManager.getTransaction(any())).thenAnswer(inv -> new SimpleTransactionStatus());

    when(policyRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(revisionRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
    when(receiptRepository.findByContentTypeAndContentIdAndUserId(any(), any(), any()))
        .thenReturn(Optional.empty());
    when(contactsDirectory.findActiveMember(any(), any())).thenReturn(Optional.empty());
    when(contactsDirectory.listActiveMembers(any())).thenReturn(List.of());

    policyService =
        new ContentPolicyServiceImpl(
            policyRepository,
            revisionRepository,
            receiptRepository,
            new ContentActorAccess(contactsDirectory),
            notificationDelivery,
            provider,
            txManager);
  }

  @AfterEach
  void tearDown() {
    org.simplepoint.core.RequestContextHolder.clearContext(
        org.simplepoint.core.RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
  }

  @Test
  void policyCreatePublishAndReviseSyncsToAiKnowledgeBase() {
    PolicyView created =
        policyService.create(
            new PolicySaveCommand(
                "SP-FIN-2026-001",
                "差旅与费用报销管理办法",
                null,
                "FINANCE",
                null,
                "财务部",
                "规范员工出差与报销标准",
                "# 差旅标准\n一线城市住宿上限 600 元/晚。",
                "初版发布",
                "v1.0",
                LocalDate.of(2026, 1, 1),
                null,
                true,
                "ALL",
                List.of(),
                List.of(),
                null,
                true));
    assertEquals("DRAFT", created.status());
    assertEquals("v1.0", created.versionLabel());

    ContentPolicyEntity stored = new ContentPolicyEntity();
    stored.setId(created.id());
    stored.setScopeType("TENANT");
    stored.setTenantId("tenant-1");
    stored.setPolicySeriesId(created.policySeriesId());
    stored.setDocumentNumber(created.documentNumber());
    stored.setTitle(created.title());
    stored.setCategory(created.category());
    stored.setContentMarkdown(created.contentMarkdown());
    stored.setVersionNumber(1);
    stored.setVersionLabel("v1.0");
    stored.setStatus("DRAFT");
    stored.setAiKnowledgeSyncEnabled(true);
    stored.setCreatedAt(created.createdAt());
    stored.setUpdatedAt(created.updatedAt());

    when(policyRepository.findByIdAndDeletedAtIsNull(created.id())).thenReturn(Optional.of(stored));
    when(policyRepository.findByPolicySeriesIdAndDeletedAtIsNullOrderByVersionNumberDesc(
            created.policySeriesId()))
        .thenReturn(List.of(stored));
    when(knowledgeSyncPort.upsertExternalDocument(any()))
        .thenReturn(new UpsertDocumentResult("kb-1", "doc-1", "READY"));

    PolicyView published = policyService.publish(created.id());
    assertEquals("EFFECTIVE", published.status());
    assertEquals("SYNCED", published.aiKnowledgeSyncStatus());
    assertEquals("kb-1", published.aiKnowledgeBaseId());
    verify(knowledgeSyncPort).upsertExternalDocument(any());

    PolicyView revised =
        policyService.revise(
            created.id(),
            new PolicyReviseCommand(
                "v2.0",
                null,
                null,
                "# 差旅标准\n一线城市住宿上限提升至 700 元/晚。",
                "上调一线城市住宿标准",
                LocalDate.of(2026, 6, 1),
                null));
    assertEquals(2, revised.versionNumber());
    assertEquals("v2.0", revised.versionLabel());
    assertEquals(created.id(), revised.supersedesPolicyId());
    assertNotNull(revised.id());
    assertTrue(!revised.id().equals(created.id()));
  }
}
