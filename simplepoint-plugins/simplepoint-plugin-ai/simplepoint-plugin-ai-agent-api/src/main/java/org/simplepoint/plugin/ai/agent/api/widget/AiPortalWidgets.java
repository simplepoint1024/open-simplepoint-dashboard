package org.simplepoint.plugin.ai.agent.api.widget;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import org.simplepoint.plugin.portal.api.PortalModels.AuthorityMatch;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.declarative.PortalWidget;
import org.simplepoint.plugin.portal.api.declarative.PortalWidgetSpec;
import org.springframework.core.annotation.Order;

/** Declarative {@link PortalWidget} specifications contributed by the AI Agent domain. */
public final class AiPortalWidgets {

  public static final String WIDGET_AGENT_CHAT = "ai.agent-chat";

  private AiPortalWidgets() {}

  /** Config DTO for {@code ai.agent-chat}. */
  public static class AgentChatWidgetConfig {
    @Order(0)
    @Schema(title = "绑定智能体编码", maxLength = 96)
    public String agentCode = "global-copilot";

    @Order(1)
    @Schema(title = "输入框引导语", maxLength = 200)
    public String placeholder = "直接与企业智能体对话，支持查制度、查数据、写 SQL 与业务协作...";

    @Order(2)
    @Schema(title = "允许用户切换模型与思考强度")
    public boolean showControls = true;

    @Order(3)
    @Schema(title = "快捷提问列表")
    public List<String> quickPrompts =
        List.of("帮我检索公司最新的费用报销与差旅规章制度", "列出我当前有权访问的业务应用与表单", "查看可用 DNA 数据目录与视图");
  }

  /** Portal widget specification embedding a published enterprise AI agent chat card. */
  @PortalWidget(
      type = WIDGET_AGENT_CHAT,
      version = "1",
      category = WidgetCategory.COLLABORATION,
      title = "AI 智能体对话卡片",
      titleEn = "AI Agent Chat Card",
      description = "在门户页面直接嵌入已发布的企业 AI 智能体，支持流式对话、模型与思考强度切换、工具轨迹与引用溯源",
      descriptionEn =
          "Embeds a published enterprise AI Agent directly on a portal page with streaming chat, model/thinking controls, and citations",
      icon = "RobotOutlined",
      order = 7,
      defaultSpan = 12,
      defaultMinHeight = 400,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = true,
      scopes = {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {
        "ai.assistant.view",
        "ai.workbench.agents.view",
        "ai.workbench.view"
      },
      authorityMatch = AuthorityMatch.ANY,
      dataEndpoint = "/ai/assistant/agents",
      configClass = AgentChatWidgetConfig.class)
  public static final class AgentChatWidget implements PortalWidgetSpec<AgentChatWidgetConfig> {}
}
