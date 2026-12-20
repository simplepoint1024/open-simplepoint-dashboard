type TranslateFn = (key: string, fallback?: string) => string;

export function toolSourceLabel(t: TranslateFn, value?: string | null): string {
  switch (value) {
    case 'PLATFORM_BUILTIN':
    case 'BUILTIN':
      return t('ai.tools.source.BUILTIN', '平台内置');
    case 'MCP':
      return t('ai.tools.source.MCP', 'MCP 能力');
    case 'HTTP':
      return t('ai.tools.source.HTTP', '自定义 HTTP');
    case 'WORKFLOW':
      return t('ai.tools.source.WORKFLOW', '工作流触发');
    case 'APP_ACTION':
      return t('ai.tools.source.APP_ACTION', '应用外部动作');
    case 'SANDBOX':
      return t('ai.tools.source.SANDBOX', '沙箱工作负载');
    default:
      return value || '-';
  }
}

export function toolRiskLabel(t: TranslateFn, value?: string | null): string {
  switch (value) {
    case 'READ':
      return t('ai.tools.risk.READ', '只读');
    case 'WRITE':
      return t('ai.tools.risk.WRITE', '写入');
    case 'DESTRUCTIVE':
    case 'HIGH_RISK':
      return t('ai.tools.risk.HIGH_RISK', '高危');
    default:
      return value || '-';
  }
}

export function toolPolicyLabel(t: TranslateFn, value?: string | null): string {
  switch (value) {
    case 'AUTO':
      return t('ai.tools.policy.AUTO', '免确认自动执行');
    case 'HITL_CONFIRM':
      return t('ai.tools.policy.HITL_CONFIRM', '人工确认后执行');
    case 'DENY':
      return t('ai.tools.policy.DENY', '禁止执行');
    default:
      return value || '-';
  }
}

export function skillCategoryLabel(t: TranslateFn, value?: string | null): string {
  switch (value) {
    case 'GENERAL':
      return t('ai.skills.category.GENERAL', '通用协作');
    case 'CONTENT':
      return t('ai.skills.category.CONTENT', '内容与制度');
    case 'APP':
      return t('ai.skills.category.APP', '低代码应用');
    case 'DNA':
      return t('ai.skills.category.DNA', '数据与 SQL');
    case 'FINANCE':
      return t('ai.skills.category.FINANCE', '财务核算');
    case 'HR':
      return t('ai.skills.category.HR', '人力办公');
    default:
      return value || '-';
  }
}

export function agentStatusLabel(t: TranslateFn, value?: string | null): string {
  switch (value) {
    case 'DRAFT':
      return t('ai.agents.status.DRAFT', '草稿');
    case 'PUBLISHED':
      return t('ai.agents.status.PUBLISHED', '已发布');
    case 'ARCHIVED':
      return t('ai.agents.status.ARCHIVED', '已归档');
    default:
      return value || '-';
  }
}

export function thinkingEffortLabel(t: TranslateFn, value?: string | null): string {
  switch (value) {
    case 'NONE':
      return t('ai.agents.thinking.NONE', '关闭思考');
    case 'LOW':
      return t('ai.agents.thinking.LOW', '轻量思考');
    case 'MEDIUM':
      return t('ai.agents.thinking.MEDIUM', '标准思考');
    case 'HIGH':
      return t('ai.agents.thinking.HIGH', '深度思考');
    default:
      return value || '-';
  }
}
