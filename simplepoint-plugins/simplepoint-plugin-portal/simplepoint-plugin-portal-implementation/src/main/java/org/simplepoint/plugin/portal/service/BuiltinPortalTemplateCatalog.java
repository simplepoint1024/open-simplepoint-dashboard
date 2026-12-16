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
 * Curated enterprise starter templates showcasing V2 standardized portal widgets across executive,
 * sales, R&D delivery, HR/administration, and all-staff daily collaboration scenarios.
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
        "聚焦经营驾驶舱、高层审批工作台、AI 经营问数与企业核心制度公告",
        zhEn(
            "聚焦经营驾驶舱、高层审批工作台、AI 经营问数与企业核心制度公告",
            "Executive cockpit combining analytics, approvals, AI insights, and bulletins"),
        "CrownOutlined",
        "管理决策",
        zhEn("管理决策", "Executive"),
        100,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "集团管理驾驶台", "Executive Workspace",
                    24, 108, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_banner", "content.banner-carousel", "企业要闻与战略宣导",
                    "Executive Highlights", 24, 200, 1, true, MobileDisplayMode.COMPACT, false,
                    mapOf("autoplaySeconds", 6, "height", 190, "slides", List.of(
                        mapOf("slideId", "s1", "title", "2026 年度数字化经营目标冲刺",
                            "subtitle", "实时掌握营收、毛利、项目交付与回款进度",
                            "badge", "战略聚焦", "tone", "PRIMARY", "linkUrl", "/dashboard"))),
                    null),
                widget("w_approval", "workflow.approval-center", "高管审批工作台",
                    "Executive Approvals", 14, 340, 2, true, MobileDisplayMode.FULL, true,
                    mapOf("defaultTab", "pending", "limit", 8, "allowQuickActions", true), 60),
                widget("w_ai", "ai.assistant-entry", "AI 经营参谋", "AI Executive Copilot",
                    10, 340, 3, true, MobileDisplayMode.COMPACT, false,
                    mapOf("placeholder", "询问本月经营指标、风险项目或制度规则...", "quickPrompts",
                        List.of(
                            "汇总本月各部门费用报销与预算执行情况",
                            "梳理即将到期的重点客户商机与回款计划",
                            "查询最新差旅与采购审批权限制度")),
                    null),
                widget("w_ops", "ops.admin-health", "平台运行与风控概览",
                    "Platform Health & Governance", 12, 260, 4, false, MobileDisplayMode.COMPACT,
                    false, mapOf("showScheduler", true, "showErrors", true, "showWorkflow", true),
                    120),
                widget("w_notices", "personal.notifications", "重要通知与系统预警",
                    "Priority Notifications", 12, 260, 5, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6), 60))));
  }

  private static PortalTemplateView salesHubTemplate() {
    return new PortalTemplateView(
        "tpl_sales_hub",
        "portal_sales_hub",
        "营销与客户成功门户",
        zhEn("营销与客户成功门户", "Sales & Customer Success Portal"),
        "集高频商机/报价发起、销售审批、AI 话术助手与客户日程于一体的一线作战台",
        zhEn(
            "集高频商机/报价发起、销售审批、AI 话术助手与客户日程于一体的一线作战台",
            "Frontline sales workbench with quick forms, approvals, AI copilot, and agenda"),
        "RiseOutlined",
        "营销增长",
        zhEn("营销增长", "Sales & CRM"),
        80,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "营销作战工作台", "Sales Workbench",
                    24, 108, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_quick_create", "app.form-quick-create", "高频业务快速发起",
                    "Quick Business Actions", 16, 180, 1, true, MobileDisplayMode.COMPACT, false,
                    mapOf("columns", 4, "items", List.of()), null),
                widget("w_punch", "attendance.quick-punch", "外勤与考勤打卡", "Attendance Punch",
                    8, 180, 2, true, MobileDisplayMode.COMPACT, false,
                    mapOf("showMonthlyStats", true), null),
                widget("w_tabs", "layout.tabs", "协同与业务汇总", "Collaboration & Pipeline Tabs",
                    16, 360, 3, true, MobileDisplayMode.FULL, false,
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
                widget("w_ai", "ai.assistant-entry", "AI 销售赋能助手", "AI Sales Assistant",
                    8, 360, 4, true, MobileDisplayMode.COMPACT, false,
                    mapOf("placeholder", "输入客户行业或痛点，快速生成方案要点...", "quickPrompts",
                        List.of("查询企业级报价折扣审批标准", "整理大客户商务合同常见风险点")),
                    null),
                widget("w_team", "contacts.team-directory", "营销协同通讯录",
                    "Sales Team Directory", 12, 260, 5, true, MobileDisplayMode.COMPACT, false,
                    mapOf("mode", "TEAM", "limit", 10, "showSearch", true), null),
                widget("w_docs", "storage.featured-docs", "销售工具包与标准模板",
                    "Sales Playbooks & Templates", 12, 260, 6, true, MobileDisplayMode.COMPACT,
                    false, mapOf("items", List.of()), null))));
  }

  private static PortalTemplateView rdDeliveryTemplate() {
    return new PortalTemplateView(
        "tpl_rd_delivery",
        "portal_rd_delivery",
        "研发与项目交付门户",
        zhEn("研发与项目交付门户", "R&D & Delivery Portal"),
        "围绕研发排期、工时/请假快捷发起、审批协作与团队通讯录打造的工程效能首页",
        zhEn(
            "围绕研发排期、工时/请假快捷发起、审批协作与团队通讯录打造的工程效能首页",
            "Engineering productivity workspace for delivery milestones, approvals, and team sync"),
        "CodeOutlined",
        "研发交付",
        zhEn("研发交付", "Engineering"),
        80,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "研发与交付中心", "R&D Delivery Hub",
                    24, 108, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_approval", "workflow.approval-center", "研发流程与审批",
                    "Workflow Approvals", 16, 320, 1, true, MobileDisplayMode.FULL, false,
                    mapOf("defaultTab", "pending", "limit", 8, "allowQuickActions", true), 60),
                widget("w_agenda", "personal.schedule-agenda", "我的日程与截止事项",
                    "My Schedule & Deadlines", 8, 320, 2, true, MobileDisplayMode.FULL, false,
                    mapOf("daysAhead", 7, "showTodos", true,
                        "showItems", true, "showCalendar", true), 120),
                widget("w_quick_apps", "platform.quick-apps", "研发常用应用", "Engineering Apps",
                    16, 220, 3, true, MobileDisplayMode.FULL, false,
                    mapOf("recommendedPaths", List.of(), "includePersonalGroups", true), null),
                widget("w_team", "contacts.team-directory", "项目团队成员", "Project Team",
                    8, 220, 4, true, MobileDisplayMode.COMPACT, false,
                    mapOf("mode", "TEAM", "limit", 8, "showSearch", true), null))));
  }

  private static PortalTemplateView hrAdminTemplate() {
    return new PortalTemplateView(
        "tpl_hr_admin",
        "portal_hr_admin",
        "人力与财务协同门户",
        zhEn("人力与财务协同门户", "HR & Finance Operations Portal"),
        "聚焦审批审核、入转调离/报销快捷办理、制度模板发布与全员通讯录检索",
        zhEn(
            "聚焦审批审核、入转调离/报销快捷办理、制度模板发布与全员通讯录检索",
            "Operations portal for HR/Finance approvals, rapid form launch, policy docs, and directory"),
        "TeamOutlined",
        "职能运营",
        zhEn("职能运营", "HR & Finance"),
        80,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "人力与财务运营台",
                    "HR & Finance Operations", 24, 108, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_approval", "workflow.approval-center", "待审核人事与财务单据",
                    "HR & Finance Approvals", 16, 340, 1, true, MobileDisplayMode.FULL, true,
                    mapOf("defaultTab", "pending", "limit", 8, "allowQuickActions", true), 60),
                widget("w_punch", "attendance.quick-punch", "考勤快捷打卡", "Quick Attendance",
                    8, 340, 2, true, MobileDisplayMode.COMPACT, false,
                    mapOf("showMonthlyStats", true), null),
                widget("w_docs", "storage.featured-docs", "公司规章制度与常用表单模板",
                    "Policies & Standard Templates", 12, 260, 3, true, MobileDisplayMode.COMPACT,
                    false, mapOf("items", List.of()), null),
                widget("w_team", "contacts.team-directory", "组织通讯录快查",
                    "Organization Directory", 12, 260, 4, true, MobileDisplayMode.COMPACT, false,
                    mapOf("mode", "ALL", "limit", 12, "showSearch", true), null))));
  }

  private static PortalTemplateView employeeDefaultTemplate() {
    return new PortalTemplateView(
        "tpl_employee_default",
        "portal_employee_default",
        "全员标准协同门户",
        zhEn("全员标准协同门户", "All-Staff Standard Workspace"),
        "面向全体员工的开箱即用门户：考勤打卡、审批工作台、日程待办、企业宣导与常用应用",
        zhEn(
            "面向全体员工的开箱即用门户：考勤打卡、审批工作台、日程待办、企业宣导与常用应用",
            "Ready-to-use all-staff workspace with punch-in, approvals, agenda, news, and quick apps"),
        "HomeOutlined",
        "全员默认",
        zhEn("全员默认", "All Staff"),
        10,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "工作空间欢迎横幅", "Workspace Welcome",
                    24, 108, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_approval", "workflow.approval-center", "我的审批工作台", "My Approvals",
                    16, 320, 1, true, MobileDisplayMode.FULL, false,
                    mapOf("defaultTab", "pending", "limit", 6, "allowQuickActions", true), 60),
                widget("w_punch", "attendance.quick-punch", "考勤快捷打卡", "Quick Attendance",
                    8, 320, 2, true, MobileDisplayMode.COMPACT, false,
                    mapOf("showMonthlyStats", true), null),
                widget("w_quick_apps", "platform.quick-apps", "常用应用与快捷入口", "Quick Apps",
                    16, 220, 3, true, MobileDisplayMode.FULL, false,
                    mapOf("recommendedPaths", List.of(), "includePersonalGroups", true), null),
                widget("w_agenda", "personal.schedule-agenda", "我的日程与待办",
                    "My Schedule & Todos", 8, 220, 4, true, MobileDisplayMode.FULL, false,
                    mapOf("daysAhead", 7, "showTodos", true,
                        "showItems", true, "showCalendar", true), null),
                widget("w_notifications", "personal.notifications", "企业通知与公告",
                    "Notifications & Bulletins", 16, 260, 5, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6), 60),
                widget("w_calendar", "platform.local-context", "工作日历与时钟",
                    "Work Calendar & Clock", 8, 260, 6, false, MobileDisplayMode.COMPACT, false,
                    mapOf(), null))));
  }

  private static PortalTemplateView systemOpsTemplate() {
    return new PortalTemplateView(
        "tpl_system_ops",
        "portal_system_ops",
        "系统运维指挥台",
        zhEn("系统运维指挥台", "System Operations Command Center"),
        "面向系统管理员与 SRE 运维团队：聚合服务运行监控、异常告警、全局调度与基础设施快捷入口",
        zhEn(
            "面向系统管理员与 SRE 运维团队：聚合服务运行监控、异常告警、全局调度与基础设施快捷入口",
            "System ops workbench combining runtime health, error audits, scheduler status, and infrastructure shortcuts"),
        "ControlOutlined",
        "系统运维",
        zhEn("系统运维", "System Ops"),
        100,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "系统运维指挥台",
                    "System Operations Center", 24, 108, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_ops", "ops.admin-health", "运行健康与异常告警",
                    "Runtime Health & Alerts", 16, 280, 1, false, MobileDisplayMode.COMPACT, true,
                    mapOf("showScheduler", true, "showErrors", true, "showWorkflow", false), 60),
                widget("w_links", "platform.quick-links", "核心运维入口", "Core Operations Links",
                    8, 280, 2, true, MobileDisplayMode.COMPACT, false,
                    mapOf("items", List.of(
                        mapOf("title", "系统运维账号", "url", "/system/accounts",
                            "icon", "SafetyCertificateOutlined"),
                        mapOf("title", "错误日志审计", "url", "/monitoring/error-logs",
                            "icon", "WarningOutlined"),
                        mapOf("title", "Redis 缓存管理", "url", "/monitoring/redis",
                            "icon", "DatabaseOutlined"),
                        mapOf("title", "调度任务中心", "url", "/scheduler/jobs",
                            "icon", "ClockCircleOutlined"))),
                    null),
                widget("w_quick_apps", "platform.quick-apps", "系统运维模块", "System Ops Modules",
                    16, 220, 3, true, MobileDisplayMode.FULL, false,
                    mapOf("recommendedPaths", List.of(), "includePersonalGroups", true), null),
                widget("w_notices", "personal.notifications", "系统告警与值班通知",
                    "System Alerts & Notices", 8, 220, 4, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6), 60),
                widget("w_runbook", "content.markdown", "运维应急值班手册", "SRE On-Call Runbook",
                    24, 180, 5, true, MobileDisplayMode.FULL, false,
                    mapOf(
                        "content",
                        "### 变更与值班规范\n"
                            + "- 所有高危变更须在系统工作台完成二次验证与审计留痕\n"
                            + "- 数据引擎及队列告警优先查看**监控审计 -> 错误日志**与**数据引擎健康**",
                        "tone", "INFO"),
                    null))),
        "SYSTEM");
  }

  private static PortalTemplateView platformOpsTemplate() {
    return new PortalTemplateView(
        "tpl_platform_ops",
        "portal_platform_ops",
        "平台运营治理工作台",
        zhEn("平台运营治理工作台", "Platform Governance Workbench"),
        "面向平台运营与账号管理员：聚合租户与套餐治理、授权应用、字典日历与运营公告",
        zhEn(
            "面向平台运营与账号管理员：聚合租户与套餐治理、授权应用、字典日历与运营公告",
            "Platform administration home for tenant/package governance, entitlements, and operations bulletins"),
        "GlobalOutlined",
        "平台运营",
        zhEn("平台运营", "Platform Governance"),
        100,
        new PortalDocument(
            PortalModels.CONTRACT_VERSION,
            PortalLayoutConfig.defaults(),
            List.of(
                widget("w_welcome", "platform.welcome", "平台运营治理工作台",
                    "Platform Governance Center", 24, 108, 0, true, MobileDisplayMode.COMPACT, true,
                    mapOf("showSearch", true), null),
                widget("w_links", "platform.quick-links", "平台治理快捷入口",
                    "Governance Quick Links", 12, 220, 1, true, MobileDisplayMode.COMPACT, false,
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
                    "Platform Work Calendar", 12, 220, 2, false, MobileDisplayMode.COMPACT, false,
                    mapOf(), null),
                widget("w_quick_apps", "platform.quick-apps", "平台运营功能",
                    "Platform Governance Apps", 16, 220, 3, true, MobileDisplayMode.FULL, false,
                    mapOf("recommendedPaths", List.of(), "includePersonalGroups", true), null),
                widget("w_notices", "personal.notifications", "平台通知与动态",
                    "Platform Notifications", 8, 220, 4, true, MobileDisplayMode.FULL, false,
                    mapOf("limit", 6), 60))),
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
