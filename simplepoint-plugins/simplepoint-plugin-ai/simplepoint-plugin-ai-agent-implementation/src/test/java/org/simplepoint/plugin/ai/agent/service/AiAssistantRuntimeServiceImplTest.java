package org.simplepoint.plugin.ai.agent.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.simplepoint.plugin.ai.agent.api.AiAgentErrorCode;
import org.simplepoint.plugin.ai.agent.api.AiAgentException;
import org.simplepoint.plugin.ai.agent.api.entity.AiConversationEntity;
import org.simplepoint.plugin.ai.agent.api.entity.AiConversationMessageEntity;
import org.simplepoint.plugin.ai.agent.api.entity.AiPendingToolActionEntity;
import org.simplepoint.plugin.ai.agent.api.entity.AiUserMemoryEntity;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentModelOption;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AssistantChatCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ChatAttachment;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.PendingActionDecisionCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.UserMemorySaveCommand;
import org.simplepoint.plugin.ai.agent.api.service.AiAgentService;
import org.simplepoint.plugin.ai.agent.api.service.AiSkillService;
import org.simplepoint.plugin.ai.agent.api.service.AiToolRegistryService;
import org.simplepoint.plugin.ai.agent.repository.AiConversationMessageRepository;
import org.simplepoint.plugin.ai.agent.repository.AiConversationRepository;
import org.simplepoint.plugin.ai.agent.repository.AiPendingToolActionRepository;
import org.simplepoint.plugin.ai.agent.repository.AiUserMemoryRepository;
import org.simplepoint.plugin.ai.core.api.service.AiGenerationService;
import org.simplepoint.plugin.ai.core.api.service.AiVisionPort;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ContentBlock;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ContentType;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.EventType;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationEvent;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationRequest;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationResult;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.Message;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.TokenUsage;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationResult;
import org.simplepoint.plugin.ai.knowledge.service.support.KnowledgeDocumentExtractor;
import org.simplepoint.plugin.storage.api.model.ObjectStorageSourceContent;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

/** Tests for {@link AiAssistantRuntimeServiceImpl} covering chat, attachments, ReAct, HITL, and memory. */
class AiAssistantRuntimeServiceImplTest {

  private AiAgentService agentService;
  private AiSkillService skillService;
  private AiToolRegistryService toolService;
  private AiGenerationService generationService;
  private AiConversationRepository conversationRepository;
  private AiConversationMessageRepository messageRepository;
  private AiPendingToolActionRepository pendingActionRepository;
  private AiUserMemoryRepository memoryRepository;
  private AiAgentActorSupport actorSupport;
  private ObjectStorageSourceService storageService;
  private AiVisionPort visionPort;
  private KnowledgeDocumentExtractor documentExtractor;
  private AiAssistantRuntimeServiceImpl runtime;

  private final List<AiConversationMessageEntity> storedMessages = new ArrayList<>();
  private AiConversationEntity storedConversation;
  private AiPendingToolActionEntity storedPendingAction;

  @BeforeEach
  void setUp() {
    agentService = mock(AiAgentService.class);
    skillService = mock(AiSkillService.class);
    toolService = mock(AiToolRegistryService.class);
    generationService = mock(AiGenerationService.class);
    conversationRepository = mock(AiConversationRepository.class);
    messageRepository = mock(AiConversationMessageRepository.class);
    pendingActionRepository = mock(AiPendingToolActionRepository.class);
    memoryRepository = mock(AiUserMemoryRepository.class);
    actorSupport = mock(AiAgentActorSupport.class);
    storageService = mock(ObjectStorageSourceService.class);
    visionPort = mock(AiVisionPort.class);
    documentExtractor = mock(KnowledgeDocumentExtractor.class);

    storedMessages.clear();
    storedConversation = null;
    storedPendingAction = null;

    AiAgentActorSupport.Actor actor =
        new AiAgentActorSupport.Actor(
            "user-1", "Alice", "TENANT", "tenant-a", "ctx-1", false, Set.of("ai.assistant.view"));
    when(actorSupport.requireActor()).thenReturn(actor);
    when(skillService.listAvailable()).thenReturn(List.of());
    when(memoryRepository.findByTenantIdAndUserIdOrderByUpdatedAtDesc("tenant-a", "user-1"))
        .thenReturn(List.of());

    when(conversationRepository.save(any()))
        .thenAnswer(
            inv -> {
              storedConversation = inv.getArgument(0);
              return storedConversation;
            });
    when(conversationRepository.findByIdAndDeletedAtIsNull(any()))
        .thenAnswer(
            inv ->
                storedConversation != null && storedConversation.getId().equals(inv.getArgument(0))
                    ? Optional.of(storedConversation)
                    : Optional.empty());
    when(messageRepository.save(any()))
        .thenAnswer(
            inv -> {
              AiConversationMessageEntity m = inv.getArgument(0);
              storedMessages.add(m);
              return m;
            });
    when(messageRepository.findByConversationIdOrderByCreatedAtAsc(any()))
        .thenAnswer(inv -> List.copyOf(storedMessages));
    when(pendingActionRepository.save(any()))
        .thenAnswer(
            inv -> {
              storedPendingAction = inv.getArgument(0);
              return storedPendingAction;
            });
    when(pendingActionRepository.findByIdAndUserId(any(), eq("user-1")))
        .thenAnswer(
            inv ->
                storedPendingAction != null && storedPendingAction.getId().equals(inv.getArgument(0))
                    ? Optional.of(storedPendingAction)
                    : Optional.empty());
    when(pendingActionRepository.findByConversationIdOrderByCreatedAtDesc(any()))
        .thenAnswer(
            inv -> storedPendingAction == null ? List.of() : List.of(storedPendingAction));

    PlatformTransactionManager txManager = new NoOpTransactionManager();
    runtime =
        new AiAssistantRuntimeServiceImpl(
            agentService,
            skillService,
            toolService,
            generationService,
            conversationRepository,
            messageRepository,
            pendingActionRepository,
            memoryRepository,
            actorSupport,
            txManager,
            providerOf(storageService),
            providerOf(visionPort),
            providerOf(documentExtractor));
  }

  @Test
  void handlesMultimodalImageAndDocumentAttachmentsWithoutStoringBase64InDb() {
    AgentModelOption multimodal =
        new AgentModelOption("m-mm", "gpt-4o", "GPT-4o", "MULTIMODAL", "SYSTEM");
    when(agentService.detail("global-copilot")).thenReturn(sampleAgent(List.of(multimodal), List.of()));
    when(toolService.listAllAuthorized()).thenReturn(List.of());

    String imgB64 = Base64.getEncoder().encodeToString("fake-png-bytes".getBytes(StandardCharsets.UTF_8));
    String docText = "差旅住宿标准：一线城市每日最高 600 元。";
    String docB64 = Base64.getEncoder().encodeToString(docText.getBytes(StandardCharsets.UTF_8));

    when(storageService.downloadSource("obj-pdf-1", "tenant-a", "ai", 5L * 1024 * 1024))
        .thenReturn(
            new ObjectStorageSourceContent(
                "pdf-binary".getBytes(StandardCharsets.UTF_8),
                "policy.pdf",
                "application/pdf",
                10L));
    when(documentExtractor.extract(eq("policy.pdf"), eq("application/pdf"), any()))
        .thenReturn(
            new KnowledgeDocumentExtractor.ExtractedDocument(
                "policy.pdf", "application/pdf", 10L, "PDF条款：报销需附发票"));

    ArgumentCaptor<GenerationRequest> reqCaptor = ArgumentCaptor.forClass(GenerationRequest.class);
    when(generationService.prepareStream(reqCaptor.capture()))
        .thenReturn(simpleTextStream("m-mm", "gpt-4o", "已收到图片与两份文档附件。"));

    AssistantChatCommand cmd =
        new AssistantChatCommand(
            null,
            "global-copilot",
            "m-mm",
            "MEDIUM",
            "请总结附件内容",
            null,
            null,
            List.of(
                new ChatAttachment(null, "receipt.png", "image/png", 14L, "IMAGE", imgB64),
                new ChatAttachment(null, "notes.md", "text/markdown", 60L, "DOCUMENT", docB64),
                new ChatAttachment("obj-pdf-1", "policy.pdf", "application/pdf", 10L, "DOCUMENT", null)));

    var result = runtime.chat(cmd);
    assertEquals("已收到图片与两份文档附件。", result.assistantMessage().content());

    // Verify user message persisted metadata ONLY, never base64Data!
    AiConversationMessageEntity userMsg = storedMessages.getFirst();
    assertEquals("USER", userMsg.getRole());
    assertNotNull(userMsg.getAttachmentsJson());
    assertTrue(userMsg.getAttachmentsJson().contains("receipt.png"));
    assertTrue(userMsg.getAttachmentsJson().contains("notes.md"));
    assertTrue(userMsg.getAttachmentsJson().contains("policy.pdf"));
    assertFalse(userMsg.getAttachmentsJson().contains(imgB64));
    assertFalse(userMsg.getAttachmentsJson().contains(docB64));

    // Verify LLM received IMAGE_URL block + structured [附件文档: ...] prefix!
    Message llmUserMsg = reqCaptor.getValue().messages().getLast();
    assertTrue(
        llmUserMsg.content().stream()
            .anyMatch(
                b ->
                    b.type() == ContentType.IMAGE_URL
                        && b.url().startsWith("data:image/png;base64,")));
    String sentText =
        llmUserMsg.content().stream()
            .filter(b -> b.type() == ContentType.TEXT)
            .findFirst()
            .orElseThrow()
            .text();
    assertTrue(sentText.contains("[附件文档: notes.md]"));
    assertTrue(sentText.contains("一线城市每日最高 600 元"));
    assertTrue(sentText.contains("[附件文档: policy.pdf]"));
    assertTrue(sentText.contains("报销需附发票"));

    // Reject > 5 attachments.
    List<ChatAttachment> sixAttachments =
        List.of(
            new ChatAttachment(null, "a1.txt", "text/plain", 1L, "DOCUMENT", docB64),
            new ChatAttachment(null, "a2.txt", "text/plain", 1L, "DOCUMENT", docB64),
            new ChatAttachment(null, "a3.txt", "text/plain", 1L, "DOCUMENT", docB64),
            new ChatAttachment(null, "a4.txt", "text/plain", 1L, "DOCUMENT", docB64),
            new ChatAttachment(null, "a5.txt", "text/plain", 1L, "DOCUMENT", docB64),
            new ChatAttachment(null, "a6.txt", "text/plain", 1L, "DOCUMENT", docB64));
    AiAgentException tooMany =
        assertThrows(
            AiAgentException.class,
            () ->
                runtime.chat(
                    new AssistantChatCommand(
                        null, "global-copilot", "m-mm", null, "hi", null, null, sixAttachments)));
    assertEquals(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST.name(), tooMany.code());
  }

  @Test
  void extractsImageDescriptionViaVisionPortWhenSelectedModelIsTextOnlyLlm() {
    AgentModelOption textModel =
        new AgentModelOption("m-llm", "deepseek-chat", "DeepSeek", "LLM", "SYSTEM");
    when(agentService.detail("global-copilot")).thenReturn(sampleAgent(List.of(textModel), List.of()));
    when(toolService.listAllAuthorized()).thenReturn(List.of());

    when(visionPort.generateVision(any()))
        .thenReturn(
            new VisionGenerationResult(
                "vis-1", "m-vis", "qwen-vl", "发票金额：888.00元", "stop", 50, 20, 70, 120L, Instant.now()));

    ArgumentCaptor<GenerationRequest> reqCaptor = ArgumentCaptor.forClass(GenerationRequest.class);
    when(generationService.prepareStream(reqCaptor.capture()))
        .thenReturn(simpleTextStream("m-llm", "deepseek-chat", "报销金额为 888 元。"));

    String imgB64 = Base64.getEncoder().encodeToString("img-bytes".getBytes(StandardCharsets.UTF_8));
    var result =
        runtime.chat(
            new AssistantChatCommand(
                null,
                "global-copilot",
                "m-llm",
                "LOW",
                "识别发票金额",
                null,
                null,
                List.of(new ChatAttachment(null, "inv.png", "image/png", 9L, "IMAGE", imgB64))));

    assertEquals("报销金额为 888 元。", result.assistantMessage().content());
    String sentText = reqCaptor.getValue().messages().getLast().content().getFirst().text();
    assertTrue(sentText.contains("[附件图片: inv.png]"));
    assertTrue(sentText.contains("发票金额：888.00元"));
  }

  @Test
  void executesReActToolLoopWithCitationsAndPausesAndResumesHitlAction() {
    AgentModelOption model = new AgentModelOption("m-1", "gpt-4o", "GPT-4o", "MULTIMODAL", "SYSTEM");
    ToolView readTool =
        toolView("content_search_policies", "检索制度", "READ", "AUTO");
    ToolView writeTool =
        toolView("workflow_start_process", "发起审批", "WRITE", "HITL_CONFIRM");
    when(agentService.detail("global-copilot"))
        .thenReturn(
            sampleAgent(
                List.of(model), List.of("content_search_policies", "workflow_start_process")));
    when(toolService.listAllAuthorized()).thenReturn(List.of(readTool, writeTool));
    when(toolService.executeTool(eq("content_search_policies"), any()))
        .thenReturn(
            Map.of(
                "count",
                1,
                "policies",
                List.of(
                    Map.of(
                        "documentNumber", "POL-01",
                        "title", "差旅管理办法",
                        "versionLabel", "v2.0",
                        "summary", "需主管审批"))));

    // Step 1 calls readTool (AUTO), Step 2 calls writeTool (HITL_CONFIRM -> pauses!).
    AtomicInteger stepCounter = new AtomicInteger();
    when(generationService.prepareStream(any()))
        .thenAnswer(
            inv -> {
              int step = stepCounter.incrementAndGet();
              if (step == 1) {
                return toolCallStream("call-1", "content_search_policies", "{\"keyword\":\"差旅\"}");
              }
              return toolCallStream(
                  "call-2", "workflow_start_process", "{\"definitionKey\":\"travel\"}");
            });

    var paused =
        runtime.chat(
            new AssistantChatCommand(null, "global-copilot", "m-1", "HIGH", "帮我发起差旅审批", null, null));
    assertNotNull(paused.assistantMessage().pendingAction());
    assertEquals("PENDING", paused.assistantMessage().pendingAction().status());
    assertEquals("workflow_start_process", paused.assistantMessage().pendingAction().toolCode());
    assertEquals(1, paused.assistantMessage().citations().size());
    assertEquals(2, paused.assistantMessage().toolTraces().size());

    // Approve pending HITL action with modified arguments!
    when(toolService.executeTool(
            eq("workflow_start_process"),
            eq(Map.of("definitionKey", "travel", "title", "上海出差"))))
        .thenReturn(Map.of("processInstanceId", "pi-888", "status", "RUNNING"));

    var approved =
        runtime.decidePendingAction(
            paused.assistantMessage().pendingAction().id(),
            new PendingActionDecisionCommand(
                "APPROVE", "{\"definitionKey\":\"travel\",\"title\":\"上海出差\"}"));
    assertEquals("EXECUTED", approved.assistantMessage().pendingAction().status());
    assertTrue(approved.assistantMessage().content().contains("pi-888"));

    // Test REJECT flow on a fresh pending action.
    storedPendingAction.setStatus("PENDING");
    var rejected =
        runtime.decidePendingAction(
            storedPendingAction.getId(), new PendingActionDecisionCommand("REJECT", null));
    assertEquals("REJECTED", rejected.assistantMessage().pendingAction().status());
    assertTrue(rejected.assistantMessage().content().contains("已取消执行"));
  }

  @Test
  void managesUserMemoriesAndConversationLifecycle() {
    when(memoryRepository.findByTenantIdAndUserIdAndMemoryKey("tenant-a", "user-1", "currency"))
        .thenReturn(Optional.empty());
    when(memoryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

    var savedMem = runtime.saveMemory(new UserMemorySaveCommand(null, "currency", "偏好使用 CNY 汇总"));
    assertEquals("currency", savedMem.memoryKey());
    assertEquals("偏好使用 CNY 汇总", savedMem.memoryValue());

    AiUserMemoryEntity memEntity = new AiUserMemoryEntity();
    memEntity.setId("mem-1");
    memEntity.setTenantId("tenant-a");
    memEntity.setUserId("user-1");
    memEntity.setMemoryKey("currency");
    memEntity.setMemoryValue("偏好使用 CNY 汇总");
    memEntity.setUpdatedAt(Instant.now());
    when(memoryRepository.findByTenantIdAndUserIdOrderByUpdatedAtDesc("tenant-a", "user-1"))
        .thenReturn(List.of(memEntity));
    when(memoryRepository.findByIdAndUserId("mem-1", "user-1")).thenReturn(Optional.of(memEntity));

    assertEquals(1, runtime.listMemories().size());
    runtime.deleteMemory("mem-1");
    verify(memoryRepository).delete(memEntity);

    // Conversation detail + delete.
    AiConversationEntity conv = new AiConversationEntity();
    conv.setId("conv-1");
    conv.setScopeType("TENANT");
    conv.setTenantId("tenant-a");
    conv.setUserId("user-1");
    conv.setAgentId("agent-1");
    conv.setAgentCode("global-copilot");
    conv.setAgentName("Global");
    conv.setTitle("Test");
    conv.setLastMessageAt(Instant.now());
    conv.setCreatedAt(Instant.now());
    conv.setUpdatedAt(Instant.now());
    storedConversation = conv;

    var detail = runtime.conversationDetail("conv-1", false);
    assertEquals("conv-1", detail.conversation().id());

    runtime.deleteConversation("conv-1");
    assertNotNull(storedConversation.getDeletedAt());
  }

  private static AgentView sampleAgent(
      final List<AgentModelOption> models, final List<String> toolCodes) {
    Instant now = Instant.now();
    return new AgentView(
        "agent-1",
        "SYSTEM",
        null,
        "global-copilot",
        "Global Copilot",
        "RobotOutlined",
        "desc",
        "GENERAL",
        "You are helpful.",
        models.getFirst().id(),
        models.getFirst().displayName(),
        List.of(),
        models,
        true,
        "MEDIUM",
        List.of("NONE", "LOW", "MEDIUM", "HIGH"),
        true,
        0.2,
        1024,
        5,
        List.of(),
        toolCodes,
        List.of(),
        List.of(),
        true,
        true,
        true,
        true,
        "hi",
        List.of(),
        "PUBLISHED",
        true,
        true,
        "Platform",
        now,
        now);
  }

  private static ToolView toolView(
      final String code, final String name, final String risk, final String policy) {
    return new ToolView(
        "builtin:" + code,
        "SYSTEM",
        null,
        code,
        name,
        name,
        "PLATFORM_BUILTIN",
        "GENERAL",
        risk,
        policy,
        "{\"type\":\"object\",\"properties\":{}}",
        null,
        null,
        30,
        true,
        true,
        Instant.now());
  }

  private static AiGenerationService.GenerationStream simpleTextStream(
      final String modelDefId, final String modelId, final String text) {
    return new AiGenerationService.GenerationStream() {
      @Override
      public void consume(final Consumer<GenerationEvent> consumer) {
        GenerationResult result =
            new GenerationResult(
                "inv-1",
                modelDefId,
                modelId,
                "req-1",
                List.of(new ContentBlock(ContentType.TEXT, text, null, null, null, null, null)),
                "stop",
                new TokenUsage(20, 10, 30, 0),
                40L,
                Instant.now());
        consumer.accept(
            new GenerationEvent(
                "inv-1", 1, EventType.REASONING_DELTA, "思考中", null, null, null, null, null, null, null));
        consumer.accept(
            new GenerationEvent(
                "inv-1", 2, EventType.TEXT_DELTA, text, null, null, null, null, null, null, null));
        consumer.accept(
            new GenerationEvent(
                "inv-1", 3, EventType.COMPLETED, null, null, null, null, result.usage(), result, null, null));
      }

      @Override
      public void cancel() {}
    };
  }

  private static AiGenerationService.GenerationStream toolCallStream(
      final String callId, final String toolName, final String argsJson) {
    return new AiGenerationService.GenerationStream() {
      @Override
      public void consume(final Consumer<GenerationEvent> consumer) {
        GenerationResult result =
            new GenerationResult(
                "inv-tc",
                "m-1",
                "gpt-4o",
                "req-tc",
                List.of(
                    new ContentBlock(
                        ContentType.TOOL_CALL, null, null, null, callId, toolName, argsJson)),
                "tool_calls",
                new TokenUsage(15, 8, 23, 0),
                30L,
                Instant.now());
        consumer.accept(
            new GenerationEvent(
                "inv-tc", 1, EventType.COMPLETED, null, null, null, null, result.usage(), result, null, null));
      }

      @Override
      public void cancel() {}
    };
  }

  private static <T> ObjectProvider<T> providerOf(final T instance) {
    @SuppressWarnings("unchecked")
    ObjectProvider<T> provider = mock(ObjectProvider.class);
    when(provider.getIfAvailable()).thenReturn(instance);
    return provider;
  }

  private static final class NoOpTransactionManager implements PlatformTransactionManager {
    @Override
    public TransactionStatus getTransaction(final TransactionDefinition definition) {
      return new SimpleTransactionStatus();
    }

    @Override
    public void commit(final TransactionStatus status) {}

    @Override
    public void rollback(final TransactionStatus status) {}
  }
}
