import {
  PORTAL_CONTRACT_VERSION,
  resolvePortalText,
  type CreatePortalCommand,
  type PortalDefinitionView,
  type PortalDesignerMeta,
  type PortalDocument,
  type PortalScopeType,
  type PortalStatus,
  type PortalTemplateView,
  type UpdatePortalCommand,
} from '@simplepoint/components/Portal';

export type StatusFilter = 'ALL' | PortalStatus;

export const STATUS_TONE: Record<PortalStatus, 'success' | 'warning' | 'neutral'> = {
  PUBLISHED: 'success',
  DRAFT: 'warning',
  ARCHIVED: 'neutral',
};

export function defaultStarterDocument(scopeType: PortalScopeType): PortalDocument {
  if (scopeType === 'SYSTEM' || scopeType === 'PLATFORM') {
    const titleZh = scopeType === 'SYSTEM' ? '系统运维工作台' : '平台治理工作台';
    const titleEn = scopeType === 'SYSTEM' ? 'System Operations Workbench' : 'Platform Governance Workbench';
    return {
      contractVersion: PORTAL_CONTRACT_VERSION,
      layout: {columns: 24, rowHeight: 72, gap: 16},
      widgets: [
        {
          instanceId: 'w_welcome_1',
          widgetType: 'platform.welcome',
          widgetVersion: '1',
          title: titleZh,
          titleLocalization: {
            defaultValue: titleZh,
            defaultLocale: 'zh-CN',
            translations: {'zh-CN': titleZh, 'en-US': titleEn},
          },
          subtitle: null,
          subtitleLocalization: null,
          layout: {span: 24, minHeight: 108, order: 0},
          mobile: {visible: true, order: 0, mode: 'COMPACT'},
          locked: true,
          config: {showSearch: true},
        },
        {
          instanceId: 'w_apps_2',
          widgetType: 'platform.quick-apps',
          widgetVersion: '1',
          title: '常用控制台入口',
          titleLocalization: {
            defaultValue: '常用控制台入口',
            defaultLocale: 'zh-CN',
            translations: {'zh-CN': '常用控制台入口', 'en-US': 'Quick Consoles'},
          },
          subtitle: null,
          subtitleLocalization: null,
          layout: {span: 16, minHeight: 220, order: 1},
          mobile: {visible: true, order: 1, mode: 'FULL'},
          locked: false,
          config: {includePersonalGroups: true},
        },
        {
          instanceId: 'w_notify_3',
          widgetType: 'personal.notifications',
          widgetVersion: '1',
          title: '消息通知中心',
          titleLocalization: {
            defaultValue: '消息通知中心',
            defaultLocale: 'zh-CN',
            translations: {'zh-CN': '消息通知中心', 'en-US': 'Notifications'},
          },
          subtitle: null,
          subtitleLocalization: null,
          layout: {span: 8, minHeight: 220, order: 2},
          mobile: {visible: true, order: 2, mode: 'COMPACT'},
          locked: false,
          config: {limit: 6},
        },
      ],
    };
  }
  return {
    contractVersion: PORTAL_CONTRACT_VERSION,
    layout: {columns: 24, rowHeight: 72, gap: 16},
    widgets: [
      {
        instanceId: 'w_welcome_1',
        widgetType: 'platform.welcome',
        widgetVersion: '1',
        title: '工作空间欢迎横幅',
        titleLocalization: {
          defaultValue: '工作空间欢迎横幅',
          defaultLocale: 'zh-CN',
          translations: {'zh-CN': '工作空间欢迎横幅', 'en-US': 'Workspace Welcome'},
        },
        subtitle: null,
        subtitleLocalization: null,
        layout: {span: 24, minHeight: 108, order: 0},
        mobile: {visible: true, order: 0, mode: 'COMPACT'},
        locked: true,
        config: {showSearch: true},
      },
      {
        instanceId: 'w_overview_2',
        widgetType: 'personal.overview',
        widgetVersion: '1',
        title: '我的待办与审批概览',
        titleLocalization: {
          defaultValue: '我的待办与审批概览',
          defaultLocale: 'zh-CN',
          translations: {'zh-CN': '我的待办与审批概览', 'en-US': 'My Approvals & Tasks'},
        },
        subtitle: null,
        subtitleLocalization: null,
        layout: {span: 16, minHeight: 220, order: 1},
        mobile: {visible: true, order: 1, mode: 'FULL'},
        locked: false,
        config: {showTodos: true},
      },
      {
        instanceId: 'w_attendance_3',
        widgetType: 'attendance.quick-punch',
        widgetVersion: '1',
        title: '考勤快捷打卡',
        titleLocalization: {
          defaultValue: '考勤快捷打卡',
          defaultLocale: 'zh-CN',
          translations: {'zh-CN': '考勤快捷打卡', 'en-US': 'Quick Attendance'},
        },
        subtitle: null,
        subtitleLocalization: null,
        layout: {span: 8, minHeight: 220, order: 2},
        mobile: {visible: true, order: 2, mode: 'COMPACT'},
        locked: false,
        config: {showMonthlyStats: true},
      },
    ],
  };
}

export function buildBlankPortalMeta(activeScope: PortalScopeType): PortalDesignerMeta {
  return {
    scopeType: activeScope,
    code: '',
    name: '',
    description: null,
    icon: 'DashboardOutlined',
    priority: 50,
    allowUserCustomization: true,
    showInHomeSwitcher: true,
    effectiveFrom: null,
    effectiveTo: null,
    audience: {scope: 'ALL', roleAuthorities: [], departmentIds: [], includeSubDepartments: true},
  };
}

export function buildTemplatePortalMeta(
  template: PortalTemplateView,
  activeScope: PortalScopeType,
  locale: string,
): PortalDesignerMeta {
  const resolvedName = resolvePortalText(template.nameLocalization, template.name, locale);
  const resolvedDesc = resolvePortalText(
    template.descriptionLocalization,
    template.description ?? '',
    locale,
  );
  return {
    scopeType: activeScope,
    code: template.suggestedCode || '',
    name: resolvedName,
    nameLocalization: template.nameLocalization ?? undefined,
    description: resolvedDesc || null,
    descriptionLocalization: template.descriptionLocalization ?? undefined,
    icon: template.icon || 'DashboardOutlined',
    priority: template.suggestedPriority ?? 50,
    allowUserCustomization: true,
    showInHomeSwitcher: true,
    effectiveFrom: null,
    effectiveTo: null,
    audience: {scope: 'ALL', roleAuthorities: [], departmentIds: [], includeSubDepartments: true},
  };
}

export function buildDefinitionPortalMeta(detail: PortalDefinitionView): PortalDesignerMeta {
  return {
    id: detail.id,
    scopeType: detail.scopeType,
    code: detail.code,
    name: detail.name,
    nameLocalization: detail.nameLocalization,
    description: detail.description,
    descriptionLocalization: detail.descriptionLocalization,
    icon: detail.icon,
    priority: detail.priority,
    allowUserCustomization: detail.allowUserCustomization,
    showInHomeSwitcher: detail.showInHomeSwitcher,
    resourceCode: detail.resourceCode,
    navDirectoryId: detail.navDirectoryId,
    effectiveFrom: detail.effectiveFrom ?? null,
    effectiveTo: detail.effectiveTo ?? null,
    audience: detail.audience,
    version: detail.version,
  };
}

export function buildCreatePortalCommand(
  meta: PortalDesignerMeta,
  document: PortalDocument,
): CreatePortalCommand {
  return {
    code: meta.code.trim(),
    name: meta.name.trim(),
    nameLocalization: meta.nameLocalization,
    description: meta.description,
    descriptionLocalization: meta.descriptionLocalization,
    icon: meta.icon,
    priority: meta.priority,
    audience: meta.audience,
    draftDocument: document,
    allowUserCustomization: meta.allowUserCustomization,
    showInHomeSwitcher: meta.showInHomeSwitcher,
    navDirectoryId: meta.navDirectoryId,
    effectiveFrom: meta.effectiveFrom ?? null,
    effectiveTo: meta.effectiveTo ?? null,
  };
}

export function buildUpdatePortalCommand(
  meta: PortalDesignerMeta,
  document: PortalDocument,
): UpdatePortalCommand {
  return {
    ...buildCreatePortalCommand(meta, document),
    version: meta.version,
  };
}
