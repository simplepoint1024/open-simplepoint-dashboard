package org.simplepoint.plugin.ai.agent.rest.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import lombok.extern.slf4j.Slf4j;
import org.simplepoint.plugin.ai.agent.api.AiAgentException;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AssistantChatCommand;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AssistantTurnResult;
import org.simplepoint.plugin.ai.agent.api.service.AiAgentService;
import org.simplepoint.plugin.ai.agent.api.service.AiAssistantRuntimeService;
import org.simplepoint.plugin.ai.core.api.constants.AiPaths;
import org.simplepoint.plugin.ai.core.api.exception.AiGatewayAccessException;
import org.simplepoint.plugin.ai.core.api.properties.AiProperties;
import org.simplepoint.plugin.ai.core.api.service.AiGatewayAccessService;
import org.simplepoint.plugin.ai.core.api.service.AiGatewayAccessService.GatewaySession;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * OpenAI-compatible published Agent Chat Completions API ({@code POST
 * /ai/v1/agents/{agentCode}/chat/completions}) authenticated with platform AI API Keys.
 */
@RestController
@RequestMapping(AiPaths.COMPATIBLE_API + "/agents")
@Tag(name = "AI智能体开放API", description = "以 OpenAI Chat Completions 协议调用已发布为 API 的企业智能体")
@Slf4j
public class AiAgentOpenAiApiController {

  private static final String ANTHROPIC_API_KEY = "x-api-key";
  private static final MediaType EVENT_STREAM_UTF8 =
      new MediaType(MediaType.TEXT_EVENT_STREAM, StandardCharsets.UTF_8);

  private final AiGatewayAccessService accessService;
  private final AiAgentService agentService;
  private final AiAssistantRuntimeService runtimeService;
  private final ObjectMapper objectMapper;
  private final Executor inferenceExecutor;
  private final AiProperties properties;

  /** Creates the OpenAI-compatible published agent chat completions controller. */
  public AiAgentOpenAiApiController(
      final AiGatewayAccessService accessService,
      final AiAgentService agentService,
      final AiAssistantRuntimeService runtimeService,
      final ObjectMapper objectMapper,
      @Qualifier("aiInferenceExecutor") final Executor inferenceExecutor,
      final AiProperties properties) {
    this.accessService = accessService;
    this.agentService = agentService;
    this.runtimeService = runtimeService;
    this.objectMapper = objectMapper;
    this.inferenceExecutor = inferenceExecutor;
    this.properties = properties;
  }

  /** Handles synchronous or streaming OpenAI-compatible chat completions for a published agent. */
  @PostMapping("/{agentCode}/chat/completions")
  @Operation(summary = "OpenAI Chat Completions 兼容智能体调用接口（支持流式与非流式）")
  public ResponseEntity<?> chatCompletions(
      @PathVariable("agentCode") final String agentCode,
      @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false)
          final String authorization,
      @RequestHeader(value = ANTHROPIC_API_KEY, required = false) final String alternateKey,
      @RequestBody final String payload,
      final HttpServletRequest servletRequest) {
    try {
      GatewaySession session = authenticate(authorization, alternateKey, servletRequest);
      JsonNode body = objectMapper.readTree(payload == null ? "{}" : payload);
      String userMessage = extractLatestUserMessage(body);
      if (userMessage == null || userMessage.isBlank()) {
        return openAiError(HttpStatus.BAD_REQUEST, "invalid_request_error", "messages 中缺少有效的用户输入");
      }
      String requestedModel = textOrNull(body.get("model"));
      String reasoningEffort = textOrNull(body.get("reasoning_effort"));
      if (reasoningEffort == null && body.has("reasoning") && body.get("reasoning").isObject()) {
        reasoningEffort = textOrNull(body.get("reasoning").get("effort"));
      }
      String conversationId = textOrNull(body.get("conversation_id"));
      boolean stream = body.path("stream").asBoolean(false);

      AgentView agent =
          accessService.withSession(
              session,
              () -> {
                AgentView found = agentService.detail(agentCode);
                if (!found.publishToApi() || !found.enabled()) {
                  throw new IllegalStateException("该智能体未发布为开放 API 或已停用");
                }
                return found;
              });

      String resolvedModelId =
          requestedModel == null
              ? null
              : accessService.resolveModelDefinitionId(session, requestedModel);

      AssistantChatCommand command =
          new AssistantChatCommand(
              conversationId,
              agent.code(),
              resolvedModelId,
              reasoningEffort,
              userMessage,
              null,
              null);

      if (!stream) {
        AssistantTurnResult result =
            accessService.withSession(session, () -> runtimeService.chat(command));
        ObjectNode response = toOpenAiCompletionResponse(result, agent.code());
        return ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_JSON)
            .body(objectMapper.writeValueAsString(response));
      }

      SseEmitter emitter = new SseEmitter(streamingTimeoutMs());
      AtomicBoolean closed = new AtomicBoolean(false);
      emitter.onCompletion(() -> closed.set(true));
      emitter.onTimeout(() -> closed.set(true));
      emitter.onError(err -> closed.set(true));
      String completionId = "chatcmpl-" + UUID.randomUUID().toString().replace("-", "");
      long created = Instant.now().getEpochSecond();

      inferenceExecutor.execute(
          () -> {
            try {
              accessService.withSession(
                  session,
                  () -> {
                    runtimeService.chatStream(
                        command,
                        event -> {
                          if (closed.get()) {
                            return;
                          }
                          try {
                            if ("text_delta".equals(event.type()) && event.delta() != null) {
                              sendChunk(emitter, completionId, created, agent.code(), event.delta(), null, null);
                            } else if ("reasoning_delta".equals(event.type()) && event.delta() != null) {
                              sendChunk(emitter, completionId, created, agent.code(), null, event.delta(), null);
                            } else if ("done".equals(event.type())) {
                              sendChunk(emitter, completionId, created, agent.code(), null, null, "stop");
                              emitter.send(SseEmitter.event().data("[DONE]"));
                            }
                          } catch (IOException ex) {
                            closed.set(true);
                          }
                        });
                    return null;
                  });
              if (closed.compareAndSet(false, true)) {
                emitter.complete();
              }
            } catch (RuntimeException ex) {
              log.warn("OpenAI Agent API stream failed: {}", ex.getMessage());
              if (closed.compareAndSet(false, true)) {
                emitter.complete();
              }
            }
          });
      return ResponseEntity.ok().contentType(EVENT_STREAM_UTF8).body(emitter);
    } catch (AiGatewayAccessException ex) {
      HttpStatus status =
          switch (ex.getFailureType()) {
            case AUTHENTICATION -> HttpStatus.UNAUTHORIZED;
            case PERMISSION -> HttpStatus.FORBIDDEN;
            case RATE_LIMIT -> HttpStatus.TOO_MANY_REQUESTS;
          };
      return openAiError(status, ex.getFailureType().name().toLowerCase(Locale.ROOT), ex.getMessage());
    } catch (AiAgentException ex) {
      return openAiError(HttpStatus.BAD_REQUEST, ex.code().toLowerCase(Locale.ROOT), ex.getMessage());
    } catch (IllegalArgumentException | IllegalStateException ex) {
      return openAiError(HttpStatus.BAD_REQUEST, "invalid_request_error", ex.getMessage());
    } catch (Exception ex) {
      log.error("OpenAI Agent API call failed", ex);
      return openAiError(HttpStatus.INTERNAL_SERVER_ERROR, "server_error", "智能体接口调用失败");
    }
  }

  private void sendChunk(
      final SseEmitter emitter,
      final String id,
      final long created,
      final String model,
      final String contentDelta,
      final String reasoningDelta,
      final String finishReason)
      throws IOException {
    ObjectNode root = objectMapper.createObjectNode();
    root.put("id", id);
    root.put("object", "chat.completion.chunk");
    root.put("created", created);
    root.put("model", model);
    ArrayNode choices = root.putArray("choices");
    ObjectNode choice = choices.addObject();
    choice.put("index", 0);
    ObjectNode delta = choice.putObject("delta");
    if (contentDelta != null) {
      delta.put("content", contentDelta);
    }
    if (reasoningDelta != null) {
      delta.put("reasoning_content", reasoningDelta);
    }
    if (finishReason == null) {
      choice.putNull("finish_reason");
    } else {
      choice.put("finish_reason", finishReason);
    }
    emitter.send(SseEmitter.event().data(objectMapper.writeValueAsString(root)));
  }

  private ObjectNode toOpenAiCompletionResponse(
      final AssistantTurnResult result, final String agentCode) {
    ObjectNode root = objectMapper.createObjectNode();
    root.put("id", "chatcmpl-" + result.assistantMessage().id());
    root.put("object", "chat.completion");
    root.put("created", Instant.now().getEpochSecond());
    root.put("model", result.assistantMessage().modelId() != null ? result.assistantMessage().modelId() : agentCode);
    root.put("conversation_id", result.conversation().id());
    ArrayNode choices = root.putArray("choices");
    ObjectNode choice = choices.addObject();
    choice.put("index", 0);
    ObjectNode msg = choice.putObject("message");
    msg.put("role", "assistant");
    msg.put("content", result.assistantMessage().content() == null ? "" : result.assistantMessage().content());
    if (result.assistantMessage().reasoningContent() != null) {
      msg.put("reasoning_content", result.assistantMessage().reasoningContent());
    }
    choice.put("finish_reason", "stop");
    ObjectNode usage = root.putObject("usage");
    int inTokens = result.assistantMessage().inputTokens() == null ? 0 : result.assistantMessage().inputTokens();
    int outTokens = result.assistantMessage().outputTokens() == null ? 0 : result.assistantMessage().outputTokens();
    usage.put("prompt_tokens", inTokens);
    usage.put("completion_tokens", outTokens);
    usage.put("total_tokens", inTokens + outTokens);
    return root;
  }

  private GatewaySession authenticate(
      final String authorization,
      final String alternateKey,
      final HttpServletRequest servletRequest) {
    String rawKey = null;
    if (authorization != null && authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
      rawKey = authorization.substring(7).trim();
    } else if (alternateKey != null && !alternateKey.isBlank()) {
      rawKey = alternateKey.trim();
    }
    String remoteAddress = servletRequest == null ? null : servletRequest.getRemoteAddr();
    return accessService.authenticate(rawKey, remoteAddress);
  }

  private static String extractLatestUserMessage(final JsonNode body) {
    if (body == null) {
      return null;
    }
    JsonNode messages = body.get("messages");
    if (messages != null && messages.isArray()) {
      for (int i = messages.size() - 1; i >= 0; i--) {
        JsonNode item = messages.get(i);
        if ("user".equalsIgnoreCase(item.path("role").asText())) {
          JsonNode content = item.get("content");
          if (content != null && content.isTextual()) {
            return content.asText();
          }
          if (content != null && content.isArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonNode part : content) {
              if (part.has("text")) {
                sb.append(part.get("text").asText());
              }
            }
            return sb.toString();
          }
        }
      }
    }
    return textOrNull(body.get("input"));
  }

  private static String textOrNull(final JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    String text = node.asText();
    return text == null || text.isBlank() ? null : text.trim();
  }

  private ResponseEntity<String> openAiError(
      final HttpStatus status, final String type, final String message) {
    ObjectNode root = objectMapper.createObjectNode();
    ObjectNode error = root.putObject("error");
    error.put("message", message == null ? "请求失败" : message);
    error.put("type", type);
    try {
      return ResponseEntity.status(status)
          .contentType(MediaType.APPLICATION_JSON)
          .body(objectMapper.writeValueAsString(root));
    } catch (Exception ex) {
      return ResponseEntity.status(status)
          .contentType(MediaType.APPLICATION_JSON)
          .body("{\"error\":{\"message\":\"请求失败\",\"type\":\"server_error\"}}");
    }
  }

  private long streamingTimeoutMs() {
    Long configured = properties.getStreamingTimeoutMs();
    return configured != null && configured > 0 ? configured : 300_000L;
  }
}
