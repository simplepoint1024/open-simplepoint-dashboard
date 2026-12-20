package org.simplepoint.plugin.ai.agent.api.model;

import io.swagger.v3.oas.annotations.extensions.Extension;
import io.swagger.v3.oas.annotations.extensions.ExtensionProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.jspecify.annotations.Nullable;
import org.simplepoint.api.schema.DictionaryField;
import org.simplepoint.core.annotation.ButtonDeclaration;
import org.simplepoint.core.annotation.ButtonDeclarations;
import org.simplepoint.core.constants.Icons;
import org.simplepoint.core.constants.PublicButtonKeys;
import org.simplepoint.core.query.QueryField;
import org.simplepoint.core.query.TablePagination;
import org.simplepoint.core.query.TableQuery;
import org.simplepoint.plugin.ai.agent.api.initialization.AiAgentDictionaries;
import org.springframework.core.annotation.Order;

/** DTOs, commands, streaming events, and table schema views for Tools, Skills, Agents, and Chat. */
public final class AiAgentModels {

  private AiAgentModels() {}

  /** Generic paginated result envelope for AI workbench list endpoints. */
  public record AiPageView<T>(
      List<T> content, int number, int size, long totalElements, int totalPages) {}

  /** Caller capability summary governing create, edit, manage, delete, and execute actions. */
  public record AiWorkbenchCapabilitiesView(
      String scopeType,
      @Nullable String tenantId,
      boolean canCreate,
      boolean canEdit,
      boolean canManage,
      boolean canDelete,
      boolean canExecute) {}

  // ==================== Tools ====================

  /** Command payload for creating or updating a custom AI tool definition. */
  public record ToolSaveCommand(
      String code,
      String name,
      @Nullable String description,
      @Nullable String sourceType,
      @Nullable String category,
      @Nullable String riskLevel,
      @Nullable String confirmationPolicy,
      @Nullable String inputSchemaJson,
      @Nullable String executionConfigJson,
      @Nullable String requiredAuthority,
      @Nullable Integer timeoutSeconds,
      @Nullable Boolean enabled) {}

  /** Partial patch payload for updating a tool's confirmation policy or enabled status. */
  public record ToolPolicyPatchCommand(
      @Nullable String confirmationPolicy, @Nullable Boolean enabled) {}

  /** Table and detail view of a registered AI tool definition. */
  @ButtonDeclarations({
    @ButtonDeclaration(
        title = PublicButtonKeys.ADD_TITLE,
        key = PublicButtonKeys.ADD_KEY,
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = 0,
        authority = "ai.workbench.tools.manage"),
    @ButtonDeclaration(
        title = PublicButtonKeys.EDIT_TITLE,
        key = PublicButtonKeys.EDIT_KEY,
        color = "orange",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "ai.workbench.tools.manage"),
    @ButtonDeclaration(
        title = PublicButtonKeys.DELETE_TITLE,
        key = PublicButtonKeys.DELETE_KEY,
        color = "danger",
        icon = Icons.MINUS_CIRCLE,
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 10,
        danger = true,
        authority = "ai.workbench.tools.manage")
  })
  @TableQuery(
      value = {
        @QueryField("code"),
        @QueryField("name"),
        @QueryField("sourceType"),
        @QueryField("category"),
        @QueryField("riskLevel"),
        @QueryField("confirmationPolicy"),
        @QueryField("enabled")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  @Schema(title = "i18n:ai.tools.entity.title")
  public record ToolView(
      @Schema(hidden = true) String id,
      @Schema(hidden = true) String scopeType,
      @Schema(hidden = true) @Nullable String tenantId,
      @Order(0)
          @Schema(
              title = "i18n:ai.tools.field.code",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(1)
          @Schema(
              title = "i18n:ai.tools.field.name",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Schema(hidden = true) @Nullable String description,
      @Order(2)
          @DictionaryField(AiAgentDictionaries.TOOL_SOURCE)
          @Schema(
              title = "i18n:ai.tools.field.sourceType",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String sourceType,
      @Order(3)
          @Schema(
              title = "i18n:ai.tools.field.category",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String category,
      @Order(4)
          @DictionaryField(AiAgentDictionaries.TOOL_RISK)
          @Schema(
              title = "i18n:ai.tools.field.riskLevel",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String riskLevel,
      @Order(5)
          @DictionaryField(AiAgentDictionaries.CONFIRMATION_POLICY)
          @Schema(
              title = "i18n:ai.tools.field.confirmationPolicy",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String confirmationPolicy,
      @Schema(hidden = true) String inputSchemaJson,
      @Schema(hidden = true) @Nullable String executionConfigJson,
      @Schema(hidden = true) @Nullable String requiredAuthority,
      @Schema(hidden = true) int timeoutSeconds,
      @Order(6)
          @Schema(
              title = "i18n:ai.tools.field.enabled",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean enabled,
      @Schema(hidden = true) boolean builtin,
      @Schema(hidden = true) @Nullable Instant updatedAt) {}

  // ==================== Skills ====================

  /** Command payload for creating or updating an AI skill definition. */
  public record SkillSaveCommand(
      @Nullable String code,
      String name,
      @Nullable String description,
      @Nullable String category,
      @Nullable String skillVersion,
      @Nullable String status,
      @Nullable List<String> triggerHints,
      String instructionsMarkdown,
      @Nullable List<String> boundToolCodes,
      @Nullable List<String> boundKnowledgeBaseIds,
      @Nullable String inputSchemaJson,
      @Nullable String outputSchemaJson,
      @Nullable List<String> tags,
      @Nullable Boolean enabled) {}

  /** Command payload for importing a skill definition from standard {@code SKILL.md} text. */
  public record SkillImportMarkdownCommand(String markdown, @Nullable Boolean overwriteExisting) {}

  /** Exported {@code SKILL.md} filename and markdown document content. */
  public record SkillMarkdownExportView(String fileName, String markdown) {}

  /** Table and detail view of an AI skill definition. */
  @ButtonDeclarations({
    @ButtonDeclaration(
        title = PublicButtonKeys.ADD_TITLE,
        key = PublicButtonKeys.ADD_KEY,
        icon = Icons.PLUS_CIRCLE,
        sort = 0,
        argumentMinSize = 0,
        argumentMaxSize = 0,
        authority = "ai.workbench.skills.manage"),
    @ButtonDeclaration(
        title = "i18n:ai.skills.button.importMd",
        key = "importMd",
        icon = "UploadOutlined",
        sort = 1,
        argumentMinSize = 0,
        argumentMaxSize = 0,
        authority = "ai.workbench.skills.manage"),
    @ButtonDeclaration(
        title = PublicButtonKeys.EDIT_TITLE,
        key = PublicButtonKeys.EDIT_KEY,
        color = "orange",
        icon = Icons.EDIT,
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "ai.workbench.skills.manage"),
    @ButtonDeclaration(
        title = "i18n:ai.skills.button.exportMd",
        key = "exportMd",
        icon = "DownloadOutlined",
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "ai.workbench.skills.view"),
    @ButtonDeclaration(
        title = PublicButtonKeys.DELETE_TITLE,
        key = PublicButtonKeys.DELETE_KEY,
        color = "danger",
        icon = Icons.MINUS_CIRCLE,
        sort = 4,
        argumentMinSize = 1,
        argumentMaxSize = 10,
        danger = true,
        authority = "ai.workbench.skills.manage")
  })
  @TableQuery(
      value = {
        @QueryField("code"),
        @QueryField("name"),
        @QueryField("category"),
        @QueryField("skillVersion"),
        @QueryField("status"),
        @QueryField("enabled"),
        @QueryField("createdAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  @Schema(title = "i18n:ai.skills.entity.title")
  public record SkillView(
      @Schema(hidden = true) String id,
      @Schema(hidden = true) String scopeType,
      @Schema(hidden = true) @Nullable String tenantId,
      @Order(0)
          @Schema(
              title = "i18n:ai.skills.field.code",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(1)
          @Schema(
              title = "i18n:ai.skills.field.name",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Schema(hidden = true) @Nullable String description,
      @Order(2)
          @DictionaryField(AiAgentDictionaries.SKILL_CATEGORY)
          @Schema(
              title = "i18n:ai.skills.field.category",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String category,
      @Order(3)
          @Schema(
              title = "i18n:ai.skills.field.version",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String skillVersion,
      @Order(4)
          @DictionaryField(AiAgentDictionaries.AGENT_STATUS)
          @Schema(
              title = "i18n:ai.skills.field.status",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String status,
      @Schema(hidden = true) List<String> triggerHints,
      @Schema(hidden = true) String instructionsMarkdown,
      @Schema(hidden = true) List<String> boundToolCodes,
      @Schema(hidden = true) List<String> boundKnowledgeBaseIds,
      @Schema(hidden = true) @Nullable String inputSchemaJson,
      @Schema(hidden = true) @Nullable String outputSchemaJson,
      @Schema(hidden = true) List<String> tags,
      @Order(5)
          @Schema(
              title = "i18n:ai.skills.field.enabled",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean enabled,
      @Schema(hidden = true) boolean builtin,
      @Schema(hidden = true) @Nullable String createdByName,
      @Order(6)
          @Schema(
              title = "i18n:ai.skills.field.createdAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt,
      @Schema(hidden = true) Instant updatedAt) {}

  // ==================== Agents ====================

  /** Selectable chat model option exposed for agent configuration and runtime switching. */
  public record AgentModelOption(
      String id, String modelId, String displayName, String modelType, String scopeType) {}

  /** Command payload for creating or updating an AI agent definition. */
  public record AgentSaveCommand(
      @Nullable String code,
      String name,
      @Nullable String avatarIcon,
      @Nullable String description,
      @Nullable String category,
      String systemPrompt,
      @Nullable String defaultModelId,
      @Nullable List<String> allowedModelIds,
      @Nullable Boolean allowUserModelSwitch,
      @Nullable String defaultThinkingEffort,
      @Nullable List<String> allowedThinkingEfforts,
      @Nullable Boolean allowUserThinkingSwitch,
      @Nullable Double temperature,
      @Nullable Integer maxOutputTokens,
      @Nullable Integer maxToolSteps,
      @Nullable List<String> skillCodes,
      @Nullable List<String> toolCodes,
      @Nullable List<String> autoExecuteToolCodes,
      @Nullable List<String> knowledgeBaseIds,
      @Nullable Boolean memoryEnabled,
      @Nullable Boolean publishToGlobalCopilot,
      @Nullable Boolean publishToPortalWidget,
      @Nullable Boolean publishToApi,
      @Nullable String welcomeMessage,
      @Nullable List<String> suggestedPrompts,
      @Nullable String status,
      @Nullable Boolean enabled) {}

  /** Table and detail view of an AI agent definition. */
  @ButtonDeclarations({
    @ButtonDeclaration(
        title = PublicButtonKeys.EDIT_TITLE,
        key = PublicButtonKeys.EDIT_KEY,
        color = "orange",
        icon = Icons.EDIT,
        sort = 1,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "ai.workbench.agents.manage"),
    @ButtonDeclaration(
        title = "i18n:ai.agents.button.chat",
        key = "chat",
        color = "blue",
        icon = "MessageOutlined",
        sort = 2,
        argumentMinSize = 1,
        argumentMaxSize = 1,
        authority = "ai.workbench.agents.view"),
    @ButtonDeclaration(
        title = PublicButtonKeys.DELETE_TITLE,
        key = PublicButtonKeys.DELETE_KEY,
        color = "danger",
        icon = Icons.MINUS_CIRCLE,
        sort = 3,
        argumentMinSize = 1,
        argumentMaxSize = 10,
        danger = true,
        authority = "ai.workbench.agents.manage")
  })
  @TableQuery(
      value = {
        @QueryField("code"),
        @QueryField("name"),
        @QueryField("category"),
        @QueryField("defaultThinkingEffort"),
        @QueryField("status"),
        @QueryField("enabled"),
        @QueryField("createdAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  @Schema(title = "i18n:ai.agents.entity.title")
  public record AgentView(
      @Schema(hidden = true) String id,
      @Schema(hidden = true) String scopeType,
      @Schema(hidden = true) @Nullable String tenantId,
      @Order(0)
          @Schema(
              title = "i18n:ai.agents.field.code",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String code,
      @Order(1)
          @Schema(
              title = "i18n:ai.agents.field.name",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String name,
      @Schema(hidden = true) @Nullable String avatarIcon,
      @Schema(hidden = true) @Nullable String description,
      @Order(2)
          @DictionaryField(AiAgentDictionaries.SKILL_CATEGORY)
          @Schema(
              title = "i18n:ai.agents.field.category",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String category,
      @Schema(hidden = true) String systemPrompt,
      @Schema(hidden = true) @Nullable String defaultModelId,
      @Order(3)
          @Schema(
              title = "i18n:ai.agents.field.defaultModelName",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String defaultModelName,
      @Schema(hidden = true) List<String> allowedModelIds,
      @Schema(hidden = true) List<AgentModelOption> availableModels,
      @Schema(hidden = true) boolean allowUserModelSwitch,
      @Order(4)
          @DictionaryField(AiAgentDictionaries.THINKING_EFFORT)
          @Schema(
              title = "i18n:ai.agents.field.defaultThinkingEffort",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String defaultThinkingEffort,
      @Schema(hidden = true) List<String> allowedThinkingEfforts,
      @Schema(hidden = true) boolean allowUserThinkingSwitch,
      @Schema(hidden = true) @Nullable Double temperature,
      @Schema(hidden = true) @Nullable Integer maxOutputTokens,
      @Schema(hidden = true) int maxToolSteps,
      @Schema(hidden = true) List<String> skillCodes,
      @Schema(hidden = true) List<String> toolCodes,
      @Schema(hidden = true) List<String> autoExecuteToolCodes,
      @Schema(hidden = true) List<String> knowledgeBaseIds,
      @Schema(hidden = true) boolean memoryEnabled,
      @Schema(hidden = true) boolean publishToGlobalCopilot,
      @Schema(hidden = true) boolean publishToPortalWidget,
      @Schema(hidden = true) boolean publishToApi,
      @Schema(hidden = true) @Nullable String welcomeMessage,
      @Schema(hidden = true) List<String> suggestedPrompts,
      @Order(5)
          @DictionaryField(AiAgentDictionaries.AGENT_STATUS)
          @Schema(
              title = "i18n:ai.agents.field.status",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String status,
      @Order(6)
          @Schema(
              title = "i18n:ai.agents.field.enabled",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          boolean enabled,
      @Schema(hidden = true) boolean builtin,
      @Schema(hidden = true) @Nullable String createdByName,
      @Order(7)
          @Schema(
              title = "i18n:ai.agents.field.createdAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant createdAt,
      @Schema(hidden = true) Instant updatedAt) {}

  // ==================== Assistant Chat, Traces, HITL, Memory ====================

  /** Live page context forwarded by Host Copilot & APP/DNA micro-frontends. */
  public record PageContextPayload(
      @Nullable String domain,
      @Nullable String route,
      @Nullable String title,
      @Nullable String entityType,
      @Nullable String entityId,
      @Nullable String applicationId,
      @Nullable String pageId,
      @Nullable String formId,
      @Nullable String catalogCode,
      @Nullable String sqlText,
      @Nullable Map<String, Object> extra) {}

  /** Multimodal image or document attachment accompanying a user chat turn. */
  public record ChatAttachment(
      @Nullable String objectId,
      @Nullable String fileName,
      @Nullable String mimeType,
      @Nullable Long size,
      @Nullable String kind,
      @Nullable String base64Data) {}

  /** Persisted attachment metadata stored on a user message without inline binary payloads. */
  public record MessageAttachmentMeta(
      @Nullable String objectId,
      String fileName,
      @Nullable String mimeType,
      @Nullable Long size,
      String kind) {}

  /** Command payload for sending a user message turn to the AI assistant runtime. */
  public record AssistantChatCommand(
      @Nullable String conversationId,
      @Nullable String agentCode,
      @Nullable String modelDefinitionId,
      @Nullable String thinkingEffort,
      String message,
      @Nullable PageContextPayload pageContext,
      @Nullable List<String> extraKnowledgeBaseIds,
      @Nullable List<ChatAttachment> attachments) {

    /** Backward-compatible constructor omitting multimodal attachments. */
    public AssistantChatCommand(
        final @Nullable String conversationId,
        final @Nullable String agentCode,
        final @Nullable String modelDefinitionId,
        final @Nullable String thinkingEffort,
        final String message,
        final @Nullable PageContextPayload pageContext,
        final @Nullable List<String> extraKnowledgeBaseIds) {
      this(
          conversationId,
          agentCode,
          modelDefinitionId,
          thinkingEffort,
          message,
          pageContext,
          extraKnowledgeBaseIds,
          null);
    }
  }

  /** Command payload recording a user's approval or rejection of a pending tool action. */
  public record PendingActionDecisionCommand(String decision, @Nullable String modifiedArgumentsJson) {}

  /** Trace record describing a single tool invocation executed during an assistant turn. */
  public record ToolTraceItem(
      String toolCode,
      String toolName,
      String riskLevel,
      String status,
      String argumentsJson,
      @Nullable String resultPreview,
      long durationMillis) {}

  /** Grounding citation pointing to a knowledge snippet or business source referenced by an answer. */
  public record CitationItem(
      String sourceType,
      String title,
      @Nullable String snippet,
      @Nullable String linkUrl) {}

  /** Structured UI action emitted by an assistant turn for the host client to execute. */
  public record ClientActionItem(
      String actionType,
      String label,
      Map<String, Object> payload) {}

  /** View of a human-in-the-loop tool invocation awaiting or recording user confirmation. */
  public record PendingToolActionView(
      String id,
      String conversationId,
      String toolCode,
      String toolName,
      String riskLevel,
      String argumentsJson,
      @Nullable String previewSummary,
      String status,
      @Nullable String resultJson,
      Instant createdAt,
      @Nullable Instant decidedAt) {}

  /** View of a persisted user or assistant message within a conversation. */
  public record ConversationMessageView(
      String id,
      String conversationId,
      String role,
      @Nullable String content,
      @Nullable String reasoningContent,
      @Nullable String modelId,
      @Nullable String thinkingEffort,
      List<ToolTraceItem> toolTraces,
      List<CitationItem> citations,
      List<ClientActionItem> clientActions,
      @Nullable PendingToolActionView pendingAction,
      @Nullable Integer inputTokens,
      @Nullable Integer outputTokens,
      @Nullable Long durationMillis,
      Instant createdAt,
      List<MessageAttachmentMeta> attachments) {

    /** Backward-compatible constructor omitting attachment metadata. */
    public ConversationMessageView(
        final String id,
        final String conversationId,
        final String role,
        final @Nullable String content,
        final @Nullable String reasoningContent,
        final @Nullable String modelId,
        final @Nullable String thinkingEffort,
        final List<ToolTraceItem> toolTraces,
        final List<CitationItem> citations,
        final List<ClientActionItem> clientActions,
        final @Nullable PendingToolActionView pendingAction,
        final @Nullable Integer inputTokens,
        final @Nullable Integer outputTokens,
        final @Nullable Long durationMillis,
        final Instant createdAt) {
      this(
          id,
          conversationId,
          role,
          content,
          reasoningContent,
          modelId,
          thinkingEffort,
          toolTraces,
          citations,
          clientActions,
          pendingAction,
          inputTokens,
          outputTokens,
          durationMillis,
          createdAt,
          List.of());
    }
  }

  /** Table summary view of an AI assistant conversation. */
  @TableQuery(
      value = {
        @QueryField("title"),
        @QueryField("agentCode"),
        @QueryField("agentName"),
        @QueryField("userName"),
        @QueryField("thinkingEffort"),
        @QueryField("lastMessageAt")
      },
      maxPageSize = TablePagination.MAX_PAGE_SIZE)
  @Schema(title = "i18n:ai.conversations.entity.title")
  public record ConversationSummaryView(
      @Schema(hidden = true) String id,
      @Order(0)
          @Schema(
              title = "i18n:ai.conversations.field.title",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String title,
      @Schema(hidden = true) String agentId,
      @Schema(hidden = true) String agentCode,
      @Order(1)
          @Schema(
              title = "i18n:ai.conversations.field.agentName",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          String agentName,
      @Order(2)
          @Schema(
              title = "i18n:ai.conversations.field.userName",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String userName,
      @Schema(hidden = true) @Nullable String selectedModelId,
      @Order(3)
          @DictionaryField(AiAgentDictionaries.THINKING_EFFORT)
          @Schema(
              title = "i18n:ai.conversations.field.thinkingEffort",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          @Nullable String thinkingEffort,
      @Order(4)
          @Schema(
              title = "i18n:ai.conversations.field.messageCount",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          int messageCount,
      @Order(5)
          @Schema(
              title = "i18n:ai.conversations.field.totalTokens",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          long totalTokens,
      @Order(6)
          @Schema(
              title = "i18n:ai.conversations.field.lastMessageAt",
              extensions =
                  @Extension(
                      name = "x-ui",
                      properties = @ExtensionProperty(name = "x-list-visible", value = "true")))
          Instant lastMessageAt,
      @Schema(hidden = true) Instant createdAt) {}

  /** Detailed view combining conversation summary metadata and ordered message history. */
  public record ConversationDetailView(
      ConversationSummaryView conversation, List<ConversationMessageView> messages) {}

  /** Synchronous result of a completed assistant chat or action-decision turn. */
  public record AssistantTurnResult(
      ConversationSummaryView conversation, ConversationMessageView assistantMessage) {}

  /** Server-sent event payload emitted while streaming an assistant chat turn. */
  public record AssistantStreamEvent(
      String type,
      @Nullable String conversationId,
      @Nullable String messageId,
      @Nullable String delta,
      @Nullable ToolTraceItem toolTrace,
      @Nullable PendingToolActionView pendingAction,
      @Nullable CitationItem citation,
      @Nullable ClientActionItem clientAction,
      @Nullable AssistantTurnResult result,
      @Nullable String errorMessage) {}

  /** View of a persisted per-user memory preference entry. */
  public record UserMemoryView(
      String id,
      @Nullable String agentId,
      String memoryKey,
      String memoryValue,
      Instant updatedAt) {}

  /** Command payload for saving or updating a user memory entry. */
  public record UserMemorySaveCommand(@Nullable String agentId, String memoryKey, String memoryValue) {}
}
