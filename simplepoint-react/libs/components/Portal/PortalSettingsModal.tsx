import type {FormValidation, RJSFSchema, UiSchema} from '@rjsf/utils';
import type {LocalizedText as LocalizedTextValue} from '@simplepoint/shared/i18n/localizedText';
import {Alert, Space, Tag, Typography} from 'antd';
import {type Dispatch, type SetStateAction, useEffect, useMemo, useRef, useState} from 'react';
import ResourceDrawer from '../ResourceDrawer';
import type {SFormHandle} from '../SForm';
import SForm from '../SForm/Lazy';
import TableActions from '../Table/Actions';
import {createLocalizedValue} from './model';
import type {PortalDesignerMeta} from './PortalDesigner';
import type {AudienceScope, PortalDefinitionView} from './types';
import type {OrgTreeNode} from './widgetConfigUtils.ts';

export function toPortalDesignerMeta(detail: PortalDefinitionView): PortalDesignerMeta {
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

const PORTAL_CODE_REGEX = /^[a-zA-Z0-9][a-zA-Z0-9_-]{1,63}$/;

interface PortalSettingsFormValues {
  code: string;
  nameLocalization: LocalizedTextValue;
  descriptionLocalization?: LocalizedTextValue;
  priority: number;
  icon?: string;
  allowUserCustomization: boolean;
  showInHomeSwitcher: boolean;
  audienceScope: AudienceScope;
  roleAuthorities: string[];
  departmentIds: string[];
  includeSubDepartments: boolean;
  effectiveFrom?: string;
  effectiveTo?: string;
}

function flattenOrgTreeOptions(
  nodes: readonly OrgTreeNode[],
  depth = 0,
): Array<{const: string; title: string}> {
  const result: Array<{const: string; title: string}> = [];
  const prefix = depth > 0 ? `${'\u3000'.repeat(depth)}└ ` : '';
  for (const node of nodes) {
    result.push({const: node.value, title: `${prefix}${node.title}`});
    if (node.children?.length) {
      result.push(...flattenOrgTreeOptions(node.children, depth + 1));
    }
  }
  return result;
}

function toSettingsFormValues(meta: PortalDesignerMeta, locale: string): PortalSettingsFormValues {
  return {
    code: meta.code ?? '',
    nameLocalization: meta.nameLocalization ?? createLocalizedValue(meta.name ?? '', locale),
    descriptionLocalization:
      meta.descriptionLocalization ?? createLocalizedValue(meta.description ?? '', locale),
    priority: typeof meta.priority === 'number' ? meta.priority : 50,
    icon: meta.icon ?? 'DashboardOutlined',
    allowUserCustomization: Boolean(meta.allowUserCustomization),
    showInHomeSwitcher: meta.showInHomeSwitcher ?? true,
    audienceScope: meta.audience?.scope ?? 'ALL',
    roleAuthorities: [...(meta.audience?.roleAuthorities ?? [])],
    departmentIds: [...(meta.audience?.departmentIds ?? [])],
    includeSubDepartments: meta.audience?.includeSubDepartments ?? true,
    effectiveFrom: meta.effectiveFrom ?? undefined,
    effectiveTo: meta.effectiveTo ?? undefined,
  };
}

export interface PortalSettingsModalProps {
  open: boolean;
  meta: PortalDesignerMeta;
  locale: string;
  isTenantScope: boolean;
  orgTreeData: OrgTreeNode[];
  t: (key: string, fallback?: string) => string;
  onChangeMeta: Dispatch<SetStateAction<PortalDesignerMeta>>;
  onClose: () => void;
}

export function PortalSettingsModal({
  open,
  meta,
  locale,
  isTenantScope,
  orgTreeData,
  t,
  onChangeMeta,
  onClose,
}: PortalSettingsModalProps) {
  const formRef = useRef<SFormHandle>(null);
  const [formData, setFormData] = useState<PortalSettingsFormValues>(() =>
    toSettingsFormValues(meta, locale),
  );
  const wasOpenRef = useRef(false);

  useEffect(() => {
    if (open && !wasOpenRef.current) {
      setFormData(toSettingsFormValues(meta, locale));
    }
    wasOpenRef.current = open;
  }, [open, meta, locale]);

  const isTargeted = isTenantScope && formData.audienceScope === 'TARGETED';

  const departmentOptions = useMemo(() => {
    const flattened = flattenOrgTreeOptions(orgTreeData);
    const seen = new Set(flattened.map(opt => opt.const));
    for (const id of formData.departmentIds) {
      if (id && !seen.has(id)) {
        seen.add(id);
        flattened.push({const: id, title: id});
      }
    }
    return flattened;
  }, [orgTreeData, formData.departmentIds]);

  const schema = useMemo<RJSFSchema>(() => {
    const properties: NonNullable<RJSFSchema['properties']> = {
      code: {
        type: 'string',
        title: t('portal.field.code', '门户编码'),
        minLength: 2,
        maxLength: 64,
      },
      nameLocalization: {
        type: 'object',
        title: t('portal.field.name', '门户名称'),
        'x-localized': {version: 1, maxLength: 120},
        'x-ui': {'ui:field': 'LocalizedText'},
      } as RJSFSchema,
      descriptionLocalization: {
        type: 'object',
        title: t('portal.field.description', '门户说明'),
        'x-localized': {version: 1, maxLength: 500, multiline: true},
        'x-ui': {'ui:field': 'LocalizedText'},
      } as RJSFSchema,
      priority: {
        type: 'integer',
        title: t('portal.field.priority', '展示优先级'),
        description: t(
          'portal.field.priorityHint',
          '数值越大展示优先级越高，匹配多个门户时优先展示高优先级门户',
        ),
        minimum: 0,
        maximum: 10000,
        default: 50,
      },
      icon: {
        type: 'string',
        title: t('portal.field.icon', '图标'),
        maxLength: 64,
      },
      allowUserCustomization: {
        type: 'boolean',
        title: t('portal.field.allowUserCustomization', '允许员工微调非锁定区块'),
        default: true,
      },
      showInHomeSwitcher: {
        type: 'boolean',
        title: t('portal.field.showInHomeSwitcher', '在首页门户切换器中展示'),
        description: t(
          'portal.field.showInHomeSwitcherHint',
          '关闭后可仅通过左侧菜单入口访问，不出现在首页右下角门户切换抽屉中',
        ),
        default: true,
      },
    };

    if (isTenantScope) {
      properties.audienceScope = {
        type: 'string',
        title: t('portal.field.audience', '分发受众'),
        oneOf: [
          {const: 'ALL', title: t('portal.audience.ALL', '全员可见')},
          {const: 'TARGETED', title: t('portal.audience.TARGETED', '定向可见')},
        ],
        default: 'ALL',
      };
      if (isTargeted) {
        properties.roleAuthorities = {
          type: 'array',
          title: t('portal.audience.roles', '目标角色'),
          items: {type: 'string'},
          default: [],
        };
        properties.departmentIds = {
          type: 'array',
          title: t('portal.audience.departments', '目标部门'),
          uniqueItems: true,
          items:
            departmentOptions.length > 0
              ? {type: 'string', oneOf: departmentOptions}
              : {type: 'string'},
          default: [],
        };
        properties.includeSubDepartments = {
          type: 'boolean',
          title: t('portal.audience.includeSubDepartments', '包含子部门成员'),
          default: true,
        };
      }
    }

    properties.effectiveFrom = {
      type: 'string',
      format: 'date-time',
      title: t('portal.field.effectiveFrom', '定时上线时间（可选）'),
    };
    properties.effectiveTo = {
      type: 'string',
      format: 'date-time',
      title: t('portal.field.effectiveTo', '定时下线时间（可选）'),
    };

    return {
      type: 'object',
      required: ['code', 'nameLocalization', 'priority'],
      properties,
    };
  }, [departmentOptions, isTargeted, isTenantScope, t]);

  const uiSchema = useMemo<UiSchema>(
    () => ({
      code: {'ui:placeholder': 'portal_exec'},
      icon: {'ui:widget': 'IconPicker'},
      allowUserCustomization: {'ui:widget': 'Switch'},
      showInHomeSwitcher: {'ui:widget': 'Switch'},
      ...(isTenantScope
        ? {
            audienceScope: {'ui:widget': 'SelectWidget'},
            ...(isTargeted
              ? {
                  roleAuthorities: {
                    'ui:widget': 'RoleSelect',
                    'ui:options': {directory: 'tenant-authorities', multiple: true},
                  },
                  departmentIds: {
                    'ui:widget': 'SelectWidget',
                  },
                  includeSubDepartments: {'ui:widget': 'Switch'},
                }
              : {}),
          }
        : {}),
    }),
    [isTargeted, isTenantScope],
  );

  const customValidate = (
    raw: unknown,
    errors: FormValidation<unknown>,
  ): FormValidation<unknown> => {
    const values = (raw ?? {}) as Partial<PortalSettingsFormValues>;
    const typedErrors = errors as unknown as Record<
      string,
      {addError?: (message: string) => void} | undefined
    >;
    const code = (values.code ?? '').trim();
    if (!code || !PORTAL_CODE_REGEX.test(code)) {
      typedErrors.code?.addError?.(
        t(
          'portal.error.invalidCode',
          '门户编码须为 2-64 位字母、数字、下划线或连字符，且以字母或数字开头',
        ),
      );
    }
    const name = (values.nameLocalization?.defaultValue ?? '').trim();
    if (!name || name.length > 120) {
      typedErrors.nameLocalization?.addError?.(
        t('portal.error.invalidName', '门户名称不能为空且长度不得超过 120 个字符'),
      );
    }
    if (values.effectiveFrom && values.effectiveTo) {
      const start = Date.parse(values.effectiveFrom);
      const end = Date.parse(values.effectiveTo);
      if (Number.isFinite(start) && Number.isFinite(end) && start >= end) {
        typedErrors.effectiveTo?.addError?.(
          t('portal.error.invalidEffectiveWindow', '生效开始时间必须早于失效结束时间'),
        );
      }
    }
    return errors;
  };

  const handleSubmit = (submitted: PortalSettingsFormValues) => {
    const defaultLocale = submitted.nameLocalization?.defaultLocale || locale || 'zh-CN';
    const trimmedName = (submitted.nameLocalization?.defaultValue ?? '').trim();
    const nextNameLoc: LocalizedTextValue = {
      defaultValue: trimmedName,
      defaultLocale,
      translations: {
        ...(submitted.nameLocalization?.translations ?? {}),
        [defaultLocale]: trimmedName,
      },
    };
    const descLocale = submitted.descriptionLocalization?.defaultLocale || locale || 'zh-CN';
    const trimmedDesc = (submitted.descriptionLocalization?.defaultValue ?? '').trim();
    const nextDescLoc: LocalizedTextValue | null = trimmedDesc
      ? {
          defaultValue: trimmedDesc,
          defaultLocale: descLocale,
          translations: {
            ...(submitted.descriptionLocalization?.translations ?? {}),
            [descLocale]: trimmedDesc,
          },
        }
      : null;

    const nextScope: AudienceScope = isTenantScope ? (submitted.audienceScope ?? 'ALL') : meta.audience.scope;
    onChangeMeta(prev => ({
      ...prev,
      code: (submitted.code ?? '').trim(),
      name: trimmedName,
      nameLocalization: nextNameLoc,
      description: trimmedDesc || null,
      descriptionLocalization: nextDescLoc,
      icon: (submitted.icon ?? '').trim() || 'DashboardOutlined',
      priority:
        typeof submitted.priority === 'number' && Number.isFinite(submitted.priority)
          ? Math.max(0, Math.min(10000, Math.trunc(submitted.priority)))
          : 50,
      allowUserCustomization: Boolean(submitted.allowUserCustomization),
      showInHomeSwitcher: Boolean(submitted.showInHomeSwitcher),
      effectiveFrom: submitted.effectiveFrom?.trim() || null,
      effectiveTo: submitted.effectiveTo?.trim() || null,
      audience: isTenantScope
        ? {
            scope: nextScope,
            roleAuthorities:
              nextScope === 'TARGETED'
                ? (submitted.roleAuthorities ?? []).map(String)
                : [],
            departmentIds:
              nextScope === 'TARGETED'
                ? (submitted.departmentIds ?? []).map(String)
                : [],
            includeSubDepartments:
              nextScope === 'TARGETED'
                ? Boolean(submitted.includeSubDepartments)
                : true,
          }
        : prev.audience,
    }));
    onClose();
  };

  return (
    <ResourceDrawer
      rootClassName="sp-portal-settings-drawer"
      placement="right"
      defaultWidth={640}
      minWidth={440}
      title={t('portal.action.settings', '门户属性与受众')}
      open={open}
      onClose={onClose}
      footer={
        <TableActions
          selectedKeys={[]}
          selectedRows={[]}
          buttons={[
            {
              key: 'cancel',
              sort: 1,
              text: t('cancel', '取消'),
              onClick: onClose,
            },
            {
              key: 'apply',
              sort: 2,
              type: 'primary',
              icon: 'CheckOutlined',
              text: t('ok', '确定'),
              onClick: () => {
                formRef.current?.submit();
              },
            },
          ]}
        />
      }
    >
      <div style={{flex: 1, minHeight: 0, overflow: 'auto'}}>
        <Space orientation="vertical" size={12} style={{width: '100%'}}>
          {meta.resourceCode ? (
            <div className="sp-portal-prop-row">
              <Typography.Text type="secondary">
                {t('portal.field.resourceCode', '已注册资源编码')}
              </Typography.Text>
              <Tag color="geekblue" style={{marginInlineEnd: 0}}>
                {meta.resourceCode}
              </Tag>
            </div>
          ) : null}

          {isTargeted ? (
            <Alert
              type="info"
              showIcon
              title={t(
                'portal.audience.rbacHint',
                '定向门户发布后将自动注册为托管资源，可在「角色权限分配」中按角色精准授权；此处配置的角色或部门可作为补充可见条件。',
              )}
            />
          ) : null}

          {open ? (
            <SForm
              key={meta.id ?? 'new-portal-settings'}
              ref={formRef}
              hideSubmit
              i18nNamespaces={['portal', 'common']}
              schema={schema}
              uiSchema={uiSchema}
              formData={formData}
              customValidate={customValidate}
              onChange={event => {
                const next = (event.formData ?? {}) as Partial<PortalSettingsFormValues>;
                setFormData(prev => {
                  const nextScope = next.audienceScope ?? prev.audienceScope;
                  const stayingTargeted = prev.audienceScope === 'TARGETED' && nextScope === 'TARGETED';
                  return {
                    ...prev,
                    ...next,
                    audienceScope: nextScope,
                    roleAuthorities: stayingTargeted
                      ? Array.isArray(next.roleAuthorities)
                        ? next.roleAuthorities.map(String)
                        : []
                      : prev.roleAuthorities,
                    departmentIds: stayingTargeted
                      ? Array.isArray(next.departmentIds)
                        ? next.departmentIds.map(String)
                        : []
                      : prev.departmentIds,
                    includeSubDepartments: stayingTargeted
                      ? Boolean(next.includeSubDepartments)
                      : prev.includeSubDepartments,
                  };
                });
              }}
              onSubmit={event => {
                handleSubmit(event.formData as PortalSettingsFormValues);
              }}
            />
          ) : null}
        </Space>
      </div>
    </ResourceDrawer>
  );
}
