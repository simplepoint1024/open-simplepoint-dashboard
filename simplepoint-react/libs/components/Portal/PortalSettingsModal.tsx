import {Alert, Input, InputNumber, Modal, Segmented, Space, Switch, Tag, TreeSelect, Typography} from 'antd';
import type {Dispatch, SetStateAction} from 'react';
import LocalizedText, {type LanguageOption} from '../LocalizedText';
import RoleSelect from '../RoleSelect';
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

const DEFAULT_LANGUAGES: LanguageOption[] = [
  {code: 'zh-CN', name: '简体中文'},
  {code: 'en-US', name: 'English'},
];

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
  const nameLoc = meta.nameLocalization ?? createLocalizedValue(meta.name, locale);
  const descLoc = meta.descriptionLocalization ?? createLocalizedValue(meta.description ?? '', locale);

  return (
    <Modal
      title={t('portal.action.settings', '门户属性与受众设置')}
      open={open}
      width={620}
      onOk={onClose}
      onCancel={onClose}
      okText={t('ok', '确定')}
      cancelText={t('cancel', '取消')}
    >
      <div className="sp-portal-prop-section">
        <div className="sp-portal-prop-field">
          <span className="sp-portal-prop-label">{t('portal.field.code', '门户编码')} *</span>
          <Input
            value={meta.code}
            maxLength={64}
            placeholder="如 portal_exec、portal_sales（租户内唯一）"
            onChange={e => onChangeMeta(prev => ({...prev, code: e.target.value}))}
          />
        </div>

        <div className="sp-portal-prop-field">
          <span className="sp-portal-prop-label">{t('portal.field.name', '门户名称')} *</span>
          <LocalizedText
            value={nameLoc}
            locale={locale}
            languages={DEFAULT_LANGUAGES}
            maxLength={120}
            onChange={next =>
              onChangeMeta(prev => ({
                ...prev,
                name: next.defaultValue,
                nameLocalization: next,
              }))
            }
          />
        </div>

        <div className="sp-portal-prop-field">
          <span className="sp-portal-prop-label">{t('portal.field.description', '门户说明')}</span>
          <LocalizedText
            value={descLoc}
            locale={locale}
            languages={DEFAULT_LANGUAGES}
            maxLength={500}
            multiline
            onChange={next =>
              onChangeMeta(prev => ({
                ...prev,
                description: next.defaultValue || null,
                descriptionLocalization: next.defaultValue ? next : null,
              }))
            }
          />
        </div>

        <Space size={16} wrap>
          <div className="sp-portal-prop-field" style={{minWidth: 180}}>
            <span className="sp-portal-prop-label">{t('portal.field.priority', '展示优先级 (0-10000)')}</span>
            <InputNumber
              min={0}
              max={10000}
              value={meta.priority}
              style={{width: '100%'}}
              onChange={val => onChangeMeta(prev => ({...prev, priority: typeof val === 'number' ? val : 50}))}
            />
          </div>
          <div className="sp-portal-prop-field" style={{minWidth: 180}}>
            <span className="sp-portal-prop-label">{t('portal.field.icon', '图标标识')}</span>
            <Input
              value={meta.icon ?? ''}
              placeholder="DashboardOutlined"
              onChange={e => onChangeMeta(prev => ({...prev, icon: e.target.value}))}
            />
          </div>
        </Space>
        <Typography.Text type="secondary" style={{fontSize: 12}}>
          {t('portal.field.priorityHint', '数值越大展示优先级越高；匹配多个门户时优先展示高优先级门户，并支持用户在首页切换。')}
        </Typography.Text>

        <div className="sp-portal-prop-row">
          <span className="sp-portal-prop-label">
            {t('portal.field.allowUserCustomization', '允许员工微调非锁定区块')}
          </span>
          <Switch
            checked={meta.allowUserCustomization}
            onChange={allowUserCustomization =>
              onChangeMeta(prev => ({...prev, allowUserCustomization}))
            }
          />
        </div>

        <div className="sp-portal-prop-row">
          <div>
            <span className="sp-portal-prop-label">
              {t('portal.field.showInHomeSwitcher', '在首页门户切换器中展示')}
            </span>
            <Typography.Text type="secondary" style={{display: 'block', fontSize: 12}}>
              {t(
                'portal.field.showInHomeSwitcherHint',
                '关闭后可仅通过左侧菜单入口访问，不出现在首页右下角门户切换抽屉中',
              )}
            </Typography.Text>
          </div>
          <Switch
            checked={meta.showInHomeSwitcher ?? true}
            onChange={showInHomeSwitcher =>
              onChangeMeta(prev => ({...prev, showInHomeSwitcher}))
            }
          />
        </div>

        {meta.resourceCode && (
          <div className="sp-portal-prop-row">
            <span className="sp-portal-prop-label">
              {t('portal.field.resourceCode', '已注册资源编码')}
            </span>
            <Tag color="geekblue" style={{marginInlineEnd: 0}}>
              {meta.resourceCode}
            </Tag>
          </div>
        )}

        {isTenantScope && (
          <>
            <div className="sp-portal-prop-field">
              <span className="sp-portal-prop-label">{t('portal.field.audience', '分发受众范围')}</span>
              <Segmented
                block
                value={meta.audience.scope}
                options={[
                  {value: 'ALL', label: t('portal.audience.ALL', '全员默认可见')},
                  {value: 'TARGETED', label: t('portal.audience.TARGETED', '按角色资源 / 部门定向发布')},
                ]}
                onChange={val =>
                  onChangeMeta(prev => ({
                    ...prev,
                    audience: {...prev.audience, scope: val as AudienceScope},
                  }))
                }
              />
            </div>

            {meta.audience.scope === 'TARGETED' && (
              <>
                <Alert
                  type="info"
                  showIcon
                  title={t(
                    'portal.audience.rbacHint',
                    '定向门户发布后将自动注册为托管资源，可在「角色权限分配」中按角色精准授权；此处配置的角色或部门可作为补充可见条件。',
                  )}
                />
                <div className="sp-portal-prop-field">
                  <span className="sp-portal-prop-label">{t('portal.audience.roles', '补充目标角色（可选）')}</span>
                  <RoleSelect
                    directory="tenant-authorities"
                    multiple
                    allowClear
                    value={meta.audience.roleAuthorities}
                    onChange={vals =>
                      onChangeMeta(prev => ({
                        ...prev,
                        audience: {
                          ...prev.audience,
                          roleAuthorities: Array.isArray(vals) ? vals.map(String) : [],
                        },
                      }))
                    }
                  />
                </div>

                <div className="sp-portal-prop-field">
                  <span className="sp-portal-prop-label">{t('portal.audience.departments', '目标部门（可选）')}</span>
                  <TreeSelect
                    multiple
                    allowClear
                    treeCheckable
                    treeDefaultExpandAll
                    showCheckedStrategy={TreeSelect.SHOW_PARENT}
                    placeholder="选择可见部门组织"
                    treeData={orgTreeData}
                    value={meta.audience.departmentIds}
                    onChange={vals =>
                      onChangeMeta(prev => ({
                        ...prev,
                        audience: {
                          ...prev.audience,
                          departmentIds: Array.isArray(vals) ? vals.map(String) : [],
                        },
                      }))
                    }
                  />
                </div>

                <div className="sp-portal-prop-row">
                  <span className="sp-portal-prop-label">
                    {t('portal.audience.includeSubDepartments', '包含所选部门的下级子部门成员')}
                  </span>
                  <Switch
                    checked={meta.audience.includeSubDepartments}
                    onChange={includeSubDepartments =>
                      onChangeMeta(prev => ({
                        ...prev,
                        audience: {...prev.audience, includeSubDepartments},
                      }))
                    }
                  />
                </div>
              </>
            )}
          </>
        )}

        <Space size={16} wrap>
          <div className="sp-portal-prop-field" style={{minWidth: 240, flex: 1}}>
            <span className="sp-portal-prop-label">{t('portal.field.effectiveFrom', '定时上线时间（可选，ISO/UTC）')}</span>
            <Input
              value={meta.effectiveFrom ?? ''}
              placeholder="2026-12-16T00:00:00Z"
              onChange={e => onChangeMeta(prev => ({...prev, effectiveFrom: e.target.value.trim() || null}))}
            />
          </div>
          <div className="sp-portal-prop-field" style={{minWidth: 240, flex: 1}}>
            <span className="sp-portal-prop-label">{t('portal.field.effectiveTo', '定时下线时间（可选，ISO/UTC）')}</span>
            <Input
              value={meta.effectiveTo ?? ''}
              placeholder="2027-01-01T00:00:00Z"
              onChange={e => onChangeMeta(prev => ({...prev, effectiveTo: e.target.value.trim() || null}))}
            />
          </div>
        </Space>
      </div>
    </Modal>
  );
}
