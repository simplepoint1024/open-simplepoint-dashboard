package org.simplepoint.plugin.ai.agent.api.initialization;

import java.util.List;
import org.simplepoint.platform.dictionary.DictionaryContribution;
import org.simplepoint.platform.dictionary.DictionaryDeclaration;
import org.simplepoint.platform.dictionary.DictionaryDefinitions;
import org.simplepoint.platform.dictionary.DictionaryItemDeclaration;

/** Domain dictionaries for AI Tools, Skills, Agents, Thinking Effort, and Confirmation Policies. */
public final class AiAgentDictionaries implements DictionaryDefinitions {

  public static final String TOOL_SOURCE = "ai_tool_source";
  public static final String TOOL_RISK = "ai_tool_risk";
  public static final String CONFIRMATION_POLICY = "ai_confirmation_policy";
  public static final String SKILL_CATEGORY = "ai_skill_category";
  public static final String AGENT_STATUS = "ai_agent_status";
  public static final String THINKING_EFFORT = "ai_thinking_effort";

  private static final DictionaryContribution DECLARATION =
      new DictionaryContribution(
          "ai-agent",
          "ai-agent-dictionaries",
          "1",
          360,
          List.of(
              new DictionaryDeclaration(
                  TOOL_SOURCE,
                  "AI 工具来源",
                  "统一工具目录的工具注册来源类型",
                  130,
                  List.of(
                      item("PLATFORM_BUILTIN", "平台内置", "ai.toolSource.PLATFORM_BUILTIN", 10),
                      item("MCP", "MCP 能力", "ai.toolSource.MCP", 20),
                      item("HTTP", "自定义 HTTP", "ai.toolSource.HTTP", 30),
                      item("WORKFLOW", "工作流动作", "ai.toolSource.WORKFLOW", 40),
                      item("APP_ACTION", "应用表单动作", "ai.toolSource.APP_ACTION", 50),
                      item("SANDBOX", "代码沙箱", "ai.toolSource.SANDBOX", 60))),
              new DictionaryDeclaration(
                  TOOL_RISK,
                  "AI 工具风险等级",
                  "工具操作对业务数据的影响级别",
                  131,
                  List.of(
                      item("READ", "只读查询", "ai.toolRisk.READ", 10),
                      item("WRITE", "业务写入", "ai.toolRisk.WRITE", 20),
                      item("DESTRUCTIVE", "高危变更", "ai.toolRisk.DESTRUCTIVE", 30))),
              new DictionaryDeclaration(
                  CONFIRMATION_POLICY,
                  "AI 执行确认策略",
                  "智能体调用该工具时的人机确认策略",
                  132,
                  List.of(
                      item("AUTO", "免确认自动执行", "ai.confirmPolicy.AUTO", 10),
                      item("HITL_CONFIRM", "执行前人工确认", "ai.confirmPolicy.HITL_CONFIRM", 20),
                      item("DENY", "禁止调用", "ai.confirmPolicy.DENY", 30))),
              new DictionaryDeclaration(
                  SKILL_CATEGORY,
                  "AI 技能领域",
                  "技能按平台业务域的分类",
                  133,
                  List.of(
                      item("GENERAL", "通用协作", "ai.skillCategory.GENERAL", 10),
                      item("APP", "应用与表单", "ai.skillCategory.APP", 20),
                      item("DNA", "数据与 SQL", "ai.skillCategory.DNA", 30),
                      item("CONTENT", "制度与内容", "ai.skillCategory.CONTENT", 40),
                      item("WORKFLOW", "审批与流程", "ai.skillCategory.WORKFLOW", 50),
                      item("CUSTOM", "自定义技能", "ai.skillCategory.CUSTOM", 60))),
              new DictionaryDeclaration(
                  AGENT_STATUS,
                  "AI 资源状态",
                  "技能与智能体的生命周期状态",
                  134,
                  List.of(
                      item("DRAFT", "草稿", "ai.agentStatus.DRAFT", 10),
                      item("PUBLISHED", "已发布", "ai.agentStatus.PUBLISHED", 20),
                      item("ARCHIVED", "已归档", "ai.agentStatus.ARCHIVED", 30))),
              new DictionaryDeclaration(
                  THINKING_EFFORT,
                  "思考强度",
                  "用户可切换的模型深度思考推理强度",
                  135,
                  List.of(
                      item("NONE", "关闭思考", "ai.thinkingEffort.NONE", 10),
                      item("LOW", "低强度", "ai.thinkingEffort.LOW", 20),
                      item("MEDIUM", "中强度", "ai.thinkingEffort.MEDIUM", 30),
                      item("HIGH", "高强度", "ai.thinkingEffort.HIGH", 40)))));

  @Override
  public DictionaryContribution declaration() {
    return DECLARATION;
  }

  private static DictionaryItemDeclaration item(
      final String value, final String name, final String i18nKey, final int sort) {
    return new DictionaryItemDeclaration(value, name, i18nKey, null, sort);
  }
}
