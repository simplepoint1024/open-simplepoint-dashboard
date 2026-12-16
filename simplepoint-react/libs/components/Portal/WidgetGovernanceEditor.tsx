import {Input, Select, Switch, TreeSelect, Typography} from 'antd';
import {useMemo} from 'react';
import RoleSelect from '../RoleSelect';
import type {
  PortalAudienceOrgOptionView,
  PortalWidgetInstance,
  PortalWidgetVisibility,
} from './types';
import {buildOrgTree, normalizeWidgetVisibility} from './widgetConfigUtils.ts';

/** Per-widget visibility (role / department / effective schedule) + auto-refresh editor. */
export function WidgetGovernanceEditor({
  widget,
  organizations,
  disabled,
  onUpdate,
}: {
  widget: PortalWidgetInstance;
  organizations: readonly PortalAudienceOrgOptionView[];
  disabled?: boolean;
  onUpdate: (instanceId: string, patch: Partial<PortalWidgetInstance>) => void;
}) {
  const vis: PortalWidgetVisibility = widget.visibility ?? {
    roleAuthorities: [],
    departmentIds: [],
    includeSubDepartments: true,
    effectiveFrom: null,
    effectiveTo: null,
  };

  const orgTreeData = useMemo(() => buildOrgTree(organizations), [organizations]);

  const updateVisibility = (patch: Partial<PortalWidgetVisibility>) => {
    const normalized = normalizeWidgetVisibility({...vis, ...patch});
    onUpdate(widget.instanceId, {visibility: normalized});
  };

  return (
    <div className="sp-portal-prop-section">
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">自动刷新周期</span>
        <Select
          size="small"
          disabled={disabled}
          value={widget.refreshIntervalSeconds ?? 0}
          options={[
            {value: 0, label: '关闭自动刷新'},
            {value: 30, label: '每 30 秒'},
            {value: 60, label: '每 1 分钟'},
            {value: 180, label: '每 3 分钟'},
            {value: 300, label: '每 5 分钟'},
          ]}
          onChange={val => onUpdate(widget.instanceId, {refreshIntervalSeconds: val > 0 ? val : null})}
        />
      </div>

      <Typography.Text type="secondary" style={{fontSize: 12}}>
        区块级可见范围（留空则继承所属门户受众；配置后仅匹配角色/部门可见）
      </Typography.Text>

      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">限定可见角色</span>
        <RoleSelect
          directory="tenant-authorities"
          multiple
          allowClear
          value={vis.roleAuthorities}
          disabled={disabled}
          placeholder="全部门户受众可见"
          onChange={vals =>
            updateVisibility({roleAuthorities: Array.isArray(vals) ? vals.map(String) : []})
          }
        />
      </div>

      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">限定可见部门</span>
        <TreeSelect
          size="small"
          treeCheckable
          allowClear
          showSearch
          treeDefaultExpandAll
          disabled={disabled}
          style={{width: '100%'}}
          placeholder="全部门户受众可见"
          treeData={orgTreeData}
          value={vis.departmentIds}
          onChange={departmentIds =>
            updateVisibility({departmentIds: Array.isArray(departmentIds) ? departmentIds : []})
          }
        />
      </div>

      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">包含下级子部门</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={vis.includeSubDepartments}
          onChange={includeSubDepartments => updateVisibility({includeSubDepartments})}
        />
      </div>

      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">定时上线时间（ISO/UTC，可选）</span>
        <Input
          size="small"
          disabled={disabled}
          placeholder="例如 2026-12-16T00:00:00Z"
          value={vis.effectiveFrom ?? ''}
          onChange={e => updateVisibility({effectiveFrom: e.target.value.trim() || null})}
        />
      </div>

      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">定时下线时间（ISO/UTC，可选）</span>
        <Input
          size="small"
          disabled={disabled}
          placeholder="例如 2027-01-01T00:00:00Z"
          value={vis.effectiveTo ?? ''}
          onChange={e => updateVisibility({effectiveTo: e.target.value.trim() || null})}
        />
      </div>
    </div>
  );
}
