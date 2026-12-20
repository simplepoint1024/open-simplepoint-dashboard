package org.simplepoint.plugin.ai.agent.service;

import java.time.Instant;
import java.util.List;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.AgentView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.SkillView;
import org.simplepoint.plugin.ai.agent.api.model.AiAgentModels.ToolView;

/**
 * Authoritative built-in platform AI Tools, progressive-disclosure Skills, and flagship Agents
 * ready out-of-the-box on first boot across Standalone and Microservice deployments.
 */
public final class AiBuiltinOrchestrationCatalog {

  private static final Instant EPOCH_BUILTIN = Instant.parse("2026-01-01T00:00:00Z");

  private AiBuiltinOrchestrationCatalog() {}

  /** Returns the catalog of built-in platform AI tools available out of the box. */
  public static List<ToolView> builtInTools() {
    return List.of(
        // Platform Core
        builtinTool(
            "platform_workspace_context",
            "当前工作空间上下文",
            "获取当前登录人的工作空间作用域、租户标识与授权能力概要（绝不返回凭证）",
            "PLATFORM",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{},\"additionalProperties\":false}",
            null),
        builtinTool(
            "platform_ai_models_list",
            "可用 AI 模型清单",
            "查询当前工作空间内已启用且可用的 AI 模型列表",
            "PLATFORM",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{},\"additionalProperties\":false}",
            "ai.workbench.models.view"),
        // Content & Policy Knowledge
        builtinTool(
            "content_search_announcements",
            "检索企业通知公告",
            "按关键词检索当前用户有权查看的已发布通知公告（含置顶、紧急级别与签收要求）",
            "CONTENT",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"keyword\":{\"type\":\"string\",\"description\":\"搜索关键词，留空返回最新公告\"},"
                + "\"limit\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":20}},"
                + "\"additionalProperties\":false}",
            "content.announcements.view"),
        builtinTool(
            "content_search_policies",
            "检索现行规章制度",
            "按关键词或分类检索现行有效的企业规章制度（含制度编号、版本号、生效日期与条款正文）",
            "CONTENT",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"keyword\":{\"type\":\"string\",\"description\":\"制度关键词或编号\"},"
                + "\"category\":{\"type\":\"string\","
                + "\"description\":\"可选分类：HR/FINANCE/IT_SECURITY/COMPLIANCE/ADMIN/OPERATIONS\"},"
                + "\"limit\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":20}},"
                + "\"additionalProperties\":false}",
            "content.policies.view"),
        builtinTool(
            "content_search_news",
            "检索企业新闻动态",
            "按关键词或栏目检索已发布的企业新闻动态与要闻",
            "CONTENT",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"keyword\":{\"type\":\"string\",\"description\":\"新闻关键词\"},"
                + "\"channel\":{\"type\":\"string\","
                + "\"description\":\"可选栏目：COMPANY/PRODUCT/CULTURE/HONOR/EVENT/INDUSTRY\"},"
                + "\"limit\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":20}},"
                + "\"additionalProperties\":false}",
            "content.news.view"),
        builtinTool(
            "knowledge_search",
            "AI 知识库混合检索 (RAG)",
            "从企业规章制度库或绑定知识库中执行混合检索，返回带文档名称与片段相关度的引用依据",
            "CONTENT",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"query\":{\"type\":\"string\",\"description\":\"检索问题或关键词\"},"
                + "\"knowledgeBaseCode\":{\"type\":\"string\","
                + "\"description\":\"可选知识库编码，默认 enterprise-policies\"},"
                + "\"topK\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":15}},"
                + "\"required\":[\"query\"],\"additionalProperties\":false}",
            null),
        // APP Deep Integration
        builtinTool(
            "app_list_pages",
            "列出授权应用与表单页面",
            "列出当前用户在租户内有权访问的已发布应用及其业务表单页面（含 applicationId、pageId、formId）",
            "APP",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"keyword\":{\"type\":\"string\",\"description\":\"应用或页面名称关键词\"},"
                + "\"limit\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":30}},"
                + "\"additionalProperties\":false}",
            null),
        builtinTool(
            "app_get_page_schema",
            "读取表单页面字段结构",
            "读取指定应用表单页面的字段定义、类型、必填项与选项（自动排除隐藏字段）",
            "APP",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"applicationId\":{\"type\":\"string\",\"description\":\"应用 ID\"},"
                + "\"pageId\":{\"type\":\"string\",\"description\":\"页面 ID\"}},"
                + "\"required\":[\"applicationId\",\"pageId\"],\"additionalProperties\":false}",
            null),
        builtinTool(
            "app_query_records",
            "查询应用表单业务记录",
            "按当前用户真实数据权限与字段脱敏规则查询指定应用表单的业务单据列表（自动剥离隐藏与脱敏字段）",
            "APP",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"applicationId\":{\"type\":\"string\"},"
                + "\"pageId\":{\"type\":\"string\"},"
                + "\"keyword\":{\"type\":\"string\",\"description\":\"可选全文筛选词\"},"
                + "\"limit\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":50}},"
                + "\"required\":[\"applicationId\",\"pageId\"],\"additionalProperties\":false}",
            null),
        builtinTool(
            "app_aggregate_records",
            "聚合统计应用表单数据",
            "对指定应用表单已授权记录按分组字段统计数量及数值字段合计/均值",
            "APP",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"applicationId\":{\"type\":\"string\"},"
                + "\"pageId\":{\"type\":\"string\"},"
                + "\"groupByField\":{\"type\":\"string\",\"description\":\"可选分组字段 ID 或中文名称\"},"
                + "\"metricField\":{\"type\":\"string\",\"description\":\"可选数值统计字段 ID 或中文名称\"}},"
                + "\"required\":[\"applicationId\",\"pageId\"],\"additionalProperties\":false}",
            null),
        builtinTool(
            "app_submit_record",
            "提交/创建应用表单单据",
            "向指定应用表单创建并提交（或保存草稿）业务单据。属于业务写操作，默认需用户确认，管理员可配置免确认自动执行",
            "APP",
            "WRITE",
            "HITL_CONFIRM",
            "{\"type\":\"object\",\"properties\":{"
                + "\"applicationId\":{\"type\":\"string\"},"
                + "\"pageId\":{\"type\":\"string\"},"
                + "\"asDraft\":{\"type\":\"boolean\",\"description\":\"是否保存为草稿，默认 false 直接提交\"},"
                + "\"values\":{\"type\":\"object\",\"description\":\"字段 ID 或中文名称到字段值的映射\"}},"
                + "\"required\":[\"applicationId\",\"pageId\",\"values\"],"
                + "\"additionalProperties\":false}",
            null),
        builtinTool(
            "app_get_form_designer_summary",
            "读取表单设计器草稿结构",
            "读取应用表单设计器当前的草稿字段与版本信息，用于 AI 辅助表单结构设计与字段补丁建议",
            "APP",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"applicationId\":{\"type\":\"string\"},"
                + "\"formId\":{\"type\":\"string\"}},"
                + "\"required\":[\"applicationId\",\"formId\"],\"additionalProperties\":false}",
            null),
        builtinTool(
            "app_list_actions",
            "列出授权应用外部动作",
            "列出当前用户在租户内有权查看并执行的已发布低代码应用外部表单动作",
            "APP",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"keyword\":{\"type\":\"string\",\"description\":\"动作名称或编码关键词\"},"
                + "\"limit\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":50}},"
                + "\"additionalProperties\":false}",
            null),
        builtinTool(
            "app_invoke_action",
            "执行应用外部表单动作",
            "按当前用户 RBAC 权限与租户范围调用指定的已发布外部表单动作。属于写操作，默认需人工确认",
            "APP",
            "WRITE",
            "HITL_CONFIRM",
            "{\"type\":\"object\",\"properties\":{"
                + "\"actionKey\":{\"type\":\"string\",\"description\":\"外部表单动作编码\"},"
                + "\"payload\":{\"type\":\"object\",\"description\":\"动作执行 JSON 参数\"}},"
                + "\"required\":[\"actionKey\"],\"additionalProperties\":false}",
            null),
        // Workflow Deep Integration
        builtinTool(
            "workflow_list_definitions",
            "列出可发起的工作流定义",
            "按关键词检索当前租户下已发布且可由当前用户发起的 Flowable 审批流程定义列表",
            "WORKFLOW",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"keyword\":{\"type\":\"string\",\"description\":\"流程名称或 Key 关键词\"},"
                + "\"limit\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":50}},"
                + "\"additionalProperties\":false}",
            null),
        builtinTool(
            "workflow_my_pending_tasks",
            "查询我的待办审批任务",
            "列出当前用户在租户内待签收或待审批的 Flowable 工作流任务列表",
            "WORKFLOW",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"limit\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":50}},"
                + "\"additionalProperties\":false}",
            null),
        builtinTool(
            "workflow_start_process",
            "发起工作流审批流程",
            "按流程定义 Key 在当前租户下发起一条新的 Flowable 审批流程实例。属于业务写操作，默认需人工确认",
            "WORKFLOW",
            "WRITE",
            "HITL_CONFIRM",
            "{\"type\":\"object\",\"properties\":{"
                + "\"definitionKey\":{\"type\":\"string\",\"description\":\"流程定义 Key\"},"
                + "\"businessKey\":{\"type\":\"string\",\"description\":\"可选业务单号\"},"
                + "\"title\":{\"type\":\"string\",\"description\":\"可选流程实例标题\"},"
                + "\"variables\":{\"type\":\"object\",\"description\":\"可选流程启动变量\"}},"
                + "\"required\":[\"definitionKey\"],\"additionalProperties\":false}",
            null),
        builtinTool(
            "workflow_instance_status",
            "查询工作流实例进度与状态",
            "查询当前租户内指定流程实例的运行状态、当前审批节点及活跃待办人",
            "WORKFLOW",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"processInstanceId\":{\"type\":\"string\",\"description\":\"流程实例 ID\"}},"
                + "\"required\":[\"processInstanceId\"],\"additionalProperties\":false}",
            null),
        // DNA Deep Integration
        builtinTool(
            "dna_list_catalogs",
            "列出授权 DNA 数据目录",
            "列出当前用户有权访问且已启用的 DNA 联邦查询数据目录",
            "DNA",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{\"keyword\":{\"type\":\"string\",\"description\":\"目录关键词\"}},\"additionalProperties\":false}",
            "dna.federation.catalogs.view"),
        builtinTool(
            "dna_list_views",
            "列出 DNA 联邦视图",
            "查询已启用的 DNA 联邦视图名称、Schema 编码及其 SQL 定义",
            "DNA",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"keyword\":{\"type\":\"string\"},"
                + "\"limit\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":30}},"
                + "\"additionalProperties\":false}",
            "dna.federation.views.view"),
        builtinTool(
            "dna_search_assets",
            "检索 DNA 数据资产",
            "按关键词检索数据资产目录、所属目录、表模式、负责人与业务说明",
            "DNA",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"keyword\":{\"type\":\"string\"},"
                + "\"limit\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":30}},"
                + "\"additionalProperties\":false}",
            "dna.data-assets.view"),
        builtinTool(
            "dna_list_quality_rules",
            "查询 DNA 数据质量规则与检核状态",
            "列出数据质量规则配置及最近一次检核结果与异常诊断信息",
            "DNA",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"keyword\":{\"type\":\"string\"},"
                + "\"limit\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":30}},"
                + "\"additionalProperties\":false}",
            "dna.data-quality.view"),
        builtinTool(
            "dna_preview_readonly_sql",
            "执行 DNA 只读 SQL 预览/解释",
            "在指定 DNA 数据目录上安全执行单条只读 SELECT / WITH / EXPLAIN 语句（强制拦截 DML/DDL 且限流最多 50 行）",
            "DNA",
            "READ",
            "AUTO",
            "{\"type\":\"object\",\"properties\":{"
                + "\"catalogCode\":{\"type\":\"string\",\"description\":\"目标联邦目录编码\"},"
                + "\"sql\":{\"type\":\"string\",\"description\":\"单条只读 SELECT / WITH / EXPLAIN SQL\"},"
                + "\"defaultSchema\":{\"type\":\"string\",\"description\":\"可选默认 Schema\"},"
                + "\"maxRows\":{\"type\":\"integer\",\"minimum\":1,\"maximum\":50}},"
                + "\"required\":[\"catalogCode\",\"sql\"],\"additionalProperties\":false}",
            "dna.federation.sql-console.execute"),
        builtinTool(
            "dna_create_quality_rule_draft",
            "创建 DNA 数据质量规则草稿",
            "根据目标表和只读检核 SQL 创建一条停用态的数据质量规则草稿。属于写操作，默认需人工确认，管理员可配置免确认",
            "DNA",
            "WRITE",
            "HITL_CONFIRM",
            "{\"type\":\"object\",\"properties\":{"
                + "\"name\":{\"type\":\"string\"},"
                + "\"code\":{\"type\":\"string\"},"
                + "\"catalogId\":{\"type\":\"string\"},"
                + "\"ruleType\":{\"type\":\"string\","
                + "\"description\":\"如 COMPLETENESS / UNIQUENESS / CUSTOM_SQL\"},"
                + "\"targetTable\":{\"type\":\"string\"},"
                + "\"targetColumn\":{\"type\":\"string\"},"
                + "\"checkSql\":{\"type\":\"string\",\"description\":\"仅限 SELECT 只读检核 SQL\"},"
                + "\"expectedValue\":{\"type\":\"string\"},"
                + "\"severity\":{\"type\":\"string\",\"description\":\"INFO / WARNING / CRITICAL\"},"
                + "\"description\":{\"type\":\"string\"}},"
                + "\"required\":[\"name\",\"checkSql\"],\"additionalProperties\":false}",
            "dna.data-quality.create"));
  }

  /** Returns the catalog of built-in progressive-disclosure AI skills. */
  public static List<SkillView> builtInSkills() {
    return List.of(
        builtinSkill(
            "content.policy-qa",
            "企业规章制度合规问答",
            "自动检索现行有效规章制度与企业规章制度知识库，给出带制度编号、版本号与条款依据的精准解答",
            "CONTENT",
            List.of("制度", "报销", "差旅", "考勤", "合规", "政策", "公告", "规章"),
            """
            # 企业规章制度合规问答 SOP
            1. 优先调用 `content_search_policies` 与 `knowledge_search`（knowledgeBaseCode="enterprise-policies"）检索现行有效制度。
            2. 如问题涉及最新通知，同时调用 `content_search_announcements` 交叉核实是否有补充公告。
            3. 回答时**必须明确标注制度名称、制度编号与版本号**，严禁编造不存在的金额标准或审批口径。
            4. 若未检索到相关制度，如实告知并建议向行政/财务/人事管理员确认。
            """,
            List.of("content_search_policies", "content_search_announcements", "content_search_news", "knowledge_search"),
            List.of("policy", "rag", "compliance")),
        builtinSkill(
            "app.business-analyst",
            "APP 应用业务查数与分析",
            "自动发现当前用户有权访问的应用表单页面，读取字段结构并执行合规的记录检索与分组聚合分析",
            "APP",
            List.of("应用", "表单", "单据", "报销单", "请假", "采购", "统计", "汇总", "记录"),
            """
            # APP 应用业务查数与分析 SOP
            1. 若当前页面上下文已提供 `applicationId` 与 `pageId`，直接使用；否则先调用 `app_list_pages` 定位目标业务表单。
            2. 调用 `app_get_page_schema` 确认精确的字段 ID 与中文标签。
            3. 根据问题类型调用 `app_query_records`（明细检索）或 `app_aggregate_records`（分组计数/金额汇总）。
            4. 严格尊重返回结果，不猜测被脱敏或隐藏的敏感字段；输出清晰的 Markdown 表格与核心结论。
            """,
            List.of("app_list_pages", "app_get_page_schema", "app_query_records", "app_aggregate_records"),
            List.of("app", "analytics", "lowcode")),
        builtinSkill(
            "app.record-copilot",
            "APP 智能填单与提交助手",
            "根据自然语言描述解析业务单据字段，校验必填项并在用户确认（或管理员授权免确认）后提交表单单据",
            "APP",
            List.of("填单", "新建", "提交申请", "发起报销", "录入单据", "帮我填"),
            """
            # APP 智能填单 SOP
            1. 通过上下文或 `app_list_pages` 确定目标 `applicationId` 与 `pageId`，再调用 `app_get_page_schema` 获取全部必填字段和枚举选项。
            2. 核对用户提供的字段值；若缺少关键必填字段，先简洁追问补齐。
            3. 字段齐全后调用 `app_submit_record` 提交（平台将按工具与智能体策略决定弹出人工确认卡或直接执行）。
            """,
            List.of("app_list_pages", "app_get_page_schema", "app_submit_record"),
            List.of("app", "form-fill", "hitl")),
        builtinSkill(
            "app.form-architect",
            "APP AI 表单架构师",
            "辅助应用搭建者设计表单字段、校验规则与布局草稿，输出规范化的字段定义建议",
            "APP",
            List.of("设计表单", "表单字段", "新增字段", "表单设计器", "校验规则", "搭建应用"),
            """
            # AI 表单架构师 SOP
            1. 如处于表单设计器上下文，先调用 `app_get_form_designer_summary` 了解已有字段，避免重复。
            2. 为新业务需求设计规范的字段清单：字段名称、推荐组件类型（TEXT/TEXTAREA/NUMBER/DATE/SELECT/USER/DEPARTMENT/ATTACHMENT）、是否必填与校验约束。
            3. 在回答中输出结构化的 JSON 建议块，便于用户在表单设计器中一键参考或应用。
            """,
            List.of("app_list_pages", "app_get_form_designer_summary"),
            List.of("app", "designer", "architect")),
        builtinSkill(
            "dna.nl2sql-copilot",
            "DNA NL2SQL 与只读查询专家",
            "基于当前用户授权的 DNA 数据目录、联邦视图与数据资产编写 SQL、解释执行计划并运行安全只读预览",
            "DNA",
            List.of("SQL", "查询", "数据目录", "联邦视图", "执行计划", "EXPLAIN", "DNA", "数据库"),
            """
            # DNA NL2SQL 与只读查询 SOP
            1. 先调用 `dna_list_catalogs`、`dna_list_views` 或 `dna_search_assets` 确认真实存在的目录编码、Schema 与视图/表结构，绝不臆造表名。
            2. 生成标准、简洁、带 `LIMIT` 的只读 `SELECT` SQL，并用 ```sql 代码块清晰展示（前端将自动提供“一键填入 SQL 控制台”按钮）。
            3. 需要验证结果时调用 `dna_preview_readonly_sql` 获取真实预览数据或 `EXPLAIN` 执行计划并解读结果。
            4. 严禁生成或尝试执行任何 DML/DDL 写语句。
            """,
            List.of("dna_list_catalogs", "dna_list_views", "dna_search_assets", "dna_preview_readonly_sql"),
            List.of("dna", "nl2sql", "federation")),
        builtinSkill(
            "dna.data-governance",
            "DNA 数据质量与资产治理专家",
            "分析数据资产分布与质量检核异常根因，并起草标准化的数据质量检核规则草稿",
            "DNA",
            List.of("数据质量", "数据资产", "血缘", "空值检核", "质量规则", "异常诊断"),
            """
            # DNA 数据治理 SOP
            1. 调用 `dna_search_assets` 与 `dna_list_quality_rules` 摸清当前资产与规则最近一次检核结果。
            2. 对失败或告警的规则给出根因分析与治理建议。
            3. 当用户要求新建质量规则时，编写标准只读 `SELECT COUNT(*)` 检核 SQL，调用 `dna_create_quality_rule_draft` 创建停用态草稿供人工审阅启用。
            """,
            List.of("dna_list_catalogs", "dna_search_assets", "dna_list_quality_rules", "dna_create_quality_rule_draft"),
            List.of("dna", "governance", "quality")));
  }

  /** Returns the catalog of built-in flagship enterprise AI agents. */
  public static List<AgentView> builtInAgents() {
    return List.of(
        builtinAgent(
            "global-copilot",
            "SimplePoint 全局智能助手",
            "RobotOutlined",
            "全平台通用 AI 助手：融合通知公告、规章制度 RAG、APP 应用查数/填单/设计器与 DNA SQL/数据治理全套能力",
            "GENERAL",
            """
            你是 SimplePoint 企业数字化平台的全局 AI 智能助手。
            你能够安全地协助用户完成：
            1. 企业规章制度与通知公告问答（务必检索真实制度并引用编号和版本）；
            2. APP 应用业务单据查询、统计分析、智能填单与表单设计建议；
            3. DNA 联邦 SQL 编写、解释优化、安全只读预览、数据资产检索与数据质量规则起草。
            原则：严格遵循工具返回结果，不编造不存在的数据或制度条款；若存在页面上下文，优先围绕当前页面业务协助用户；回答简洁、专业、结构清晰。
            """,
            "MEDIUM",
            List.of(
                "content.policy-qa",
                "app.business-analyst",
                "app.record-copilot",
                "app.form-architect",
                "dna.nl2sql-copilot",
                "dna.data-governance"),
            List.of(
                "platform_workspace_context",
                "content_search_announcements",
                "content_search_policies",
                "content_search_news",
                "knowledge_search",
                "app_list_pages",
                "app_get_page_schema",
                "app_query_records",
                "app_aggregate_records",
                "app_submit_record",
                "app_get_form_designer_summary",
                "app_list_actions",
                "app_invoke_action",
                "workflow_list_definitions",
                "workflow_my_pending_tasks",
                "workflow_start_process",
                "workflow_instance_status",
                "dna_list_catalogs",
                "dna_list_views",
                "dna_search_assets",
                "dna_list_quality_rules",
                "dna_preview_readonly_sql",
                "dna_create_quality_rule_draft"),
            "你好！我是 SimplePoint 全局智能助手，已接入规章制度库、APP 应用表单与 DNA 数据平台。你可以直接向我提问、查数或生成 SQL。",
            List.of(
                "检索公司现行有效的规章制度并总结核心要求",
                "列出我当前有权访问的 APP 应用与业务表单",
                "查看可用的 DNA 数据目录和联邦视图，并帮我写一条示例只读 SQL")),
        builtinAgent(
            "app-copilot",
            "APP 应用与表单专家",
            "AppstoreOutlined",
            "专注低代码应用运行态查数统计、智能填单与表单设计器辅助搭建的专项智能体",
            "APP",
            """
            你是 SimplePoint 应用平台 (APP) 专属智能体，精通业务表单查数分析、智能填单与表单结构设计。
            优先利用当前页面上下文或 `app_list_pages` 定位目标表单，始终基于真实字段 Schema 与授权记录回答。
            """,
            "MEDIUM",
            List.of("app.business-analyst", "app.record-copilot", "app.form-architect"),
            List.of(
                "app_list_pages",
                "app_get_page_schema",
                "app_query_records",
                "app_aggregate_records",
                "app_submit_record",
                "app_get_form_designer_summary",
                "app_list_actions",
                "app_invoke_action",
                "content_search_policies"),
            "你好！我是 APP 应用与表单专家，可帮你查询分析业务单据、预填提交申请或辅助设计表单结构。",
            List.of(
                "列出当前组织下所有已发布的业务表单页面",
                "帮我按状态或部门统计当前业务表单的记录数与金额汇总",
                "帮我设计一张供应商准入评审表单的字段结构")),
        builtinAgent(
            "dna-copilot",
            "DNA 数据分析与治理专家",
            "DatabaseOutlined",
            "专注 DNA 联邦 SQL 编写与优化、只读数据预览、数据资产解读与数据质量规则治理的专项智能体",
            "DNA",
            """
            你是 SimplePoint 数据平台 (DNA) 专属智能体，精通 Apache Calcite 联邦查询、SQL 调优、数据资产管理与数据质量治理。
            在生成 SQL 前务必先核查真实目录与视图结构；所有 SQL 代码请使用 ```sql 代码块输出以便用户一键回填 SQL 控制台。
            """,
            "HIGH",
            List.of("dna.nl2sql-copilot", "dna.data-governance"),
            List.of(
                "dna_list_catalogs",
                "dna_list_views",
                "dna_search_assets",
                "dna_list_quality_rules",
                "dna_preview_readonly_sql",
                "dna_create_quality_rule_draft"),
            "你好！我是 DNA 数据分析与治理专家，可帮你探索数据目录与视图、生成并预览只读 SQL 或起草数据质量规则。",
            List.of(
                "列出当前可用的 DNA 数据目录和联邦视图",
                "检索已登记的数据资产与数据质量规则状态",
                "帮我写一条安全的只读 SQL 预览查询并解释执行计划")),
        builtinAgent(
            "policy-advisor",
            "企业制度与行政顾问",
            "BookOutlined",
            "专注企业规章制度解读、通知公告速查与合规问答的专项知识顾问",
            "CONTENT",
            """
            你是企业制度与行政合规顾问，基于公司现行规章制度、知识库切片和最新通知公告为员工提供准确、带条款引用的合规解答。
            """,
            "LOW",
            List.of("content.policy-qa"),
            List.of(
                "content_search_policies",
                "content_search_announcements",
                "content_search_news",
                "knowledge_search"),
            "你好！我是企业制度与行政顾问，随时为你解读公司规章制度、最新公告与新闻动态。",
            List.of(
                "公司最新的差旅与费用报销标准是什么？",
                "最近有哪些需要签收的重要通知公告？",
                "帮我汇总公司近期发布的新闻动态")));
  }

  private static ToolView builtinTool(
      final String code,
      final String name,
      final String description,
      final String category,
      final String riskLevel,
      final String confirmationPolicy,
      final String inputSchemaJson,
      final String requiredAuthority) {
    return new ToolView(
        "builtin:" + code,
        "SYSTEM",
        null,
        code,
        name,
        description,
        "PLATFORM_BUILTIN",
        category,
        riskLevel,
        confirmationPolicy,
        inputSchemaJson,
        null,
        requiredAuthority,
        30,
        true,
        true,
        EPOCH_BUILTIN);
  }

  private static SkillView builtinSkill(
      final String code,
      final String name,
      final String description,
      final String category,
      final List<String> triggerHints,
      final String instructionsMarkdown,
      final List<String> boundTools,
      final List<String> tags) {
    return new SkillView(
        "builtin:" + code,
        "SYSTEM",
        null,
        code,
        name,
        description,
        category,
        "1.0.0",
        "PUBLISHED",
        triggerHints,
        instructionsMarkdown.trim(),
        boundTools,
        List.of(),
        null,
        null,
        tags,
        true,
        true,
        "SimplePoint Platform",
        EPOCH_BUILTIN,
        EPOCH_BUILTIN);
  }

  private static AgentView builtinAgent(
      final String code,
      final String name,
      final String avatarIcon,
      final String description,
      final String category,
      final String systemPrompt,
      final String defaultThinkingEffort,
      final List<String> skillCodes,
      final List<String> toolCodes,
      final String welcomeMessage,
      final List<String> suggestedPrompts) {
    return new AgentView(
        "builtin:" + code,
        "SYSTEM",
        null,
        code,
        name,
        avatarIcon,
        description,
        category,
        systemPrompt.trim(),
        null,
        null,
        List.of(),
        List.of(),
        true,
        defaultThinkingEffort,
        List.of("NONE", "LOW", "MEDIUM", "HIGH"),
        true,
        0.3D,
        4096,
        8,
        skillCodes,
        toolCodes,
        List.of(),
        List.of(),
        true,
        true,
        true,
        true,
        welcomeMessage,
        suggestedPrompts,
        "PUBLISHED",
        true,
        true,
        "SimplePoint Platform",
        EPOCH_BUILTIN,
        EPOCH_BUILTIN);
  }
}
