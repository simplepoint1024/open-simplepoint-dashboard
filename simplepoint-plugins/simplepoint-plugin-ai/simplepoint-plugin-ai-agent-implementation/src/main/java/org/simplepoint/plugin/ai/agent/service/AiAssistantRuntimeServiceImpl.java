package org.simplepoint.plugin.ai.agent.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.criteria.Predicate;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.jspecify.annotations.Nullable;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.plugin.ai.agent.api.AiAgentErrorCode;
import org.simplepoint.plugin.ai.agent.api.AiAgentException;
import org.simplepoint.plugin.ai.agent.api.entity.AiConversationEntity;
import org.simplepoint.plugin.ai.agent.api.entity.AiConversationMessageEntity;
import org.simplepoint.plugin.ai.agent.api.entity.AiPendingToolActionEntity;
import org.simplepoint.plugin.ai.agent.api.entity.AiUserMemoryEntity;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentModelOption;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AiPageView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AssistantChatCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AssistantStreamEvent;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AssistantTurnResult;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ChatAttachment;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.CitationItem;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ClientActionItem;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ConversationDetailView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ConversationMessageView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ConversationSummaryView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.MessageAttachmentMeta;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.PageContextPayload;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.PendingActionDecisionCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.PendingToolActionView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolTraceItem;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.UserMemorySaveCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.UserMemoryView;
import org.simplepoint.plugin.ai.agent.api.service.AiAgentService;
import org.simplepoint.plugin.ai.agent.api.service.AiAssistantRuntimeService;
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
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationRequest;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.GenerationResult;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.Message;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.MessageRole;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ThinkingEffort;
import org.simplepoint.plugin.ai.core.api.vo.AiGenerationModels.ToolDefinition;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationCommand;
import org.simplepoint.plugin.ai.core.api.vo.VisionGenerationResult;
import org.simplepoint.plugin.ai.knowledge.service.support.KnowledgeDocumentExtractor;
import org.simplepoint.plugin.storage.api.model.ObjectStorageSourceContent;
import org.simplepoint.plugin.storage.api.service.ObjectStorageSourceService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Multi-step ReAct AI Agent execution engine supporting streaming SSE, progressive skill
 * disclosure, user-switchable models & thinking effort, per-tool/per-agent HITL vs auto-execute
 * policies, citations, APP/DNA client action extraction, and transparent user memories.
 */
@Slf4j
@Service
public class AiAssistantRuntimeServiceImpl implements AiAssistantRuntimeService {

  private static final int MAX_ATTACHMENTS = 5;
  private static final long MAX_ATTACHMENT_BYTES = 5L * 1024 * 1024;
  private static final int MAX_DOCUMENT_CHARS = 12_000;
  private static final Set<String> PLAIN_TEXT_EXTENSIONS =
      Set.of("txt", "md", "markdown", "csv", "json", "xml", "html", "htm");
  private static final Set<String> SUPPORTED_DOCUMENT_EXTENSIONS =
      Set.of(
          "txt", "md", "markdown", "csv", "json", "pdf", "docx", "xlsx", "doc", "xls", "xml",
          "html", "htm", "rtf");
  private static final Set<String> IMAGE_EXTENSIONS =
      Set.of("png", "jpg", "jpeg", "gif", "webp", "bmp");
  private static final ObjectMapper MAPPER = new ObjectMapper().findAndRegisterModules();
  private static final Pattern SQL_FENCE =
      Pattern.compile("```sql\\s*\\n([\\s\\S]*?)```", Pattern.CASE_INSENSITIVE);

  private final AiAgentService agentService;
  private final AiSkillService skillService;
  private final AiToolRegistryService toolService;
  private final AiGenerationService generationService;
  private final AiConversationRepository conversationRepository;
  private final AiConversationMessageRepository messageRepository;
  private final AiPendingToolActionRepository pendingActionRepository;
  private final AiUserMemoryRepository memoryRepository;
  private final AiAgentActorSupport actorSupport;
  private final TransactionTemplate tx;
  private final @Nullable ObjectProvider<ObjectStorageSourceService> objectStorageProvider;
  private final @Nullable ObjectProvider<AiVisionPort> visionPortProvider;
  private final @Nullable ObjectProvider<KnowledgeDocumentExtractor> documentExtractorProvider;

  /** Creates the multi-step AI assistant runtime service with multimodal attachment support. */
  @Autowired
  public AiAssistantRuntimeServiceImpl(
      final AiAgentService agentService,
      final AiSkillService skillService,
      final AiToolRegistryService toolService,
      final AiGenerationService generationService,
      final AiConversationRepository conversationRepository,
      final AiConversationMessageRepository messageRepository,
      final AiPendingToolActionRepository pendingActionRepository,
      final AiUserMemoryRepository memoryRepository,
      final AiAgentActorSupport actorSupport,
      final PlatformTransactionManager txManager,
      final @Nullable ObjectProvider<ObjectStorageSourceService> objectStorageProvider,
      final @Nullable ObjectProvider<AiVisionPort> visionPortProvider,
      final @Nullable ObjectProvider<KnowledgeDocumentExtractor> documentExtractorProvider) {
    this.agentService = agentService;
    this.skillService = skillService;
    this.toolService = toolService;
    this.generationService = generationService;
    this.conversationRepository = conversationRepository;
    this.messageRepository = messageRepository;
    this.pendingActionRepository = pendingActionRepository;
    this.memoryRepository = memoryRepository;
    this.actorSupport = actorSupport;
    this.tx = new TransactionTemplate(txManager);
    this.objectStorageProvider = objectStorageProvider;
    this.visionPortProvider = visionPortProvider;
    this.documentExtractorProvider = documentExtractorProvider;
  }

  @Override
  public AssistantTurnResult chat(final AssistantChatCommand command) {
    AtomicReference<AssistantTurnResult> resultRef = new AtomicReference<>();
    AtomicReference<String> errorRef = new AtomicReference<>();
    chatStream(
        command,
        event -> {
          if ("done".equals(event.type()) && event.result() != null) {
            resultRef.set(event.result());
          } else if ("error".equals(event.type())) {
            errorRef.set(event.errorMessage());
          }
        });
    if (resultRef.get() != null) {
      return resultRef.get();
    }
    throw new AiAgentException(
        AiAgentErrorCode.AI_AGENT_EXECUTION_FAILED,
        errorRef.get() != null ? errorRef.get() : "智能体未返回有效响应");
  }

  @Override
  public void chatStream(
      final AssistantChatCommand command, final Consumer<AssistantStreamEvent> sink) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    boolean hasAttachments =
        command != null && command.attachments() != null && !command.attachments().isEmpty();
    if (command == null
        || ((command.message() == null || command.message().isBlank()) && !hasAttachments)) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "提问内容不能为空");
    }
    String effectiveUserText =
        command.message() != null && !command.message().isBlank()
            ? command.message().trim()
            : "请分析附件内容。";

    AgentView agent = resolveAgent(command.agentCode());
    AgentModelOption selectedModel = resolveModel(agent, command.modelDefinitionId());
    ThinkingEffort effort = resolveThinkingEffort(agent, command.thinkingEffort());

    // Process multimodal & document attachments OUTSIDE DB transaction.
    PreparedAttachments preparedAttachments =
        prepareAttachments(command.attachments(), selectedModel, actor);

    // 1. Create or load conversation + persist user turn (metadata only; never base64 payloads).
    AiConversationEntity conv =
        tx.execute(
            status -> {
              AiConversationEntity c =
                  loadOrCreateConversation(
                      command, effectiveUserText, actor, agent, selectedModel, effort);
              AiConversationMessageEntity userMsg = new AiConversationMessageEntity();
              userMsg.setId(UUID.randomUUID().toString());
              userMsg.setConversationId(c.getId());
              userMsg.setRole("USER");
              userMsg.setContent(effectiveUserText);
              if (!preparedAttachments.metadata().isEmpty()) {
                userMsg.setAttachmentsJson(
                    AiAgentActorSupport.writeJson(preparedAttachments.metadata()));
              }
              userMsg.setCreatedAt(Instant.now());
              messageRepository.save(userMsg);
              c.setMessageCount(c.getMessageCount() + 1);
              c.setLastMessageAt(userMsg.getCreatedAt());
              c.setUpdatedAt(userMsg.getCreatedAt());
              return conversationRepository.save(c);
            });

    sink.accept(
        new AssistantStreamEvent(
            "meta", conv.getId(), null, null, null, null, null, null, null, null));

    executeAgentLoop(
        conv, agent, selectedModel, effort, command.pageContext(), preparedAttachments, actor, sink);
  }

  @Override
  public AssistantTurnResult decidePendingAction(
      final String actionId, final PendingActionDecisionCommand command) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    if (command == null || command.decision() == null || command.decision().isBlank()) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "审批决定不能为空");
    }
    String decision = command.decision().trim().toUpperCase(Locale.ROOT);
    if (!"APPROVE".equals(decision) && !"REJECT".equals(decision)) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "决定仅支持 APPROVE 或 REJECT");
    }

    AiPendingToolActionEntity action =
        pendingActionRepository
            .findByIdAndUserId(actionId, actor.userId())
            .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_ACTION_INVALID));
    if (!"PENDING".equals(action.getStatus())) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_ACTION_INVALID, "该待确认操作已被处理");
    }
    AiConversationEntity conv =
        conversationRepository
            .findByIdAndDeletedAtIsNull(action.getConversationId())
            .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));

    if ("REJECT".equals(decision)) {
      return tx.execute(
          status -> {
            Instant now = Instant.now();
            action.setStatus("REJECTED");
            action.setDecidedAt(now);
            action.setResultJson("{\"status\":\"REJECTED\",\"reason\":\"用户已拒绝执行此操作\"}");
            pendingActionRepository.save(action);

            AiConversationMessageEntity msg = new AiConversationMessageEntity();
            msg.setId(UUID.randomUUID().toString());
            msg.setConversationId(conv.getId());
            msg.setRole("ASSISTANT");
            msg.setContent("已取消执行工具 **" + action.getToolName() + "**。如需调整参数后重试，请直接告诉我。");
            msg.setCreatedAt(now);
            messageRepository.save(msg);
            conv.setMessageCount(conv.getMessageCount() + 1);
            conv.setLastMessageAt(now);
            conv.setUpdatedAt(now);
            AiConversationEntity savedConv = conversationRepository.save(conv);
            return new AssistantTurnResult(
                toSummary(savedConv), toMessageView(msg, toPendingView(action)));
          });
    }

    // APPROVE: execute tool OUTSIDE DB transaction, then record outcome & synthesize response!
    String effectiveArgsJson =
        command.modifiedArgumentsJson() != null && !command.modifiedArgumentsJson().isBlank()
            ? command.modifiedArgumentsJson().trim()
            : action.getArgumentsJson();
    Map<String, Object> argsMap = AiAgentActorSupport.readMap(effectiveArgsJson);
    long started = System.nanoTime();
    Map<String, Object> toolResult;
    String execStatus = "EXECUTED";
    try {
      toolResult = toolService.executeTool(action.getToolCode(), argsMap);
    } catch (RuntimeException ex) {
      execStatus = "FAILED";
      toolResult = Map.of("error", ex.getMessage() != null ? ex.getMessage() : "工具执行失败");
    }
    long duration = (System.nanoTime() - started) / 1_000_000L;
    String resultJson = AiAgentActorSupport.writeJson(toolResult);
    String finalStatus = execStatus;

    ToolTraceItem trace =
        new ToolTraceItem(
            action.getToolCode(),
            action.getToolName(),
            action.getRiskLevel(),
            finalStatus,
            effectiveArgsJson,
            truncate(resultJson, 800),
            duration);

    return tx.execute(
        status -> {
          Instant now = Instant.now();
          action.setArgumentsJson(effectiveArgsJson);
          action.setStatus(finalStatus);
          action.setResultJson(resultJson);
          action.setDecidedAt(now);
          pendingActionRepository.save(action);

          AiConversationMessageEntity msg = new AiConversationMessageEntity();
          msg.setId(UUID.randomUUID().toString());
          msg.setConversationId(conv.getId());
          msg.setRole("ASSISTANT");
          msg.setContent(
              "EXECUTED".equals(finalStatus)
                  ? "已按您的确认执行 **"
                      + action.getToolName()
                      + "**，执行结果如下：\n\n```json\n"
                      + truncate(resultJson, 2000)
                      + "\n```"
                  : "执行 **" + action.getToolName() + "** 失败：\n\n" + truncate(resultJson, 1000));
          msg.setToolTracesJson(AiAgentActorSupport.writeJson(List.of(trace)));
          msg.setPendingActionId(action.getId());
          msg.setDurationMillis(duration);
          msg.setCreatedAt(now);
          messageRepository.save(msg);
          conv.setMessageCount(conv.getMessageCount() + 1);
          conv.setLastMessageAt(now);
          conv.setUpdatedAt(now);
          AiConversationEntity savedConv = conversationRepository.save(conv);
          return new AssistantTurnResult(
              toSummary(savedConv), toMessageView(msg, toPendingView(action)));
        });
  }

  @Override
  public AiPageView<ConversationSummaryView> pageConversations(
      final Map<String, String> query, final Pageable pageable, final boolean auditAll) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    if (auditAll) {
      AiAgentActorSupport.requireAuthority(actor, "ai.workbench.conversations.view");
    }
    int pageNum = pageable == null ? 0 : Math.max(0, pageable.getPageNumber());
    int rawSize = pageable == null ? TablePagination.DEFAULT_PAGE_SIZE : pageable.getPageSize();
    int size =
        Math.max(
            1,
            Math.min(
                TablePagination.MAX_PAGE_SIZE,
                rawSize <= 0 ? TablePagination.DEFAULT_PAGE_SIZE : rawSize));
    Pageable normalized =
        PageRequest.of(
            pageNum,
            size,
            Sort.by(Sort.Order.desc("lastMessageAt"), Sort.Order.desc("id")));
    Page<AiConversationEntity> page =
        conversationRepository.findAll(
            (root, cq, cb) -> {
              List<Predicate> preds = new ArrayList<>();
              preds.add(cb.isNull(root.get("deletedAt")));
              preds.add(cb.equal(root.get("scopeType"), actor.scopeType()));
              if (actor.tenantId() != null) {
                preds.add(cb.equal(root.get("tenantId"), actor.tenantId()));
              } else {
                preds.add(cb.isNull(root.get("tenantId")));
              }
              if (!auditAll) {
                preds.add(cb.equal(root.get("userId"), actor.userId()));
              }
              if (query != null) {
                String titleQ = AiAgentActorSupport.stripFilterPrefix(query.get("title"));
                if (!titleQ.isEmpty()) {
                  preds.add(
                      cb.like(cb.lower(root.get("title")), "%" + titleQ.toLowerCase(Locale.ROOT) + "%"));
                }
                String agentQ = AiAgentActorSupport.stripFilterPrefix(query.get("agentName"));
                if (!agentQ.isEmpty()) {
                  preds.add(
                      cb.like(
                          cb.lower(root.get("agentName")),
                          "%" + agentQ.toLowerCase(Locale.ROOT) + "%"));
                }
                String userQ = AiAgentActorSupport.stripFilterPrefix(query.get("userName"));
                if (!userQ.isEmpty()) {
                  preds.add(
                      cb.like(
                          cb.lower(root.get("userName")),
                          "%" + userQ.toLowerCase(Locale.ROOT) + "%"));
                }
              }
              return cb.and(preds.toArray(Predicate[]::new));
            },
            normalized);
    Page<ConversationSummaryView> views = page.map(AiAssistantRuntimeServiceImpl::toSummary);
    return new AiPageView<>(
        views.getContent(),
        views.getNumber(),
        views.getSize(),
        views.getTotalElements(),
        views.getTotalPages());
  }

  @Override
  public ConversationDetailView conversationDetail(
      final String conversationId, final boolean auditMode) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    AiConversationEntity conv =
        conversationRepository
            .findByIdAndDeletedAtIsNull(conversationId)
            .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
    if (!actor.canManageOwned(conv.getScopeType(), conv.getTenantId())) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND);
    }
    if (!conv.getUserId().equals(actor.userId())) {
      if (!auditMode || !actor.hasAuthority("ai.workbench.conversations.view")) {
        throw new AiAgentException(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED);
      }
    }
    List<AiConversationMessageEntity> messages =
        messageRepository.findByConversationIdOrderByCreatedAtAsc(conv.getId());
    Map<String, PendingToolActionView> actionsById = new LinkedHashMap<>();
    for (AiPendingToolActionEntity action :
        pendingActionRepository.findByConversationIdOrderByCreatedAtDesc(conv.getId())) {
      actionsById.put(action.getId(), toPendingView(action));
    }
    List<ConversationMessageView> msgViews =
        messages.stream()
            .map(
                m ->
                    toMessageView(
                        m,
                        m.getPendingActionId() == null
                            ? null
                            : actionsById.get(m.getPendingActionId())))
            .toList();
    return new ConversationDetailView(toSummary(conv), msgViews);
  }

  @Override
  public void deleteConversation(final String conversationId) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    tx.executeWithoutResult(
        status -> {
          AiConversationEntity conv =
              conversationRepository
                  .findByIdAndDeletedAtIsNull(conversationId)
                  .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
          if (!conv.getUserId().equals(actor.userId())
              && !actor.hasAuthority("ai.workbench.conversations.view")) {
            throw new AiAgentException(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED);
          }
          conv.setDeletedAt(Instant.now());
          conv.setUpdatedAt(Instant.now());
          conversationRepository.save(conv);
        });
  }

  @Override
  public List<UserMemoryView> listMemories() {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    return memoryRepository
        .findByTenantIdAndUserIdOrderByUpdatedAtDesc(actor.tenantId(), actor.userId())
        .stream()
        .map(
            m ->
                new UserMemoryView(
                    m.getId(), m.getAgentId(), m.getMemoryKey(), m.getMemoryValue(), m.getUpdatedAt()))
        .toList();
  }

  @Override
  public UserMemoryView saveMemory(final UserMemorySaveCommand command) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    if (command == null) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "记忆内容不能为空");
    }
    String key = AiAgentActorSupport.requireText(command.memoryKey(), "记忆键", 120);
    String value = AiAgentActorSupport.requireText(command.memoryValue(), "记忆内容", 1000);
    return tx.execute(
        status -> {
          Instant now = Instant.now();
          AiUserMemoryEntity entity =
              memoryRepository
                  .findByTenantIdAndUserIdAndMemoryKey(actor.tenantId(), actor.userId(), key)
                  .orElseGet(
                      () -> {
                        AiUserMemoryEntity created = new AiUserMemoryEntity();
                        created.setId(UUID.randomUUID().toString());
                        created.setTenantId(actor.tenantId());
                        created.setUserId(actor.userId());
                        created.setMemoryKey(key);
                        created.setCreatedAt(now);
                        return created;
                      });
          entity.setAgentId(AiAgentActorSupport.optionalText(command.agentId(), 64));
          entity.setMemoryValue(value);
          entity.setUpdatedAt(now);
          AiUserMemoryEntity saved = memoryRepository.save(entity);
          return new UserMemoryView(
              saved.getId(),
              saved.getAgentId(),
              saved.getMemoryKey(),
              saved.getMemoryValue(),
              saved.getUpdatedAt());
        });
  }

  @Override
  public void deleteMemory(final String id) {
    AiAgentActorSupport.Actor actor = actorSupport.requireActor();
    tx.executeWithoutResult(
        status ->
            memoryRepository
                .findByIdAndUserId(id, actor.userId())
                .ifPresent(memoryRepository::delete));
  }

  private void executeAgentLoop(
      final AiConversationEntity conv,
      final AgentView agent,
      final AgentModelOption selectedModel,
      final ThinkingEffort effort,
      final PageContextPayload pageContext,
      final PreparedAttachments preparedAttachments,
      final AiAgentActorSupport.Actor actor,
      final Consumer<AssistantStreamEvent> sink) {
    long overallStart = System.nanoTime();
    String assistantMessageId = UUID.randomUUID().toString();

    // Load recent conversation history + memories + bound skills & authorized tools.
    List<AiConversationMessageEntity> historyRows =
        messageRepository.findByConversationIdOrderByCreatedAtAsc(conv.getId());
    String latestUserMessage =
        historyRows.isEmpty() ? "" : historyRows.getLast().getContent();

    List<SkillView> boundSkills = resolveBoundSkills(agent);
    List<SkillView> activatedSkills = matchProgressiveSkills(boundSkills, latestUserMessage, pageContext);
    Map<String, ToolView> authorizedTools = resolveAuthorizedTools(agent, boundSkills);
    List<AiUserMemoryEntity> memories =
        agent.memoryEnabled()
            ? memoryRepository.findByTenantIdAndUserIdOrderByUpdatedAtDesc(
                actor.tenantId(), actor.userId())
            : List.of();

    String instructions =
        buildSystemInstructions(agent, boundSkills, activatedSkills, pageContext, memories);
    List<ToolDefinition> llmTools =
        authorizedTools.values().stream()
            .map(
                t ->
                    new ToolDefinition(
                        t.code(),
                        t.name() + "：" + (t.description() != null ? t.description() : ""),
                        t.inputSchemaJson(),
                        false))
            .toList();

    List<Message> llmMessages = buildLlmHistory(historyRows, preparedAttachments);
    List<ToolTraceItem> traces = new ArrayList<>();
    List<CitationItem> citations = new ArrayList<>();
    List<ClientActionItem> clientActions = new ArrayList<>();
    StringBuilder fullText = new StringBuilder();
    StringBuilder fullReasoning = new StringBuilder();
    int totalIn = 0;
    int totalOut = 0;
    PendingToolActionView pendingActionView = null;

    int maxSteps = Math.max(1, Math.min(20, agent.maxToolSteps()));
    Set<String> agentAutoExecSet = Set.copyOf(agent.autoExecuteToolCodes());

    try {
      for (int step = 0; step < maxSteps; step++) {
        GenerationRequest req =
            new GenerationRequest(
                selectedModel.id(),
                instructions,
                List.copyOf(llmMessages),
                agent.maxOutputTokens(),
                agent.temperature(),
                null,
                llmTools.isEmpty() ? null : llmTools,
                null,
                effort);

        AtomicReference<GenerationResult> completedRef = new AtomicReference<>();
        StringBuilder stepText = new StringBuilder();
        StringBuilder stepReasoning = new StringBuilder();

        AiGenerationService.GenerationStream stream = generationService.prepareStream(req);
        stream.consume(
            event -> {
              if (event.type() == EventType.REASONING_DELTA && event.textDelta() != null) {
                stepReasoning.append(event.textDelta());
                fullReasoning.append(event.textDelta());
                sink.accept(
                    new AssistantStreamEvent(
                        "reasoning_delta",
                        conv.getId(),
                        assistantMessageId,
                        event.textDelta(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null));
              } else if (event.type() == EventType.TEXT_DELTA && event.textDelta() != null) {
                stepText.append(event.textDelta());
                fullText.append(event.textDelta());
                sink.accept(
                    new AssistantStreamEvent(
                        "text_delta",
                        conv.getId(),
                        assistantMessageId,
                        event.textDelta(),
                        null,
                        null,
                        null,
                        null,
                        null,
                        null));
              } else if (event.type() == EventType.COMPLETED && event.result() != null) {
                completedRef.set(event.result());
              }
            });

        GenerationResult stepResult = completedRef.get();
        if (stepResult == null) {
          break;
        }
        if (stepResult.usage() != null) {
          if (stepResult.usage().inputTokens() != null) {
            totalIn += stepResult.usage().inputTokens();
          }
          if (stepResult.usage().outputTokens() != null) {
            totalOut += stepResult.usage().outputTokens();
          }
        }

        List<ContentBlock> toolCalls =
            stepResult.output().stream()
                .filter(b -> b.type() == ContentType.TOOL_CALL)
                .toList();

        if (toolCalls.isEmpty()) {
          // Final answer step — extract any SQL / client action suggestions from text.
          extractClientActionsFromResponse(fullText.toString(), pageContext, clientActions, sink, conv.getId(), assistantMessageId);
          break;
        }

        // Record assistant tool-call turn in working LLM message buffer.
        List<ContentBlock> assistantBlocks = new ArrayList<>();
        if (!stepText.isEmpty()) {
          assistantBlocks.add(
              new ContentBlock(ContentType.TEXT, stepText.toString(), null, null, null, null, null));
        }
        assistantBlocks.addAll(toolCalls);
        llmMessages.add(new Message(MessageRole.ASSISTANT, assistantBlocks));

        // Execute each requested tool or pause cleanly on HITL confirmation!
        List<ContentBlock> toolResultBlocks = new ArrayList<>();
        boolean pausedForHitl = false;

        for (ContentBlock call : toolCalls) {
          ToolView toolDef = authorizedTools.get(call.toolName());
          String argsJson = call.argumentsJson() == null || call.argumentsJson().isBlank() ? "{}" : call.argumentsJson();
          if (toolDef == null) {
            String errPayload = "{\"error\":\"工具未授权或不存在: " + call.toolName() + "\"}";
            toolResultBlocks.add(
                new ContentBlock(
                    ContentType.TOOL_RESULT, errPayload, null, null, call.toolCallId(), call.toolName(), null));
            continue;
          }

          // Check effective confirmation policy (tool policy overridden by agent autoExecuteToolCodes).
          boolean requiresHitl =
              "HITL_CONFIRM".equalsIgnoreCase(toolDef.confirmationPolicy())
                  && !agentAutoExecSet.contains(toolDef.code());

          if (requiresHitl) {
            AiPendingToolActionEntity pending =
                tx.execute(
                    status -> {
                      AiPendingToolActionEntity entity = new AiPendingToolActionEntity();
                      entity.setId(UUID.randomUUID().toString());
                      entity.setConversationId(conv.getId());
                      entity.setMessageId(assistantMessageId);
                      entity.setAgentId(agent.id());
                      entity.setUserId(actor.userId());
                      entity.setTenantId(actor.tenantId());
                      entity.setToolCode(toolDef.code());
                      entity.setToolName(toolDef.name());
                      entity.setRiskLevel(toolDef.riskLevel());
                      entity.setArgumentsJson(argsJson);
                      entity.setPreviewSummary(
                          "待执行业务写操作【" + toolDef.name() + "】，请核对以下参数后点击确认执行或取消。");
                      entity.setStatus("PENDING");
                      entity.setCreatedAt(Instant.now());
                      return pendingActionRepository.save(entity);
                    });
            pendingActionView = toPendingView(pending);
            ToolTraceItem hitlTrace =
                new ToolTraceItem(
                    toolDef.code(),
                    toolDef.name(),
                    toolDef.riskLevel(),
                    "AWAITING_CONFIRMATION",
                    argsJson,
                    pending.getPreviewSummary(),
                    0L);
            traces.add(hitlTrace);
            sink.accept(
                new AssistantStreamEvent(
                    "hitl_request",
                    conv.getId(),
                    assistantMessageId,
                    null,
                    hitlTrace,
                    pendingActionView,
                    null,
                    null,
                    null,
                    null));
            if (fullText.isEmpty()) {
              String notice = "已为您准备好操作 **" + toolDef.name() + "**，请在下方的确认卡片中核对参数后点击「确认执行」。";
              fullText.append(notice);
              sink.accept(
                  new AssistantStreamEvent(
                      "text_delta", conv.getId(), assistantMessageId, notice, null, null, null, null, null, null));
            }
            pausedForHitl = true;
            break;
          }

          // Execute tool outside DB transaction.
          sink.accept(
              new AssistantStreamEvent(
                  "tool_call",
                  conv.getId(),
                  assistantMessageId,
                  null,
                  new ToolTraceItem(
                      toolDef.code(), toolDef.name(), toolDef.riskLevel(), "RUNNING", argsJson, null, 0L),
                  null,
                  null,
                  null,
                  null,
                  null));
          long startNanos = System.nanoTime();
          Map<String, Object> resultMap;
          String traceStatus = "SUCCESS";
          try {
            Map<String, Object> parsedArgs = AiAgentActorSupport.readMap(argsJson);
            if ("knowledge_search".equals(toolDef.code())
                && !agent.knowledgeBaseIds().isEmpty()
                && !parsedArgs.containsKey("knowledgeBaseIds")) {
              Map<String, Object> enriched = new LinkedHashMap<>(parsedArgs);
              enriched.put("knowledgeBaseIds", agent.knowledgeBaseIds());
              parsedArgs = enriched;
            }
            resultMap = toolService.executeTool(toolDef.code(), parsedArgs);
          } catch (RuntimeException ex) {
            traceStatus = "ERROR";
            resultMap = Map.of("error", ex.getMessage() != null ? ex.getMessage() : "工具调用失败");
          }
          long elapsedMs = (System.nanoTime() - startNanos) / 1_000_000L;
          String resultJson = AiAgentActorSupport.writeJson(resultMap);
          ToolTraceItem doneTrace =
              new ToolTraceItem(
                  toolDef.code(),
                  toolDef.name(),
                  toolDef.riskLevel(),
                  traceStatus,
                  argsJson,
                  truncate(resultJson, 600),
                  elapsedMs);
          traces.add(doneTrace);
          sink.accept(
              new AssistantStreamEvent(
                  "tool_result",
                  conv.getId(),
                  assistantMessageId,
                  null,
                  doneTrace,
                  null,
                  null,
                  null,
                  null,
                  null));

          extractCitationsFromToolResult(toolDef.code(), resultMap, citations, sink, conv.getId(), assistantMessageId);
          extractClientActionsFromToolResult(toolDef.code(), resultMap, clientActions, sink, conv.getId(), assistantMessageId);

          toolResultBlocks.add(
              new ContentBlock(
                  ContentType.TOOL_RESULT,
                  truncate(resultJson, 12000),
                  null,
                  null,
                  call.toolCallId(),
                  call.toolName(),
                  null));
        }

        if (pausedForHitl) {
          break;
        }
        llmMessages.add(new Message(MessageRole.TOOL, toolResultBlocks));
      }

      long totalDurationMs = (System.nanoTime() - overallStart) / 1_000_000L;
      int finalIn = totalIn;
      int finalOut = totalOut;
      PendingToolActionView finalPending = pendingActionView;

      AssistantTurnResult turnResult =
          tx.execute(
              status -> {
                Instant now = Instant.now();
                AiConversationMessageEntity savedMsg = new AiConversationMessageEntity();
                savedMsg.setId(assistantMessageId);
                savedMsg.setConversationId(conv.getId());
                savedMsg.setRole("ASSISTANT");
                savedMsg.setContent(fullText.toString());
                savedMsg.setReasoningContent(fullReasoning.isEmpty() ? null : fullReasoning.toString());
                savedMsg.setModelId(selectedModel.modelId());
                savedMsg.setThinkingEffort(effort.name());
                savedMsg.setToolTracesJson(traces.isEmpty() ? null : AiAgentActorSupport.writeJson(traces));
                savedMsg.setCitationsJson(citations.isEmpty() ? null : AiAgentActorSupport.writeJson(citations));
                savedMsg.setClientActionsJson(
                    clientActions.isEmpty() ? null : AiAgentActorSupport.writeJson(clientActions));
                savedMsg.setPendingActionId(finalPending == null ? null : finalPending.id());
                savedMsg.setInputTokens(finalIn);
                savedMsg.setOutputTokens(finalOut);
                savedMsg.setDurationMillis(totalDurationMs);
                savedMsg.setCreatedAt(now);
                messageRepository.save(savedMsg);

                AiConversationEntity managed =
                    conversationRepository.findByIdAndDeletedAtIsNull(conv.getId()).orElse(conv);
                managed.setSelectedModelId(selectedModel.id());
                managed.setThinkingEffort(effort.name());
                managed.setMessageCount(managed.getMessageCount() + 1);
                managed.setTotalInputTokens(managed.getTotalInputTokens() + finalIn);
                managed.setTotalOutputTokens(managed.getTotalOutputTokens() + finalOut);
                managed.setLastMessageAt(now);
                managed.setUpdatedAt(now);
                AiConversationEntity savedConv = conversationRepository.save(managed);
                return new AssistantTurnResult(
                    toSummary(savedConv), toMessageView(savedMsg, finalPending));
              });

      sink.accept(
          new AssistantStreamEvent(
              "done", conv.getId(), assistantMessageId, null, null, null, null, null, turnResult, null));
    } catch (RuntimeException ex) {
      sink.accept(
          new AssistantStreamEvent(
              "error",
              conv.getId(),
              assistantMessageId,
              null,
              null,
              null,
              null,
              null,
              null,
              ex.getMessage() != null ? ex.getMessage() : "智能体执行失败"));
    }
  }

  private AgentView resolveAgent(final String requestedCode) {
    String code =
        requestedCode == null || requestedCode.isBlank() ? "global-copilot" : requestedCode.trim();
    AgentView agent = agentService.detail(code);
    if (!agent.enabled()) {
      throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "该智能体已停用");
    }
    return agent;
  }

  private AgentModelOption resolveModel(
      final AgentView agent, final String requestedModelId) {
    List<AgentModelOption> allowed = agent.availableModels();
    if (allowed == null || allowed.isEmpty()) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_MODEL_UNAVAILABLE, "当前工作空间尚未配置可用的对话模型，请先在 AI 模型管理中启用模型");
    }
    if (requestedModelId != null && !requestedModelId.isBlank()) {
      String req = requestedModelId.trim();
      AgentModelOption matched =
          allowed.stream()
              .filter(m -> m.id().equals(req) || m.modelId().equalsIgnoreCase(req))
              .findFirst()
              .orElse(null);
      if (matched != null) {
        if (!agent.allowUserModelSwitch()
            && agent.defaultModelId() != null
            && !matched.id().equals(agent.defaultModelId())) {
          throw new AiAgentException(
              AiAgentErrorCode.AI_AGENT_MODEL_UNAVAILABLE, "当前智能体不允许切换模型");
        }
        return matched;
      }
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_MODEL_UNAVAILABLE, "所选模型不在该智能体允许使用的模型范围内: " + req);
    }
    if (agent.defaultModelId() != null) {
      return allowed.stream()
          .filter(
              m ->
                  m.id().equals(agent.defaultModelId())
                      || m.modelId().equalsIgnoreCase(agent.defaultModelId()))
          .findFirst()
          .orElse(allowed.getFirst());
    }
    return allowed.getFirst();
  }

  private ThinkingEffort resolveThinkingEffort(
      final AgentView agent, final String requestedEffort) {
    String defaultVal =
        agent.defaultThinkingEffort() == null ? "MEDIUM" : agent.defaultThinkingEffort();
    if (requestedEffort == null || requestedEffort.isBlank()) {
      return parseEffort(defaultVal);
    }
    String normalized = requestedEffort.trim().toUpperCase(Locale.ROOT);
    if (!agent.allowUserThinkingSwitch() && !normalized.equalsIgnoreCase(defaultVal)) {
      return parseEffort(defaultVal);
    }
    if (agent.allowedThinkingEfforts() != null
        && !agent.allowedThinkingEfforts().isEmpty()
        && !agent.allowedThinkingEfforts().contains(normalized)) {
      return parseEffort(defaultVal);
    }
    return parseEffort(normalized);
  }

  private static ThinkingEffort parseEffort(final String value) {
    try {
      return ThinkingEffort.valueOf(value.trim().toUpperCase(Locale.ROOT));
    } catch (Exception ignored) {
      return ThinkingEffort.MEDIUM;
    }
  }

  private AiConversationEntity loadOrCreateConversation(
      final AssistantChatCommand command,
      final String effectiveUserText,
      final AiAgentActorSupport.Actor actor,
      final AgentView agent,
      final AgentModelOption model,
      final ThinkingEffort effort) {
    if (command.conversationId() != null && !command.conversationId().isBlank()) {
      AiConversationEntity existing =
          conversationRepository
              .findByIdAndDeletedAtIsNull(command.conversationId().trim())
              .orElseThrow(() -> new AiAgentException(AiAgentErrorCode.AI_AGENT_NOT_FOUND));
      if (!existing.getUserId().equals(actor.userId())) {
        throw new AiAgentException(AiAgentErrorCode.AI_AGENT_ACCESS_DENIED);
      }
      existing.setSelectedModelId(model.id());
      existing.setThinkingEffort(effort.name());
      if (command.pageContext() != null) {
        existing.setPageContextJson(AiAgentActorSupport.writeJson(command.pageContext()));
      }
      return existing;
    }
    AiConversationEntity conv = new AiConversationEntity();
    conv.setId(UUID.randomUUID().toString());
    conv.setScopeType(actor.scopeType());
    conv.setTenantId(actor.tenantId());
    conv.setUserId(actor.userId());
    conv.setUserName(actor.displayName());
    conv.setAgentId(agent.id());
    conv.setAgentCode(agent.code());
    conv.setAgentName(agent.name());
    String title = effectiveUserText.replaceAll("\\s+", " ");
    conv.setTitle(title.length() > 60 ? title.substring(0, 60) + "..." : title);
    conv.setSelectedModelId(model.id());
    conv.setThinkingEffort(effort.name());
    if (command.pageContext() != null) {
      conv.setPageContextJson(AiAgentActorSupport.writeJson(command.pageContext()));
    }
    Instant now = Instant.now();
    conv.setLastMessageAt(now);
    conv.setCreatedAt(now);
    conv.setUpdatedAt(now);
    return conversationRepository.save(conv);
  }

  private List<SkillView> resolveBoundSkills(final AgentView agent) {
    if (agent.skillCodes() == null || agent.skillCodes().isEmpty()) {
      return List.of();
    }
    Set<String> codes = Set.copyOf(agent.skillCodes());
    return skillService.listAvailable().stream()
        .filter(s -> codes.contains(s.code()))
        .toList();
  }

  private static List<SkillView> matchProgressiveSkills(
      final List<SkillView> boundSkills,
      final String userMessage,
      final PageContextPayload pageContext) {
    String haystack =
        ((userMessage == null ? "" : userMessage)
                + " "
                + (pageContext == null || pageContext.domain() == null ? "" : pageContext.domain())
                + " "
                + (pageContext == null || pageContext.route() == null ? "" : pageContext.route()))
            .toLowerCase(Locale.ROOT);
    List<SkillView> matched = new ArrayList<>();
    for (SkillView skill : boundSkills) {
      boolean domainMatch =
          pageContext != null
              && pageContext.domain() != null
              && skill.category().equalsIgnoreCase(pageContext.domain());
      boolean hintMatch =
          skill.triggerHints().stream()
              .anyMatch(h -> h != null && !h.isBlank() && haystack.contains(h.toLowerCase(Locale.ROOT)));
      if (domainMatch || hintMatch) {
        matched.add(skill);
      }
    }
    // Always keep at most 3 expanded skills so prompts stay sharp & focused.
    return matched.stream().limit(3).toList();
  }

  private Map<String, ToolView> resolveAuthorizedTools(
      final AgentView agent, final List<SkillView> boundSkills) {
    Set<String> requestedCodes = new LinkedHashSet<>();
    if (agent.toolCodes() != null) {
      requestedCodes.addAll(agent.toolCodes());
    }
    for (SkillView skill : boundSkills) {
      requestedCodes.addAll(skill.boundToolCodes());
    }
    Map<String, ToolView> map = new LinkedHashMap<>();
    for (ToolView tool : toolService.listAllAuthorized()) {
      if (requestedCodes.isEmpty() || requestedCodes.contains(tool.code())) {
        map.put(tool.code(), tool);
      }
    }
    return map;
  }

  private static String buildSystemInstructions(
      final AgentView agent,
      final List<SkillView> allSkills,
      final List<SkillView> activatedSkills,
      final PageContextPayload pageContext,
      final List<AiUserMemoryEntity> memories) {
    StringBuilder sb = new StringBuilder();
    sb.append(agent.systemPrompt());

    if (pageContext != null) {
      sb.append("\n\n## 当前用户所在页面上下文\n");
      if (pageContext.domain() != null) {
        sb.append("- 业务域: ").append(pageContext.domain()).append('\n');
      }
      if (pageContext.route() != null) {
        sb.append("- 页面路由: ").append(pageContext.route()).append('\n');
      }
      if (pageContext.title() != null) {
        sb.append("- 页面标题: ").append(pageContext.title()).append('\n');
      }
      if (pageContext.applicationId() != null) {
        sb.append("- applicationId: ").append(pageContext.applicationId()).append('\n');
      }
      if (pageContext.pageId() != null) {
        sb.append("- pageId: ").append(pageContext.pageId()).append('\n');
      }
      if (pageContext.formId() != null) {
        sb.append("- formId: ").append(pageContext.formId()).append('\n');
      }
      if (pageContext.catalogCode() != null) {
        sb.append("- DNA catalogCode: ").append(pageContext.catalogCode()).append('\n');
      }
      if (pageContext.sqlText() != null && !pageContext.sqlText().isBlank()) {
        sb.append("- 编辑器当前 SQL:\n```sql\n")
            .append(truncate(pageContext.sqlText(), 2000))
            .append("\n```\n");
      }
    }

    if (!allSkills.isEmpty()) {
      sb.append("\n\n## 已挂载技能目录（渐进式披露）\n");
      for (SkillView s : allSkills) {
        sb.append("- **").append(s.name()).append("** (`").append(s.code()).append("`): ")
            .append(s.description() == null ? "" : s.description()).append('\n');
      }
    }
    if (!activatedSkills.isEmpty()) {
      sb.append("\n\n## 本轮已激活技能执行指南\n");
      for (SkillView s : activatedSkills) {
        sb.append("\n### ").append(s.name()).append(" (`").append(s.code()).append("`)\n");
        sb.append(s.instructionsMarkdown()).append('\n');
      }
    }
    if (!memories.isEmpty()) {
      sb.append("\n\n## 用户长期偏好记忆\n");
      for (AiUserMemoryEntity mem : memories.stream().limit(10).toList()) {
        sb.append("- ").append(mem.getMemoryKey()).append(": ").append(mem.getMemoryValue()).append('\n');
      }
    }
    return sb.toString();
  }

  private static List<Message> buildLlmHistory(
      final List<AiConversationMessageEntity> rows, final PreparedAttachments attachments) {
    List<Message> out = new ArrayList<>();
    int start = Math.max(0, rows.size() - 16);
    int lastIndex = rows.size() - 1;
    for (int i = start; i < rows.size(); i++) {
      AiConversationMessageEntity m = rows.get(i);
      if (m.getContent() == null || m.getContent().isBlank()) {
        continue;
      }
      MessageRole role = "ASSISTANT".equalsIgnoreCase(m.getRole()) ? MessageRole.ASSISTANT : MessageRole.USER;
      if (i == lastIndex && role == MessageRole.USER && attachments != null && !attachments.isEmpty()) {
        String combinedText =
            attachments.documentContextPrefix().isEmpty()
                ? m.getContent()
                : attachments.documentContextPrefix() + m.getContent();
        List<ContentBlock> blocks = new ArrayList<>();
        blocks.add(new ContentBlock(ContentType.TEXT, combinedText, null, null, null, null, null));
        blocks.addAll(attachments.imageBlocks());
        out.add(new Message(role, List.copyOf(blocks)));
      } else {
        out.add(
            new Message(
                role,
                List.of(new ContentBlock(ContentType.TEXT, m.getContent(), null, null, null, null, null))));
      }
    }
    return out;
  }

  private PreparedAttachments prepareAttachments(
      final @Nullable List<ChatAttachment> attachments,
      final AgentModelOption selectedModel,
      final AiAgentActorSupport.Actor actor) {
    if (attachments == null || attachments.isEmpty()) {
      return PreparedAttachments.EMPTY;
    }
    if (attachments.size() > MAX_ATTACHMENTS) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST,
          "单轮对话最多上传 " + MAX_ATTACHMENTS + " 个附件");
    }
    List<MessageAttachmentMeta> metadata = new ArrayList<>(attachments.size());
    List<ContentBlock> imageBlocks = new ArrayList<>();
    StringBuilder contextPrefix = new StringBuilder();
    int remainingDocChars = MAX_DOCUMENT_CHARS;

    for (ChatAttachment attachment : attachments) {
      if (attachment == null) {
        continue;
      }
      DecodedAttachment decoded = decodeAttachmentBytes(attachment, actor);
      String safeFileName = normalizeFileName(decoded.fileName());
      String kind = resolveAttachmentKind(attachment.kind(), decoded.mimeType(), safeFileName);
      metadata.add(
          new MessageAttachmentMeta(
              AiAgentActorSupport.trimToNull(attachment.objectId()),
              safeFileName,
              decoded.mimeType(),
              (long) decoded.bytes().length,
              kind));

      if ("IMAGE".equals(kind)) {
        String effectiveMime =
            decoded.mimeType() != null && decoded.mimeType().startsWith("image/")
                ? decoded.mimeType()
                : inferImageMimeType(safeFileName);
        String dataUrl =
            "data:"
                + effectiveMime
                + ";base64,"
                + Base64.getEncoder().encodeToString(decoded.bytes());
        boolean modelSupportsVision = "MULTIMODAL".equalsIgnoreCase(selectedModel.modelType());
        if (modelSupportsVision) {
          imageBlocks.add(
              new ContentBlock(ContentType.IMAGE_URL, null, dataUrl, effectiveMime, null, null, null));
        } else {
          String visionSummary = tryExtractImageDescription(safeFileName, dataUrl, effectiveMime, actor);
          if (visionSummary != null && !visionSummary.isBlank()) {
            String bounded = truncate(visionSummary.trim(), Math.max(500, remainingDocChars));
            contextPrefix
                .append("[附件图片: ")
                .append(safeFileName)
                .append("]\n")
                .append(bounded)
                .append("\n\n");
            remainingDocChars = Math.max(0, remainingDocChars - bounded.length());
          } else {
            imageBlocks.add(
                new ContentBlock(ContentType.IMAGE_URL, null, dataUrl, effectiveMime, null, null, null));
          }
        }
      } else {
        String extracted = extractDocumentText(safeFileName, decoded.mimeType(), decoded.bytes());
        if (!extracted.isBlank() && remainingDocChars > 0) {
          String bounded =
              extracted.length() <= remainingDocChars
                  ? extracted
                  : extracted.substring(0, remainingDocChars) + "...(已截断)";
          contextPrefix
              .append("[附件文档: ")
              .append(safeFileName)
              .append("]\n")
              .append(bounded)
              .append("\n\n");
          remainingDocChars = Math.max(0, remainingDocChars - bounded.length());
        }
      }
    }
    return new PreparedAttachments(
        List.copyOf(metadata), List.copyOf(imageBlocks), contextPrefix.toString());
  }

  private DecodedAttachment decodeAttachmentBytes(
      final ChatAttachment attachment, final AiAgentActorSupport.Actor actor) {
    String base64Raw = AiAgentActorSupport.trimToNull(attachment.base64Data());
    String objectId = AiAgentActorSupport.trimToNull(attachment.objectId());
    String fileName = AiAgentActorSupport.trimToNull(attachment.fileName());
    String mimeType = AiAgentActorSupport.trimToNull(attachment.mimeType());

    if (base64Raw != null) {
      String payload = base64Raw;
      if (payload.startsWith("data:")) {
        int comma = payload.indexOf(',');
        if (comma < 0) {
          throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "附件 Base64 数据格式无效");
        }
        String header = payload.substring(5, comma);
        int semi = header.indexOf(';');
        if (mimeType == null && semi > 0) {
          mimeType = header.substring(0, semi).trim();
        }
        payload = payload.substring(comma + 1).trim();
      }
      long maxEncodedLength = ((MAX_ATTACHMENT_BYTES + 2) / 3) * 4 + 128;
      if (payload.length() > maxEncodedLength) {
        throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "单个附件大小不能超过 5 MB");
      }
      final byte[] bytes;
      try {
        bytes = Base64.getDecoder().decode(payload.replaceAll("\\s+", ""));
      } catch (IllegalArgumentException ex) {
        throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "附件 Base64 解码失败");
      }
      if (bytes.length == 0) {
        throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "附件内容不能为空");
      }
      if (bytes.length > MAX_ATTACHMENT_BYTES) {
        throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "单个附件大小不能超过 5 MB");
      }
      return new DecodedAttachment(fileName == null ? "attachment" : fileName, mimeType, bytes);
    }

    if (objectId != null) {
      ObjectStorageSourceService storage =
          objectStorageProvider == null ? null : objectStorageProvider.getIfAvailable();
      if (storage == null) {
        throw new AiAgentException(AiAgentErrorCode.AI_AGENT_EXECUTION_FAILED, "对象存储服务当前不可用");
      }
      String storageTenantId = actor.tenantId() == null ? "__platform__" : actor.tenantId();
      ObjectStorageSourceContent content =
          storage.downloadSource(objectId, storageTenantId, "ai", MAX_ATTACHMENT_BYTES);
      if (content == null || content.content() == null || content.content().length == 0) {
        throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "对象存储附件不存在或为空");
      }
      if (content.content().length > MAX_ATTACHMENT_BYTES) {
        throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "单个附件大小不能超过 5 MB");
      }
      String resolvedName =
          fileName != null ? fileName : (content.fileName() != null ? content.fileName() : objectId);
      String resolvedMime = mimeType != null ? mimeType : content.contentType();
      return new DecodedAttachment(resolvedName, resolvedMime, content.content());
    }

    throw new AiAgentException(AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "附件缺少内容或对象存储标识");
  }

  private @Nullable String tryExtractImageDescription(
      final String fileName,
      final String dataUrl,
      final String mimeType,
      final AiAgentActorSupport.Actor actor) {
    AiVisionPort visionPort = visionPortProvider == null ? null : visionPortProvider.getIfAvailable();
    if (visionPort == null) {
      return null;
    }
    try {
      VisionGenerationResult result =
          visionPort.generateVision(
              new VisionGenerationCommand(
                  actor.tenantId(),
                  null,
                  "你是企业多模态图像理解助手，请准确提取图片中的文字、表格与核心信息。",
                  "请描述并提取图片《" + fileName + "》的关键内容。",
                  dataUrl,
                  mimeType,
                  1024,
                  0.0D));
      return result == null ? null : result.content();
    } catch (RuntimeException ex) {
      log.debug("Vision fallback failed for attachment {}: {}", fileName, ex.getMessage());
      return null;
    }
  }

  private String extractDocumentText(
      final String fileName, final @Nullable String mimeType, final byte[] bytes) {
    String ext = fileExtension(fileName);
    if (!ext.isEmpty() && !SUPPORTED_DOCUMENT_EXTENSIONS.contains(ext)) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "暂不支持此附件文档类型: " + ext);
    }
    if (ext.isEmpty() || PLAIN_TEXT_EXTENSIONS.contains(ext)) {
      return new String(bytes, StandardCharsets.UTF_8).trim();
    }
    KnowledgeDocumentExtractor extractor =
        documentExtractorProvider == null ? null : documentExtractorProvider.getIfAvailable();
    if (extractor == null) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_EXECUTION_FAILED, "文档内容解析服务当前不可用，无法解析: " + fileName);
    }
    try {
      return extractor.extract(fileName, mimeType, bytes).content();
    } catch (RuntimeException ex) {
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "附件文档解析失败: " + ex.getMessage());
    }
  }

  private static String resolveAttachmentKind(
      final @Nullable String explicitKind,
      final @Nullable String mimeType,
      final String fileName) {
    if (explicitKind != null && !explicitKind.isBlank()) {
      String upper = explicitKind.trim().toUpperCase(Locale.ROOT);
      if ("IMAGE".equals(upper) || "DOCUMENT".equals(upper)) {
        return upper;
      }
      throw new AiAgentException(
          AiAgentErrorCode.AI_AGENT_INVALID_REQUEST, "不支持的附件类型: " + explicitKind);
    }
    if (mimeType != null && mimeType.toLowerCase(Locale.ROOT).startsWith("image/")) {
      return "IMAGE";
    }
    String ext = fileExtension(fileName);
    return IMAGE_EXTENSIONS.contains(ext) ? "IMAGE" : "DOCUMENT";
  }

  private static String inferImageMimeType(final String fileName) {
    return switch (fileExtension(fileName)) {
      case "jpg", "jpeg" -> "image/jpeg";
      case "gif" -> "image/gif";
      case "webp" -> "image/webp";
      case "bmp" -> "image/bmp";
      default -> "image/png";
    };
  }

  private static String normalizeFileName(final @Nullable String raw) {
    if (raw == null || raw.isBlank()) {
      return "attachment.txt";
    }
    String clean = raw.replace('\\', '/');
    int slash = clean.lastIndexOf('/');
    String name = (slash >= 0 ? clean.substring(slash + 1) : clean).trim();
    return name.isEmpty() ? "attachment.txt" : name;
  }

  private static String fileExtension(final String fileName) {
    int dot = fileName.lastIndexOf('.');
    if (dot < 0 || dot == fileName.length() - 1) {
      return "";
    }
    return fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
  }

  private record DecodedAttachment(String fileName, @Nullable String mimeType, byte[] bytes) {}

  private record PreparedAttachments(
      List<MessageAttachmentMeta> metadata,
      List<ContentBlock> imageBlocks,
      String documentContextPrefix) {
    static final PreparedAttachments EMPTY = new PreparedAttachments(List.of(), List.of(), "");

    boolean isEmpty() {
      return imageBlocks.isEmpty() && documentContextPrefix.isEmpty();
    }
  }

  @SuppressWarnings("unchecked")
  private static void extractCitationsFromToolResult(
      final String toolCode,
      final Map<String, Object> result,
      final List<CitationItem> citations,
      final Consumer<AssistantStreamEvent> sink,
      final String convId,
      final String msgId) {
    if (result == null) {
      return;
    }
    if ("content_search_policies".equals(toolCode) && result.get("policies") instanceof List<?> list) {
      for (Object item : list) {
        if (item instanceof Map<?, ?> m) {
          CitationItem c =
              new CitationItem(
                  "POLICY",
                  "[" + m.get("documentNumber") + "] " + m.get("title") + " (" + m.get("versionLabel") + ")",
                  truncate(String.valueOf(m.get("summary") != null ? m.get("summary") : ""), 160),
                  m.get("linkUrl") == null ? null : String.valueOf(m.get("linkUrl")));
          citations.add(c);
          sink.accept(new AssistantStreamEvent("citation", convId, msgId, null, null, null, c, null, null, null));
        }
      }
    } else if ("content_search_announcements".equals(toolCode)
        && result.get("announcements") instanceof List<?> list) {
      for (Object item : list) {
        if (item instanceof Map<?, ?> m) {
          CitationItem c =
              new CitationItem(
                  "ANNOUNCEMENT",
                  String.valueOf(m.get("title")),
                  truncate(String.valueOf(m.get("summary") != null ? m.get("summary") : ""), 160),
                  m.get("linkUrl") == null ? null : String.valueOf(m.get("linkUrl")));
          citations.add(c);
          sink.accept(new AssistantStreamEvent("citation", convId, msgId, null, null, null, c, null, null, null));
        }
      }
    } else if ("knowledge_search".equals(toolCode) && result.get("hits") instanceof List<?> list) {
      for (Object item : list) {
        Map<String, Object> m = MAPPER.convertValue(item, new TypeReference<>() {});
        CitationItem c =
            new CitationItem(
                "KNOWLEDGE",
                String.valueOf(m.getOrDefault("documentName", "知识库文档")),
                truncate(String.valueOf(m.getOrDefault("content", "")), 180),
                null);
        citations.add(c);
        sink.accept(new AssistantStreamEvent("citation", convId, msgId, null, null, null, c, null, null, null));
      }
    }
  }

  private static void extractClientActionsFromToolResult(
      final String toolCode,
      final Map<String, Object> result,
      final List<ClientActionItem> actions,
      final Consumer<AssistantStreamEvent> sink,
      final String convId,
      final String msgId) {
    if ("dna_preview_readonly_sql".equals(toolCode)
        && result != null
        && result.get("sql") instanceof String sql
        && !sql.isBlank()) {
      ClientActionItem item =
          new ClientActionItem(
              "INSERT_DNA_SQL",
              "一键填入 DNA SQL 控制台",
              Map.of(
                  "sql", sql,
                  "catalogCode", String.valueOf(result.getOrDefault("catalogCode", ""))));
      actions.add(item);
      sink.accept(new AssistantStreamEvent("client_action", convId, msgId, null, null, null, null, item, null, null));
    }
  }

  private static void extractClientActionsFromResponse(
      final String responseText,
      final PageContextPayload pageContext,
      final List<ClientActionItem> actions,
      final Consumer<AssistantStreamEvent> sink,
      final String convId,
      final String msgId) {
    boolean alreadyHasSql = actions.stream().anyMatch(a -> "INSERT_DNA_SQL".equals(a.actionType()));
    if (!alreadyHasSql) {
      Matcher matcher = SQL_FENCE.matcher(responseText);
      if (matcher.find()) {
        String sql = matcher.group(1).trim();
        if (!sql.isBlank()) {
          ClientActionItem item =
              new ClientActionItem(
                  "INSERT_DNA_SQL",
                  "一键填入 DNA SQL 控制台",
                  Map.of(
                      "sql", sql,
                      "catalogCode",
                          pageContext != null && pageContext.catalogCode() != null
                              ? pageContext.catalogCode()
                              : ""));
          actions.add(item);
          sink.accept(
              new AssistantStreamEvent("client_action", convId, msgId, null, null, null, null, item, null, null));
        }
      }
    }
  }

  private static ConversationSummaryView toSummary(final AiConversationEntity c) {
    return new ConversationSummaryView(
        c.getId(),
        c.getTitle(),
        c.getAgentId(),
        c.getAgentCode(),
        c.getAgentName(),
        c.getUserName(),
        c.getSelectedModelId(),
        c.getThinkingEffort(),
        c.getMessageCount(),
        c.getTotalInputTokens() + c.getTotalOutputTokens(),
        c.getLastMessageAt(),
        c.getCreatedAt());
  }

  private static PendingToolActionView toPendingView(final AiPendingToolActionEntity a) {
    return new PendingToolActionView(
        a.getId(),
        a.getConversationId(),
        a.getToolCode(),
        a.getToolName(),
        a.getRiskLevel(),
        a.getArgumentsJson(),
        a.getPreviewSummary(),
        a.getStatus(),
        a.getResultJson(),
        a.getCreatedAt(),
        a.getDecidedAt());
  }

  private static ConversationMessageView toMessageView(
      final AiConversationMessageEntity m, final PendingToolActionView pendingAction) {
    return new ConversationMessageView(
        m.getId(),
        m.getConversationId(),
        m.getRole(),
        m.getContent(),
        m.getReasoningContent(),
        m.getModelId(),
        m.getThinkingEffort(),
        AiAgentActorSupport.readList(m.getToolTracesJson(), new TypeReference<>() {}),
        AiAgentActorSupport.readList(m.getCitationsJson(), new TypeReference<>() {}),
        AiAgentActorSupport.readList(m.getClientActionsJson(), new TypeReference<>() {}),
        pendingAction,
        m.getInputTokens(),
        m.getOutputTokens(),
        m.getDurationMillis(),
        m.getCreatedAt(),
        AiAgentActorSupport.readList(m.getAttachmentsJson(), new TypeReference<>() {}));
  }

  private static String truncate(final String text, final int maxLen) {
    if (text == null) {
      return "";
    }
    return text.length() <= maxLen ? text : text.substring(0, maxLen) + "...";
  }
}
