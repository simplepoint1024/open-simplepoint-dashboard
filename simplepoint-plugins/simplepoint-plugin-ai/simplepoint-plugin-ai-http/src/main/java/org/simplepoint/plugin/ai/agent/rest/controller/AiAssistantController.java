package org.simplepoint.plugin.ai.agent.rest.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.core.AuthorizationContext;
import org.simplepoint.core.AuthorizationContextHolder;
import org.simplepoint.core.RequestContextHolder;
import org.simplepoint.core.http.Response;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AssistantChatCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AssistantStreamEvent;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.PendingActionDecisionCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.UserMemorySaveCommand;
import org.simplepoint.plugin.ai.agent.api.service.AiAgentService;
import org.simplepoint.plugin.ai.agent.api.service.AiAssistantRuntimeService;
import org.simplepoint.plugin.ai.core.api.properties.AiProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.Pageable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Global AI Copilot, Full-Page AI Assistant, and Portal Agent Widget runtime endpoints. */
@RestController
@RequestMapping("/assistant")
@Tag(name = "全局AI助手", description = "提供全局悬浮 AI 助手、全屏对话工作台与门户智能体流式对话、HITL 确认与用户记忆接口")
@Slf4j
public class AiAssistantController {

  private static final MediaType EVENT_STREAM_UTF8 =
      new MediaType(MediaType.TEXT_EVENT_STREAM, StandardCharsets.UTF_8);

  private final AiAgentService agentService;
  private final AiAssistantRuntimeService runtimeService;
  private final Executor inferenceExecutor;
  private final AiProperties properties;

  /** Creates the global AI assistant REST controller. */
  public AiAssistantController(
      final AiAgentService agentService,
      final AiAssistantRuntimeService runtimeService,
      @Qualifier("aiInferenceExecutor") final Executor inferenceExecutor,
      final AiProperties properties) {
    this.agentService = agentService;
    this.runtimeService = runtimeService;
    this.inferenceExecutor = inferenceExecutor;
    this.properties = properties;
  }

  /** Lists published AI agents available for the requested UI surface. */
  @GetMapping("/agents")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "列出当前发布可用的 AI 智能体")
  public Response<?> agents(@RequestParam(value = "surface", required = false) final String surface) {
    return Response.okay(agentService.listPublishedForSurface(surface));
  }

  /** Lists enabled chat models available in the current workspace. */
  @GetMapping("/models")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "列出当前空间可用的对话模型")
  public Response<?> models() {
    return Response.okay(agentService.listAvailableChatModels());
  }

  /** Executes a synchronous AI assistant conversation turn. */
  @PostMapping("/chat")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "同步发起一轮 AI 智能体对话")
  public Response<?> chat(@RequestBody final AssistantChatCommand command) {
    return Response.okay(runtimeService.chat(command));
  }

  /** Streams an AI assistant conversation turn over server-sent events. */
  @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "SSE 流式发起一轮 AI 智能体对话（含思考过程、工具轨迹、HITL 与引用）")
  public ResponseEntity<SseEmitter> chatStream(@RequestBody final AssistantChatCommand command) {
    SseEmitter emitter = new SseEmitter(streamingTimeoutMs());
    AtomicBoolean closed = new AtomicBoolean(false);
    emitter.onCompletion(() -> closed.set(true));
    emitter.onTimeout(() -> closed.set(true));
    emitter.onError(err -> closed.set(true));

    // Capture request-bound security & authorization contexts before hopping onto async executor.
    SecurityContext securityContext = SecurityContextHolder.getContext();
    AuthorizationContext authContext = AuthorizationContextHolder.getContext();
    Object tenantContext =
        RequestContextHolder.getContext(RequestContextHolder.TENANT_CONTEXT_KEY, Object.class);
    Object userContext =
        RequestContextHolder.getContext(RequestContextHolder.USER_CONTEXT_KEY, Object.class);

    inferenceExecutor.execute(
        () -> {
          SecurityContextHolder.setContext(securityContext);
          if (authContext != null) {
            RequestContextHolder.setContext(
                RequestContextHolder.AUTHORIZATION_CONTEXT_KEY, authContext);
          }
          if (tenantContext != null) {
            RequestContextHolder.setContext(
                RequestContextHolder.TENANT_CONTEXT_KEY, tenantContext);
          }
          if (userContext != null) {
            RequestContextHolder.setContext(RequestContextHolder.USER_CONTEXT_KEY, userContext);
          }
          try {
            runtimeService.chatStream(
                command,
                event -> {
                  if (closed.get()) {
                    return;
                  }
                  sendEvent(emitter, closed, event);
                });
            if (closed.compareAndSet(false, true)) {
              emitter.complete();
            }
          } catch (RuntimeException ex) {
            log.warn("AI assistant stream failed: {}", ex.getMessage());
            if (!closed.get()) {
              sendEvent(
                  emitter,
                  closed,
                  new AssistantStreamEvent(
                      "error",
                      command == null ? null : command.conversationId(),
                      null,
                      null,
                      null,
                      null,
                      null,
                      null,
                      null,
                      ex.getMessage() != null ? ex.getMessage() : "智能体执行失败"));
            }
            if (closed.compareAndSet(false, true)) {
              emitter.complete();
            }
          } finally {
            RequestContextHolder.clearContext(RequestContextHolder.AUTHORIZATION_CONTEXT_KEY);
            RequestContextHolder.clearContext(RequestContextHolder.TENANT_CONTEXT_KEY);
            RequestContextHolder.clearContext(RequestContextHolder.USER_CONTEXT_KEY);
            SecurityContextHolder.clearContext();
          }
        });

    return ResponseEntity.ok().contentType(EVENT_STREAM_UTF8).body(emitter);
  }

  /** Records a user approval or rejection for a pending human-in-the-loop tool action. */
  @PostMapping("/actions/{actionId}/decision")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "批准或拒绝待人工确认（HITL）的工具执行操作")
  public Response<?> decidePendingAction(
      @PathVariable("actionId") final String actionId,
      @RequestBody final PendingActionDecisionCommand command) {
    return Response.okay(runtimeService.decidePendingAction(actionId, command));
  }

  /** Queries the current user's historical assistant conversations with pagination. */
  @GetMapping("/conversations")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "分页查询当前用户的历史会话")
  public Response<?> conversations(
      @RequestParam(required = false) final Map<String, String> query, final Pageable pageable) {
    return Response.okay(runtimeService.pageConversations(query, pageable, false));
  }

  /** Loads the full message transcript and tool traces for a conversation. */
  @GetMapping("/conversations/{id}")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "查看指定会话的消息明细")
  public Response<?> conversationDetail(@PathVariable("id") final String id) {
    return Response.okay(runtimeService.conversationDetail(id, false));
  }

  /** Deletes one of the current user's historical conversations. */
  @DeleteMapping("/conversations/{id}")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "删除自己的历史会话")
  public Response<?> deleteConversation(@PathVariable("id") final String id) {
    runtimeService.deleteConversation(id);
    return Response.okay(Map.of("deleted", true));
  }

  /** Lists the current user's persisted preference memories. */
  @GetMapping("/memories")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "查看当前用户的个人记忆条目")
  public Response<?> memories() {
    return Response.okay(runtimeService.listMemories());
  }

  /** Creates or updates a user preference memory entry. */
  @PostMapping("/memories")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "保存或更新用户记忆条目")
  public Response<?> saveMemory(@RequestBody final UserMemorySaveCommand command) {
    return Response.okay(runtimeService.saveMemory(command));
  }

  /** Deletes a user preference memory entry by ID. */
  @DeleteMapping("/memories/{id}")
  @PreAuthorize("isAuthenticated()")
  @Operation(summary = "删除指定用户记忆条目")
  public Response<?> deleteMemory(@PathVariable("id") final String id) {
    runtimeService.deleteMemory(id);
    return Response.okay(Map.of("deleted", true));
  }

  private void sendEvent(
      final SseEmitter emitter, final AtomicBoolean closed, final AssistantStreamEvent event) {
    try {
      emitter.send(SseEmitter.event().name(event.type()).data(event));
    } catch (IOException ex) {
      closed.set(true);
    }
  }

  private long streamingTimeoutMs() {
    Long configured = properties.getStreamingTimeoutMs();
    return configured != null && configured > 0 ? configured : 300_000L;
  }
}
