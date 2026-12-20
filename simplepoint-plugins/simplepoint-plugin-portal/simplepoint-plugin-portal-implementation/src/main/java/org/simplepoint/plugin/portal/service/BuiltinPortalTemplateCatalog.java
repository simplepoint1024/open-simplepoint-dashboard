package org.simplepoint.plugin.portal.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.simplepoint.api.locale.LocalizedText;
import org.simplepoint.plugin.portal.api.PortalModels;
import org.simplepoint.plugin.portal.api.PortalModels.MobileDisplayMode;
import org.simplepoint.plugin.portal.api.PortalModels.PortalDocument;
import org.simplepoint.plugin.portal.api.PortalModels.PortalLayoutConfig;
import org.simplepoint.plugin.portal.api.PortalModels.PortalTemplateView;
import org.simplepoint.plugin.portal.api.PortalModels.PortalWidgetInstance;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetLayoutSpec;
import org.simplepoint.plugin.portal.api.PortalModels.WidgetMobileSpec;

/**
 * Curated enterprise starter templates showcasing declarative domain-backed portal widgets across
 * SYSTEM, PLATFORM, TENANT (all-staff, executive, sales, R&D, HR/finance), and PERSONAL scopes.
 */
final class BuiltinPortalTemplateCatalog {

  private static final List<PortalTemplateView> TEMPLATES = buildTemplates();

  private BuiltinPortalTemplateCatalog() {}

  static List<PortalTemplateView> templates() {
    return TEMPLATES;
  }

  static List<PortalTemplateView> templatesForScope(final String scopeType) {
    String effectiveScope = scopeType == null || scopeType.isBlank() ? "TENANT" : scopeType;
    return TEMPLATES.stream()
        .filter(t -> effectiveScope.equalsIgnoreCase(t.scopeType()))
        .toList();
  }

  private static List<PortalTemplateView> buildTemplates() {
    return List.of(
        executiveCockpitTemplate(),
        salesHubTemplate(),
        rdDeliveryTemplate(),
        hrAdminTemplate(),
        employeeDefaultTemplate(),
        systemOpsTemplate(),
        platformOpsTemplate());
  }

  private static PortalTemplateView executiveCockpitTemplate() {
    return new PortalTemplateView(
        "tpl_exec_cockpit",
        "portal_exec_hub",
        "集团高管经营门户",
        zhEn("集团高管经营门户", "Executive Management Portal"),
        "聚焦动态新闻轮播、高层审批工作台、AI 经营智能体、企业通知公告与现行制度速查",
        zhEn(
            "聚焦动态新闻轮播、高层审批工作台、AI 经营智能体、企业通知公告与现行制度速查",
            "Executive cockpit combining dynamic news banner, approvals, AI agent, announcements, and policies"),
        "CrownOutlined",
        "管理决策",
        zhEn("管理决策", "Executive"),
        100,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "集团管理驾驶台", "Executive Workspace",
                    24, 104, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_banner", "content.banner-carousel", "企业要闻与焦点横幅",
                    "Executive Highlights", 24, 200, 1, true, MobileDisplayMode.COMPACT, false,
                    mapOf("sourceMode", "CONTENT_MIXED", "maxDynamicItems", 5, "autoplaySeconds", 6,
                        "height", 196),
                    120),
                widget("w_approval", "workflow.approval-center", "高管审批工作台",
                    "Executive Approvals", 14, 360, 2, true, MobileDisplayMode.FULL, true,
                    mapOf("defaultTab", "pending", "limit", 8, "allowQuickActions", true), 60),
                widget("w_ai_chat", "ai.agent-chat", "AI 经营参谋智能体", "AI Executive Copilot",
                    10, 360, 3, true, MobileDisplayMode.FULL, false,
                    mapOf("agentCode", "global-copilot", "showControls", true,
                        "placeholder", "询问本月经营指标、费用制度或数据洞察...",
                        "quickPrompts", List.of(
                            "检索公司最新差旅与费用报销审批权限制度",
                            "查看当前有权访问的业务应用与核心数据表",
                            "帮我汇总近期已发布的重要通知公告")),
                    null),
                widget("w_announcements", "content.announcements", "重要通知公告",
                    "Company Announcements", 12, 300, 4, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6, "category", "ALL", "unackedOnly", false), 60),
                widget("w_policies", "content.policies", "核心规章制度",
                    "Policies & Regulations", 12, 300, 5, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6, "category", "ALL", "unackedOnly", false), 120),
                widget("w_news", "content.news-feed", "企业新闻动态", "Company News",
                    16, 300, 6, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 4, "channel", "ALL", "headlineOnly", false), 120),
                widget("w_ops", "ops.admin-health", "平台运行与风控概览",
                    "Platform Health & Governance", 8, 300, 7, false, MobileDisplayMode.COMPACT,
                    false, mapOf("showScheduler", true, "showErrors", true, "showWorkflow", true),
                    120))));
  }

  private static PortalTemplateView salesHubTemplate() {
    return new PortalTemplateView(
        "tpl_sales_hub",
        "portal_sales_hub",
        "营销与客户成功门户",
        zhEn("营销与客户成功门户", "Sales & Customer Success Portal"),
        "集审批待办、外勤考勤打卡、AI 业务赋能智能体、企业新闻资讯与团队通讯录于一体的一线作战台",
        zhEn(
            "集审批待办、外勤考勤打卡、AI 业务赋能智能体、企业新闻资讯与团队通讯录于一体的一线作战台",
            "Frontline sales workbench with approvals, punch-in, AI copilot, policies, news, and team directory"),
        "RiseOutlined",
        "营销增长",
        zhEn("营销增长", "Sales & CRM"),
        80,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "营销作战工作台", "Sales Workbench",
                    24, 104, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_banner", "content.banner-carousel", "市场战报与企业动态",
                    "Market Highlights", 24, 190, 1, true, MobileDisplayMode.COMPACT, false,
                    mapOf("sourceMode", "CONTENT_NEWS", "maxDynamicItems", 5, "autoplaySeconds", 6,
                        "height", 190),
                    120),
                widget("w_tabs", "layout.tabs", "协同审批与日程", "Approvals & Agenda",
                    16, 360, 2, true, MobileDisplayMode.FULL, false,
                    mapOf("tabs", List.of(
                        mapOf("tabId", "t_approvals", "title", "我的审批",
                            "icon", "AuditOutlined", "widgetType", "workflow.approval-center",
                            "config", mapOf(
                                "defaultTab", "pending", "limit", 6, "allowQuickActions", true)),
                        mapOf("tabId", "t_agenda", "title", "近期日程",
                            "icon", "CalendarOutlined", "widgetType", "personal.schedule-agenda",
                            "config", mapOf(
                                "daysAhead", 7, "showTodos", true,
                                "showItems", true, "showCalendar", true)))),
                    60),
                widget("w_punch", "attendance.quick-punch", "外勤与考勤打卡", "Attendance Punch",
                    8, 360, 3, true, MobileDisplayMode.COMPACT, false,
                    mapOf("showMonthlyStats", true), null),
                widget("w_ai_chat", "ai.agent-chat", "AI 业务赋能助手", "AI Sales Copilot",
                    12, 340, 4, true, MobileDisplayMode.FULL, false,
                    mapOf("agentCode", "app-copilot", "showControls", true,
                        "placeholder", "查询报价审批规则、商机应用数据或生成跟进建议...",
                        "quickPrompts", List.of(
                            "查询最新费用报销与差旅审批规范",
                            "列出我可用的销售与低代码业务应用")),
                    null),
                widget("w_policies", "content.policies", "商务与财务制度速查",
                    "Commercial & Finance Policies", 12, 340, 5, true, MobileDisplayMode.FULL,
                    false, mapOf("limit", 6, "category", "ALL", "unackedOnly", false), 120),
                widget("w_news", "content.news-feed", "产品与行业资讯", "Product & Industry News",
                    12, 280, 6, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 4, "channel", "ALL", "headlineOnly", false), 120),
                widget("w_team", "contacts.team-directory", "营销协同通讯录",
                    "Sales Team Directory", 12, 280, 7, true, MobileDisplayMode.COMPACT, false,
                    mapOf("mode", "TEAM", "limit", 10, "showSearch", true), null))));
  }

  private static PortalTemplateView rdDeliveryTemplate() {
    return new PortalTemplateView(
        "tpl_rd_delivery",
        "portal_rd_delivery",
        "研发与项目交付门户",
        zhEn("研发与项目交付门户", "R&D & Delivery Portal"),
        "围绕研发流程审批、AI 数据与 SQL 助手、技术公告与团队协作打造的工程效能首页",
        zhEn(
            "围绕研发流程审批、AI 数据与 SQL 助手、技术公告与团队协作打造的工程效能首页",
            "Engineering productivity workspace for approvals, DNA AI copilot, IT bulletins, and team sync"),
        "CodeOutlined",
        "研发交付",
        zhEn("研发交付", "Engineering"),
        80,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "研发与交付中心", "R&D Delivery Hub",
                    24, 104, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_approval", "workflow.approval-center", "研发流程与审批",
                    "Workflow Approvals", 14, 340, 1, true, MobileDisplayMode.FULL, false,
                    mapOf("defaultTab", "pending", "limit", 8, "allowQuickActions", true), 60),
                widget("w_ai_chat", "ai.agent-chat", "AI 数据与工程助手", "AI Engineering Copilot",
                    10, 340, 2, true, MobileDisplayMode.FULL, false,
                    mapOf("agentCode", "dna-copilot", "showControls", true,
                        "placeholder", "查询数据目录、排查 SQL 或检索信息安全制度...",
                        "quickPrompts", List.of(
                            "列出当前可用的 DNA 数据目录与逻辑视图",
                            "查询公司信息安全与研发合规制度")),
                    null),
                widget("w_announcements", "content.announcements", "研发与 IT 通知公告",
                    "R&D & IT Announcements", 12, 280, 3, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6, "category", "ALL", "unackedOnly", false), 60),
                widget("w_agenda", "personal.schedule-agenda", "我的日程与截止事项",
                    "My Schedule & Deadlines", 12, 280, 4, true, MobileDisplayMode.FULL, false,
                    mapOf("daysAhead", 7, "showTodos", true,
                        "showItems", true, "showCalendar", true), 120),
                widget("w_quick_apps", "platform.quick-apps", "研发常用应用", "Engineering Apps",
                    14, 220, 5, true, MobileDisplayMode.FULL, false,
                    mapOf("recommendedPaths", List.of(), "includePersonalGroups", true), null),
                widget("w_team", "contacts.team-directory", "项目团队成员", "Project Team",
                    10, 220, 6, true, MobileDisplayMode.COMPACT, false,
                    mapOf("mode", "TEAM", "limit", 8, "showSearch", true), null))));
  }

  private static PortalTemplateView hrAdminTemplate() {
    return new PortalTemplateView(
        "tpl_hr_admin",
        "portal_hr_admin",
        "人力与财务协同门户",
        zhEn("人力与财务协同门户", "HR & Finance Operations Portal"),
        "聚焦人事/财务单据审批、现行规章制度与公告直连、AI 制度问答助手与全员通讯录快查",
        zhEn(
            "聚焦人事/财务单据审批、现行规章制度与公告直连、AI 制度问答助手与全员通讯录快查",
            "Operations portal for HR/Finance approvals, live policies & announcements, AI policy Q&A, and directory"),
        "TeamOutlined",
        "职能运营",
        zhEn("职能运营", "HR & Finance"),
        80,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "人力与财务运营台",
                    "HR & Finance Operations", 24, 104, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_approval", "workflow.approval-center", "待审核人事与财务单据",
                    "HR & Finance Approvals", 16, 340, 1, true, MobileDisplayMode.FULL, true,
                    mapOf("defaultTab", "pending", "limit", 8, "allowQuickActions", true), 60),
                widget("w_punch", "attendance.quick-punch", "考勤快捷打卡", "Quick Attendance",
                    8, 340, 2, true, MobileDisplayMode.COMPACT, false,
                    mapOf("showMonthlyStats", true), null),
                widget("w_policies", "content.policies", "现行规章制度库",
                    "Effective Policies", 12, 320, 3, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 8, "category", "ALL", "unackedOnly", false), 120),
                widget("w_announcements", "content.announcements", "人事与行政通知公告",
                    "HR & Admin Announcements", 12, 320, 4, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6, "category", "ALL", "unackedOnly", false), 60),
                widget("w_ai_chat", "ai.agent-chat", "AI 制度与合规问答", "AI Policy Q&A",
                    12, 340, 5, true, MobileDisplayMode.FULL, false,
                    mapOf("agentCode", "policy-advisor", "showControls", true,
                        "placeholder", "向 AI 咨询报销标准、年假规定或考勤制度...",
                        "quickPrompts", List.of(
                            "一线城市出差住宿标准与报销时限是多少？",
                            "员工年假天数与调休申请流程怎么规定？")),
                    null),
                widget("w_team", "contacts.team-directory", "组织通讯录快查",
                    "Organization Directory", 12, 340, 6, true, MobileDisplayMode.COMPACT, false,
                    mapOf("mode", "ALL", "limit", 12, "showSearch", true), null))));
  }

  private static PortalTemplateView employeeDefaultTemplate() {
    return new PortalTemplateView(
        "tpl_employee_default",
        "portal_employee_default",
        "全员标准协同门户",
        zhEn("全员标准协同门户", "All-Staff Standard Workspace"),
        "面向全体员工的现代化数字工作台：新闻轮播、考勤审批、企业公告、现行规章制度、AI 助手与常用应用",
        zhEn(
            "面向全体员工的现代化数字工作台：新闻轮播、考勤审批、企业公告、现行规章制度、AI 助手与常用应用",
            "Modern all-staff workspace with news carousel, approvals, punch-in, announcements, policies, AI chat, and quick apps"),
        "HomeOutlined",
        "全员默认",
        zhEn("全员默认", "All Staff"),
        10,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "企业协同工作台", "Enterprise Workspace",
                    24, 104, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_banner", "content.banner-carousel", "企业要闻轮播", "Featured News",
                    24, 200, 1, true, MobileDisplayMode.COMPACT, false,
                    mapOf("sourceMode", "CONTENT_NEWS", "maxDynamicItems", 5, "autoplaySeconds", 6,
                        "height", 200),
                    120),
                widget("w_approval", "workflow.approval-center", "我的审批工作台", "My Approvals",
                    16, 320, 2, true, MobileDisplayMode.FULL, false,
                    mapOf("defaultTab", "pending", "limit", 6, "allowQuickActions", true), 60),
                widget("w_punch", "attendance.quick-punch", "考勤快捷打卡", "Quick Attendance",
                    8, 320, 3, true, MobileDisplayMode.COMPACT, false,
                    mapOf("showMonthlyStats", true), null),
                widget("w_announcements", "content.announcements", "企业通知公告",
                    "Company Announcements", 12, 300, 4, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6, "category", "ALL", "unackedOnly", false), 60),
                widget("w_policies", "content.policies", "规章制度速查",
                    "Policies & Regulations", 12, 300, 5, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6, "category", "ALL", "unackedOnly", false), 120),
                widget("w_news", "content.news-feed", "企业新闻动态", "Company News",
                    12, 340, 6, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 4, "channel", "ALL", "headlineOnly", false), 120),
                widget("w_ai_chat", "ai.agent-chat", "企业 AI 智能助手", "AI Enterprise Copilot",
                    12, 340, 7, true, MobileDisplayMode.FULL, false,
                    mapOf("agentCode", "global-copilot", "showControls", true,
                        "placeholder", "向 AI 提问公司制度、业务数据或日常协作事项...",
                        "quickPrompts", List.of(
                            "查询最新的费用报销与差旅住宿制度",
                            "列出我当前有权访问的业务应用",
                            "汇总近期发布的企业重要通知")),
                    null),
                widget("w_quick_apps", "platform.quick-apps", "常用应用与快捷入口", "Quick Apps",
                    16, 220, 8, true, MobileDisplayMode.FULL, false,
                    mapOf("recommendedPaths", List.of(), "includePersonalGroups", true), null),
                widget("w_agenda", "personal.schedule-agenda", "我的日程与待办",
                    "My Schedule & Todos", 8, 220, 9, true, MobileDisplayMode.FULL, false,
                    mapOf("daysAhead", 7, "showTodos", true,
                        "showItems", true, "showCalendar", true), null))));
  }

  private static PortalTemplateView systemOpsTemplate() {
    return new PortalTemplateView(
        "tpl_system_ops",
        "portal_system_ops",
        "系统运维指挥台",
        zhEn("系统运维指挥台", "System Operations Command Center"),
        "面向系统管理员与 SRE 运维团队：实时聚合微服务健康、消息队列、服务路由、配置变更、异常告警与 AI 运维助手",
        zhEn(
            "面向系统管理员与 SRE 运维团队：实时聚合微服务健康、消息队列、服务路由、配置变更、异常告警与 AI 运维助手",
            "System ops command center with service health, MQ monitor, routes, config changes, alerts, and AI copilot"),
        "ControlOutlined",
        "系统运维",
        zhEn("系统运维", "System Ops"),
        100,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "系统运维指挥台",
                    "System Operations Center", 24, 104, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_infra_services", "infra.service-health", "微服务实例健康",
                    "Service Health", 12, 260, 1, false, MobileDisplayMode.COMPACT, true,
                    mapOf("limit", 12, "onlyDegraded", false), 30),
                widget("w_infra_mq", "infra.mq-overview", "消息队列与 Outbox 事件",
                    "MQ & Outbox Monitor", 12, 260, 2, false, MobileDisplayMode.COMPACT, true,
                    mapOf("showDeadLetters", true), 30),
                widget("w_infra_routes", "infra.service-routes", "服务路由与 RPC 观测",
                    "Service Routes & RPC", 12, 260, 3, false, MobileDisplayMode.COMPACT, false,
                    mapOf("limit", 10), 60),
                widget("w_infra_config", "infra.config-changes", "配置中心近期变更",
                    "Config Center Changes", 12, 260, 4, false, MobileDisplayMode.COMPACT, false,
                    mapOf("limit", 8), 60),
                widget("w_ops", "ops.admin-health", "运行健康与异常告警",
                    "Runtime Health & Alerts", 12, 340, 5, false, MobileDisplayMode.COMPACT, false,
                    mapOf("showScheduler", true, "showErrors", true, "showWorkflow", false), 60),
                widget("w_ai_chat", "ai.agent-chat", "AI 运维与数据助手", "AI Ops & DNA Copilot",
                    12, 340, 6, true, MobileDisplayMode.FULL, false,
                    mapOf("agentCode", "dna-copilot", "showControls", true,
                        "placeholder", "询问系统运行诊断、SQL 分析或运维规范...",
                        "quickPrompts", List.of(
                            "查看当前可用的 DNA 数据源与数据目录",
                            "总结近期系统运维巡检重点事项")),
                    null),
                widget("w_quick_apps", "platform.quick-apps", "系统运维模块", "System Ops Modules",
                    16, 220, 7, true, MobileDisplayMode.FULL, false,
                    mapOf("recommendedPaths", List.of(), "includePersonalGroups", true), null),
                widget("w_notices", "personal.notifications", "系统告警与值班通知",
                    "System Alerts & Notices", 8, 220, 8, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6), 60))),
        "SYSTEM");
  }

  private static PortalTemplateView platformOpsTemplate() {
    return new PortalTemplateView(
        "tpl_platform_ops",
        "portal_platform_ops",
        "平台运营治理工作台",
        zhEn("平台运营治理工作台", "Platform Governance Workbench"),
        "面向平台运营与账号管理员：聚合租户与套餐治理、平台公告与规范制度、动态资讯横幅与 AI 治理助手",
        zhEn(
            "面向平台运营与账号管理员：聚合租户与套餐治理、平台公告与规范制度、动态资讯横幅与 AI 治理助手",
            "Platform administration home for tenant/package governance, announcements, policies, news, and AI copilot"),
        "GlobalOutlined",
        "平台运营",
        zhEn("平台运营", "Platform Governance"),
        100,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "平台运营治理工作台",
                    "Platform Governance Center", 24, 104, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_links", "platform.quick-links", "平台治理快捷入口",
                    "Governance Quick Links", 16, 210, 1, true, MobileDisplayMode.COMPACT, false,
                    mapOf("items", List.of(
                        mapOf("title", "租户管理", "url", "/platform/tenants",
                            "icon", "ApartmentOutlined"),
                        mapOf("title", "套餐管理", "url", "/platform/packages",
                            "icon", "GiftOutlined"),
                        mapOf("title", "授权应用", "url", "/platform/applications",
                            "icon", "AppstoreOutlined"),
                        mapOf("title", "平台账号", "url", "/platform/accounts",
                            "icon", "UserOutlined"))),
                    null),
                widget("w_calendar", "platform.local-context", "平台工作日历与时钟",
                    "Platform Work Calendar", 8, 210, 2, false, MobileDisplayMode.COMPACT, false,
                    mapOf(), null),
                widget("w_announcements", "content.announcements", "平台通知公告",
                    "Platform Announcements", 12, 300, 3, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6, "category", "ALL", "unackedOnly", false), 60),
                widget("w_policies", "content.policies", "平台规范与制度",
                    "Platform Governance Policies", 12, 300, 4, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6, "category", "ALL", "unackedOnly", false), 120),
                widget("w_ai_chat", "ai.agent-chat", "AI 平台运营助手", "AI Governance Copilot",
                    12, 340, 5, true, MobileDisplayMode.FULL, false,
                    mapOf("agentCode", "global-copilot", "showControls", true,
                        "placeholder", "查询平台运营规范、通知制度或租户治理指引...",
                        "quickPrompts", List.of(
                            "查询当前平台已发布的治理制度与规范",
                            "梳理平台近期重要通知公告")),
                    null),
                widget("w_quick_apps", "platform.quick-apps", "平台运营功能",
                    "Platform Governance Apps", 12, 340, 6, true, MobileDisplayMode.FULL, false,
                    mapOf("recommendedPaths", List.of(), "includePersonalGroups", true), null))),
        "PLATFORM");
  }

  private static PortalWidgetInstance widget(
      final String id,
      final String type,
      final String titleZh,
      final String titleEn,
      final int span,
      final int minHeight,
      final int order,
      final boolean mobileVisible,
      final MobileDisplayMode mobileMode,
      final boolean locked,
      final Map<String, Object> config,
      final Integer refreshSeconds) {
    return new PortalWidgetInstance(
        id,
        type,
        "1",
        titleZh,
        zhEn(titleZh, titleEn),
        null,
        null,
        new WidgetLayoutSpec(span, minHeight, order),
        new WidgetMobileSpec(mobileVisible, order, mobileMode),
        locked,
        config,
        null,
        refreshSeconds);
  }

  private static LocalizedText zhEn(final String zh, final String en) {
    return new LocalizedText(zh, "zh-CN", Map.of("zh-CN", zh, "en-US", en));
  }

  private static Map<String, Object> mapOf(final Object... pairs) {
    Map<String, Object> map = new LinkedHashMap<>();
    for (int i = 0; i + 1 < pairs.length; i += 2) {
      map.put(String.valueOf(pairs[i]), pairs[i + 1]);
    }
    return Map.copyOf(map);
  }
}
