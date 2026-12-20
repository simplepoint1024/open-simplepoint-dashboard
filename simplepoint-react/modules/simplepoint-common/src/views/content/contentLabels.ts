import type {StatusTone} from '@simplepoint/components/StatusTag';

export type TranslateFn = (key: string, fallback?: string) => string;

export const ANNOUNCEMENT_CATEGORIES = ['GENERAL', 'URGENT', 'HR', 'FINANCE', 'IT', 'ADMIN'] as const;
export const PRIORITY_OPTIONS = ['LOW', 'NORMAL', 'HIGH', 'URGENT'] as const;
export const AUDIENCE_OPTIONS = ['ALL', 'DEPARTMENT', 'ROLE', 'USER'] as const;
export const POLICY_CATEGORIES = ['HR', 'FINANCE', 'IT_SECURITY', 'COMPLIANCE', 'ADMIN', 'OPERATIONS'] as const;
export const NEWS_CHANNELS = ['COMPANY', 'PRODUCT', 'CULTURE', 'HONOR', 'EVENT', 'INDUSTRY'] as const;

export function isSubmittableStatus(status: string): boolean {
  return status === 'DRAFT' || status === 'REJECTED';
}

export function publishStatusMeta(status: string, t: TranslateFn): {label: string; tone: StatusTone} {
  switch (status) {
    case 'PUBLISHED':
      return {label: t('content.publishStatus.PUBLISHED', '已发布'), tone: 'success'};
    case 'SCHEDULED':
      return {label: t('content.publishStatus.SCHEDULED', '定时待发'), tone: 'processing'};
    case 'IN_APPROVAL':
    case 'PENDING_REVIEW':
      return {label: t('content.publishStatus.IN_APPROVAL', '审批中'), tone: 'warning'};
    case 'REJECTED':
      return {label: t('content.publishStatus.REJECTED', '已驳回'), tone: 'error'};
    case 'ARCHIVED':
      return {label: t('content.publishStatus.ARCHIVED', '已归档'), tone: 'neutral'};
    default:
      return {label: t('content.publishStatus.DRAFT', '草稿'), tone: 'neutral'};
  }
}

export function policyStatusMeta(status: string, t: TranslateFn): {label: string; tone: StatusTone} {
  switch (status) {
    case 'EFFECTIVE':
      return {label: t('content.policyStatus.EFFECTIVE', '现行有效'), tone: 'success'};
    case 'IN_APPROVAL':
    case 'PENDING_REVIEW':
      return {label: t('content.policyStatus.IN_APPROVAL', '审批中'), tone: 'warning'};
    case 'REJECTED':
      return {label: t('content.policyStatus.REJECTED', '已驳回'), tone: 'error'};
    case 'SUPERSEDED':
      return {label: t('content.policyStatus.SUPERSEDED', '已修订替代'), tone: 'neutral'};
    case 'REPEALED':
      return {label: t('content.policyStatus.REPEALED', '已废止'), tone: 'error'};
    default:
      return {label: t('content.policyStatus.DRAFT', '草稿'), tone: 'neutral'};
  }
}

export function knowledgeSyncMeta(status: string, t: TranslateFn): {label: string; tone: StatusTone} {
  switch (status) {
    case 'SYNCED':
      return {label: t('content.knowledgeSync.SYNCED', '已入库'), tone: 'success'};
    case 'FAILED':
      return {label: t('content.knowledgeSync.FAILED', '同步失败'), tone: 'error'};
    case 'REMOVED':
      return {label: t('content.knowledgeSync.REMOVED', '已下架'), tone: 'neutral'};
    default:
      return {label: t('content.knowledgeSync.NOT_SYNCED', '未同步'), tone: 'neutral'};
  }
}

export function priorityMeta(priority: string, t: TranslateFn): {label: string; tone: StatusTone} {
  switch (priority) {
    case 'URGENT':
      return {label: t('content.priority.URGENT', '紧急'), tone: 'error'};
    case 'HIGH':
      return {label: t('content.priority.HIGH', '重要'), tone: 'warning'};
    case 'LOW':
      return {label: t('content.priority.LOW', '普通'), tone: 'neutral'};
    default:
      return {label: t('content.priority.NORMAL', '标准'), tone: 'processing'};
  }
}

export function announcementCategoryLabel(category: string, t: TranslateFn): string {
  const map: Record<string, string> = {
    GENERAL: t('content.announcementCategory.GENERAL', '综合通告'),
    URGENT: t('content.announcementCategory.URGENT', '紧急通知'),
    HR: t('content.announcementCategory.HR', '人事任免'),
    FINANCE: t('content.announcementCategory.FINANCE', '财务通知'),
    IT: t('content.announcementCategory.IT', 'IT 与安全'),
    ADMIN: t('content.announcementCategory.ADMIN', '行政办公'),
  };
  return map[category] ?? category;
}

export function policyCategoryLabel(category: string, t: TranslateFn): string {
  const map: Record<string, string> = {
    HR: t('content.policyCategory.HR', '人事薪酬'),
    FINANCE: t('content.policyCategory.FINANCE', '财务报销'),
    IT_SECURITY: t('content.policyCategory.IT_SECURITY', '信息安全'),
    COMPLIANCE: t('content.policyCategory.COMPLIANCE', '法务合规'),
    ADMIN: t('content.policyCategory.ADMIN', '行政资产'),
    OPERATIONS: t('content.policyCategory.OPERATIONS', '运营规范'),
  };
  return map[category] ?? category;
}

export function newsChannelLabel(channel: string, t: TranslateFn): string {
  const map: Record<string, string> = {
    COMPANY: t('content.newsChannel.COMPANY', '公司要闻'),
    PRODUCT: t('content.newsChannel.PRODUCT', '产品进展'),
    CULTURE: t('content.newsChannel.CULTURE', '团队文化'),
    HONOR: t('content.newsChannel.HONOR', '荣誉喜报'),
    EVENT: t('content.newsChannel.EVENT', '活动预告'),
    INDUSTRY: t('content.newsChannel.INDUSTRY', '行业洞察'),
  };
  return map[channel] ?? channel;
}

export function audienceLabel(audience: string, t: TranslateFn): string {
  const map: Record<string, string> = {
    ALL: t('content.audienceType.ALL', '全体成员'),
    DEPARTMENT: t('content.audienceType.DEPARTMENT', '指定部门'),
    ROLE: t('content.audienceType.ROLE', '指定角色'),
    USER: t('content.audienceType.USER', '指定人员'),
  };
  return map[audience] ?? audience;
}

export function formatRemindFeedback(
  result: {remindedCount: number; totalAudience?: number; alreadyAcknowledgedCount?: number},
  t: TranslateFn,
): string {
  const count = result.remindedCount ?? 0;
  const base = t('content.announcements.reminded', `已向 ${count} 位未签收成员发送提醒`).replace(
    '{count}',
    String(count),
  );
  return typeof result.totalAudience === 'number' && result.totalAudience > 0
    ? `${base}（${result.alreadyAcknowledgedCount ?? 0}/${result.totalAudience}）`
    : base;
}

export function openGlobalAiCopilot(prompt: string, contextTitle?: string) {
  window.dispatchEvent(
    new CustomEvent('sp-open-ai-copilot', {
      detail: {prompt, contextTitle},
    }),
  );
}
