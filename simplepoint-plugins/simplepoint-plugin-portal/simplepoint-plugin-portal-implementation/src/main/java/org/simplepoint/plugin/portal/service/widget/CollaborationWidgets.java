package org.simplepoint.plugin.portal.service.widget;

import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.MAX_AI_PROMPTS;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.badConfig;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.stringValue;
import static org.simplepoint.plugin.portal.service.widget.PortalWidgetValidationSupport.validateBoundedInt;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.simplepoint.plugin.portal.api.PortalModels.AuthorityMatch;
import org.simplepoint.plugin.portal.api.PortalModels.ClientType;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetCategory;
import org.simplepoint.plugin.portal.api.declarative.PortalWidget;
import org.simplepoint.plugin.portal.api.declarative.PortalWidgetSpec;
import org.springframework.core.annotation.Order;

/**
 * Declarative {@link PortalWidget} specifications for daily collaboration widgets (welcome banner,
 * approval center, personal overview, quick attendance, schedule agenda, team directory, AI
 * assistant, quick apps, notifications, and local work calendar context).
 */
public final class CollaborationWidgets {

  private static final Set<String> VALID_APPROVAL_TABS =
      Set.of("pending", "started", "copied", "completed");

  private static final Set<String> VALID_DIRECTORY_MODES = Set.of("TEAM", "FAVORITES", "ALL");

  private CollaborationWidgets() {}

  /** Config DTO for {@code platform.welcome}. */
  public static class WelcomeConfig {
    @Order(0)
    @Schema(title = "显示全局搜索入口")
    public boolean showSearch = true;

    @Order(1)
    @Schema(title = "欢迎副标题", maxLength = 240)
    public String greetingSubtitle;
  }

  /** Declarative spec for {@code platform.welcome}. */
  @PortalWidget(
      type = "platform.welcome",
      category = WidgetCategory.COLLABORATION,
      title = "工作空间欢迎横幅",
      titleEn = "Workspace Welcome Banner",
      description = "展示当前工作空间名称、个性化问候语与全局搜索入口",
      descriptionEn = "Displays workspace greeting, subtitle, and quick global search",
      icon = "SmileOutlined",
      order = 0,
      defaultSpan = 24,
      defaultMinHeight = 108,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      scopes = {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      configClass = WelcomeConfig.class)
  public static final class WelcomeWidget implements PortalWidgetSpec<WelcomeConfig> {}

  /** Config DTO for {@code workflow.approval-center}. */
  public static class ApprovalCenterConfig {
    @Order(0)
    @Schema(title = "默认页签", allowableValues = {"pending", "started", "copied", "completed"})
    public String defaultTab = "pending";

    @Order(1)
    @Schema(title = "每页展示条数(1-20)", minimum = "1", maximum = "20")
    public int limit = 6;

    @Order(2)
    @Schema(title = "支持首页快捷审批")
    public boolean allowQuickActions = true;
  }

  /** Declarative spec for {@code workflow.approval-center}. */
  @PortalWidget(
      type = "workflow.approval-center",
      category = WidgetCategory.COLLABORATION,
      title = "审批工作台",
      titleEn = "Approval Workbench",
      description = "页签切换待我审批、我发起的、抄送我的与已办任务，支持首页快捷同意/驳回并跳转流程详情",
      descriptionEn =
          "Tabbed workflow workbench for Pending, Started, Copied, and Completed tasks with inline approve/reject",
      icon = "AuditOutlined",
      order = 1,
      defaultSpan = 16,
      defaultMinHeight = 340,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = true,
      scopes = {"TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {
        "workflow.tasks.handle",
        "workflow.instances.participate",
        "personal.todos.view"
      },
      authorityMatch = AuthorityMatch.ANY,
      dataEndpoint = "/workflow/tasks/pending",
      configClass = ApprovalCenterConfig.class)
  public static final class ApprovalCenterWidget implements PortalWidgetSpec<ApprovalCenterConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final ApprovalCenterConfig config) {
      Map<String, Object> raw = instance.config();
      String defaultTab = stringValue(raw.get("defaultTab"));
      if (defaultTab != null && !VALID_APPROVAL_TABS.contains(defaultTab.toLowerCase(Locale.ROOT))) {
        throw badConfig(
            "PORTAL_APPROVAL_INVALID_TAB",
            "portal.error.approvalInvalidTab",
            "审批工作台默认页签仅支持 pending/started/copied/completed");
      }
      validateBoundedInt(
          raw.get("limit"),
          1,
          20,
          "PORTAL_APPROVAL_INVALID_LIMIT",
          "portal.error.approvalInvalidLimit",
          "审批工作台每页条数须在 1 到 20 之间");
    }
  }

  /** Config DTO for {@code personal.overview}. */
  public static class PersonalOverviewConfig {
    @Order(0)
    @Schema(title = "展示个人待办列表")
    public boolean showTodos = true;
  }

  /** Declarative spec for {@code personal.overview}. */
  @PortalWidget(
      type = "personal.overview",
      category = WidgetCategory.COLLABORATION,
      title = "我的待办与审批概览",
      titleEn = "Approvals & Tasks Overview",
      description = "汇总我的待处理审批、个人待办与近期跟进事项并支持一键跳转",
      descriptionEn = "Summarizes pending workflow approvals, personal todos, and active items",
      icon = "CheckSquareOutlined",
      order = 2,
      defaultSpan = 16,
      defaultMinHeight = 220,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = false,
      scopes = {"TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      dataEndpoint = "/common/personal/todos",
      configClass = PersonalOverviewConfig.class)
  public static final class PersonalOverviewWidget
      implements PortalWidgetSpec<PersonalOverviewConfig> {}

  /** Config DTO for {@code attendance.quick-punch}. */
  public static class QuickPunchConfig {
    @Order(0)
    @Schema(title = "展示本月出勤概览")
    public boolean showMonthlyStats = true;
  }

  /** Declarative spec for {@code attendance.quick-punch}. */
  @PortalWidget(
      type = "attendance.quick-punch",
      category = WidgetCategory.COLLABORATION,
      title = "考勤快捷打卡",
      titleEn = "Quick Attendance Punch",
      description = "展示今日排班班次、实时打卡状态并支持一键上下班打卡",
      descriptionEn = "Shows today's shift and supports one-tap clock-in/out",
      icon = "ClockCircleOutlined",
      order = 3,
      defaultSpan = 8,
      defaultMinHeight = 220,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = false,
      scopes = {"TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {"attendance.my.view"},
      dataEndpoint = "/common/attendance/my/today",
      configClass = QuickPunchConfig.class)
  public static final class AttendanceQuickPunchWidget
      implements PortalWidgetSpec<QuickPunchConfig> {}

  /** Config DTO for {@code personal.schedule-agenda}. */
  public static class ScheduleAgendaConfig {
    @Order(0)
    @Schema(title = "展望天数(1-30)", minimum = "1", maximum = "30")
    public int daysAhead = 7;

    @Order(1)
    @Schema(title = "包含个人待办")
    public boolean showTodos = true;

    @Order(2)
    @Schema(title = "包含个人事项")
    public boolean showItems = true;

    @Order(3)
    @Schema(title = "显示今日班次/节假日")
    public boolean showCalendar = true;
  }

  /** Declarative spec for {@code personal.schedule-agenda}. */
  @PortalWidget(
      type = "personal.schedule-agenda",
      category = WidgetCategory.COLLABORATION,
      title = "我的日程与业务日历",
      titleEn = "My Schedule & Agenda",
      description = "聚合工作日历、个人待办截止日与跟进事项，按时间轴展示近期日程并支持快捷勾选完成",
      descriptionEn =
          "Aggregates work calendar, upcoming todos, and personal items with quick completion",
      icon = "ScheduleOutlined",
      order = 4,
      defaultSpan = 8,
      defaultMinHeight = 280,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = true,
      scopes = {"TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      dataEndpoint = "/common/personal/todos",
      configClass = ScheduleAgendaConfig.class)
  public static final class ScheduleAgendaWidget
      implements PortalWidgetSpec<ScheduleAgendaConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final ScheduleAgendaConfig config) {
      validateBoundedInt(
          instance.config().get("daysAhead"),
          1,
          30,
          "PORTAL_AGENDA_INVALID_DAYS",
          "portal.error.agendaInvalidDays",
          "日程展望天数须在 1 到 30 天之间");
    }
  }

  /** Config DTO for {@code contacts.team-directory}. */
  public static class TeamDirectoryConfig {
    @Order(0)
    @Schema(title = "展示范围", allowableValues = {"TEAM", "FAVORITES", "ALL"})
    public String mode = "TEAM";

    @Order(1)
    @Schema(title = "展示人数(1-30)", minimum = "1", maximum = "30")
    public int limit = 10;

    @Order(2)
    @Schema(title = "显示快速搜索框")
    public boolean showSearch = true;
  }

  /** Declarative spec for {@code contacts.team-directory}. */
  @PortalWidget(
      type = "contacts.team-directory",
      category = WidgetCategory.COLLABORATION,
      title = "我的团队 / 常用联系人",
      titleEn = "Team & Quick Directory",
      description = "快速检索同事、查看团队或常用联系人与联系方式，自动遵循服务端字段脱敏与可见范围",
      descriptionEn =
          "Search colleagues and view team or favorite contacts under server-side field masking",
      icon = "TeamOutlined",
      order = 5,
      defaultSpan = 8,
      defaultMinHeight = 280,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = true,
      scopes = {"TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {"contacts.directory.view", "contacts.favorites.view"},
      authorityMatch = AuthorityMatch.ANY,
      dataEndpoint = "/common/contacts/directory",
      configClass = TeamDirectoryConfig.class)
  public static final class TeamDirectoryWidget implements PortalWidgetSpec<TeamDirectoryConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final TeamDirectoryConfig config) {
      Map<String, Object> raw = instance.config();
      String mode = stringValue(raw.get("mode"));
      if (mode != null && !VALID_DIRECTORY_MODES.contains(mode.toUpperCase(Locale.ROOT))) {
        throw badConfig(
            "PORTAL_DIRECTORY_INVALID_MODE",
            "portal.error.directoryInvalidMode",
            "通讯录组件展示范围仅支持 TEAM、FAVORITES 或 ALL");
      }
      validateBoundedInt(
          raw.get("limit"),
          1,
          30,
          "PORTAL_DIRECTORY_INVALID_LIMIT",
          "portal.error.directoryInvalidLimit",
          "通讯录展示人数须在 1 到 30 之间");
    }
  }

  /** Config DTO for {@code ai.assistant-entry}. */
  public static class AiAssistantConfig {
    @Order(0)
    @Schema(title = "输入框引导语", maxLength = 200)
    public String placeholder = "向企业 AI 助理提问制度规范或业务数据...";

    @Order(1)
    @Schema(title = "默认智能体编码", maxLength = 96)
    public String agentCode = "global-copilot";

    @Order(2)
    @Schema(title = "默认关联知识库")
    public String knowledgeBaseId;

    @Order(3)
    @Schema(title = "快捷提问芯片")
    public List<String> quickPrompts =
        List.of("查询最新差旅与费用报销标准", "帮我梳理本周待办与审批优先级");
  }

  /** Declarative spec for {@code ai.assistant-entry}. */
  @PortalWidget(
      type = "ai.assistant-entry",
      category = WidgetCategory.COLLABORATION,
      title = "AI 智能助理入口",
      titleEn = "AI Copilot Entry",
      description = "在门户首页直接发起制度问答、数据洞察或业务协助，支持按角色配置快捷提问芯片并联动知识库与智能体",
      descriptionEn =
          "Launch enterprise AI assistant with role-curated prompt chips, agent selection, and knowledge base linkage",
      icon = "RobotOutlined",
      order = 6,
      defaultSpan = 8,
      defaultMinHeight = 280,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = true,
      allowMultiple = true,
      scopes = {"SYSTEM", "PLATFORM", "TENANT"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      requiredAuthorities = {
        "ai.assistant.view",
        "ai.workbench.view",
        "ai.workbench.models.view",
        "ai.workbench.knowledge-bases.view"
      },
      authorityMatch = AuthorityMatch.ANY,
      dataEndpoint = "/ai/assistant/agents",
      configClass = AiAssistantConfig.class)
  public static final class AiAssistantEntryWidget implements PortalWidgetSpec<AiAssistantConfig> {
    @Override
    public void validateConfig(
        final PortalWidgetInstance instance, final AiAssistantConfig config) {
      Object rawPrompts = instance.config().get("quickPrompts");
      if (rawPrompts == null) {
        return;
      }
      if (!(rawPrompts instanceof List<?> list)) {
        throw badConfig(
            "PORTAL_AI_PROMPTS_INVALID", "portal.error.aiPromptsInvalid", "快捷提问配置格式无效");
      }
      if (list.size() > MAX_AI_PROMPTS) {
        throw badConfig(
            "PORTAL_AI_PROMPTS_LIMIT", "portal.error.aiPromptsLimit", "AI 快捷提问最多配置 8 条");
      }
      for (Object prompt : list) {
        String text = stringValue(prompt);
        if (text != null && text.codePointCount(0, text.length()) > 200) {
          throw badConfig(
              "PORTAL_AI_PROMPT_TOO_LONG",
              "portal.error.aiPromptTooLong",
              "单条 AI 快捷提问不得超过 200 字符");
        }
      }
    }
  }

  /** Config DTO for {@code platform.quick-apps}. */
  public static class QuickAppsConfig {
    @Order(0)
    @Schema(title = "门户推荐路由列表")
    public List<String> recommendedPaths = List.of();

    @Order(1)
    @Schema(title = "合并员工个人分组")
    public boolean includePersonalGroups = true;
  }

  /** Declarative spec for {@code platform.quick-apps}. */
  @PortalWidget(
      type = "platform.quick-apps",
      category = WidgetCategory.COLLABORATION,
      title = "常用应用与快捷入口",
      titleEn = "Quick Apps & Shortcuts",
      description = "整合门户推荐应用与个人常用应用分组，自动按当前角色可访问路由过滤",
      descriptionEn = "Displays role-filtered recommended apps and personal favorite app groups",
      icon = "AppstoreOutlined",
      order = 7,
      defaultSpan = 16,
      defaultMinHeight = 220,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = false,
      scopes = {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      configClass = QuickAppsConfig.class)
  public static final class QuickAppsWidget implements PortalWidgetSpec<QuickAppsConfig> {}

  /** Config DTO for {@code personal.notifications}. */
  public static class NotificationsConfig {
    @Order(0)
    @Schema(title = "展示条数", minimum = "1", maximum = "20")
    public int limit = 5;
  }

  /** Declarative spec for {@code personal.notifications}. */
  @PortalWidget(
      type = "personal.notifications",
      category = WidgetCategory.COLLABORATION,
      title = "通知与企业公告",
      titleEn = "Notifications & Bulletins",
      description = "展示最新系统通知、审批提醒与未读消息，支持一键全部已读与查看详情",
      descriptionEn = "Shows live inbox notifications with unread count and mark-all-read actions",
      icon = "BellOutlined",
      order = 8,
      defaultSpan = 16,
      defaultMinHeight = 280,
      mobileVisible = true,
      mobileMode = MobileDisplayMode.FULL,
      configurable = true,
      allowMultiple = false,
      scopes = {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE},
      dataEndpoint = "/common/personal/messages",
      configClass = NotificationsConfig.class)
  public static final class NotificationsWidget implements PortalWidgetSpec<NotificationsConfig> {}

  /** Declarative spec for {@code platform.local-context}. */
  @PortalWidget(
      type = "platform.local-context",
      category = WidgetCategory.COLLABORATION,
      title = "工作日历与本地时间",
      titleEn = "Work Calendar & Local Time",
      description = "展示租户工作日历、节假日状态与当前时区时钟",
      descriptionEn = "Displays tenant work calendar, holidays, and current timezone clock",
      icon = "CalendarOutlined",
      order = 9,
      defaultSpan = 8,
      defaultMinHeight = 280,
      mobileVisible = false,
      mobileMode = MobileDisplayMode.COMPACT,
      configurable = false,
      allowMultiple = false,
      scopes = {"SYSTEM", "PLATFORM", "TENANT", "PERSONAL"},
      clients = {ClientType.WEB, ClientType.MOBILE})
  public static final class LocalContextWidget implements PortalWidgetSpec<Void> {}
}
