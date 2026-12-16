import {Alert, Segmented, Space, Switch, TreeSelect, Typography} from 'antd';
import RoleSelect from '../RoleSelect';
import TableActions from '../Table/Actions';
import {PortalWidgetHost} from './registry';
import type {
  ClientType,
  PortalPreviewResultView,
  PortalWidgetContext,
  PortalWidgetDefinition,
  PortalWidgetInstance,
} from './types';
import type {OrgTreeNode} from './widgetConfigUtils.ts';

export interface PortalDesignerPreviewProps {
  portalId?: string;
  isTenantScope: boolean;
  previewClient: ClientType;
  previewRoles: string[];
  previewDeptId?: string;
  previewLiveData: boolean;
  previewLoading: boolean;
  orgTreeData: OrgTreeNode[];
  serverPreview: PortalPreviewResultView | null;
  ineligibleDescription?: string;
  previewWidgets: readonly PortalWidgetInstance[];
  catalogMap: ReadonlyMap<string, PortalWidgetDefinition>;
  previewContext: PortalWidgetContext;
  t: (key: string, fallback?: string) => string;
  onChangeClient: (client: ClientType) => void;
  onChangeRoles: (roles: string[]) => void;
  onChangeDeptId: (deptId?: string) => void;
  onChangeLiveData: (live: boolean) => void;
  onRunServerPreview: () => void;
}

export function PortalDesignerPreview({
  portalId,
  isTenantScope,
  previewClient,
  previewRoles,
  previewDeptId,
  previewLiveData,
  previewLoading,
  orgTreeData,
  serverPreview,
  ineligibleDescription,
  previewWidgets,
  catalogMap,
  previewContext,
  t,
  onChangeClient,
  onChangeRoles,
  onChangeDeptId,
  onChangeLiveData,
  onRunServerPreview,
}: PortalDesignerPreviewProps) {
  return (
    <main className="sp-portal-designer-center">
      <div
        style={{
          padding: '10px 16px',
          borderBottom: '1px solid var(--ant-color-border-secondary)',
          background: 'var(--ant-color-bg-container)',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: 12,
          flexWrap: 'wrap',
        }}
      >
        <Space size={10} wrap align="center">
          <Segmented
            size="small"
            value={previewClient}
            options={[
              {value: 'WEB', label: 'PC Web'},
              {value: 'MOBILE', label: '移动端'},
            ]}
            onChange={val => onChangeClient(val as ClientType)}
          />
          {isTenantScope && (
            <>
              <div style={{minWidth: 200}}>
                <RoleSelect
                  directory="tenant-authorities"
                  multiple
                  allowClear
                  placeholder="模拟角色视角（可多选）"
                  value={previewRoles}
                  onChange={vals => onChangeRoles(Array.isArray(vals) ? vals.map(String) : [])}
                />
              </div>
              <TreeSelect
                size="small"
                allowClear
                showSearch
                treeDefaultExpandAll
                style={{minWidth: 180}}
                placeholder="模拟所属部门"
                treeData={orgTreeData}
                value={previewDeptId}
                onChange={val => onChangeDeptId(val ? String(val) : undefined)}
              />
            </>
          )}
          <Space size={6}>
            <Typography.Text type="secondary" style={{fontSize: 12}}>
              真实数据预览
            </Typography.Text>
            <Switch size="small" checked={previewLiveData} onChange={onChangeLiveData} />
          </Space>
        </Space>
        {portalId && (
          <TableActions
            selectedKeys={[]}
            selectedRows={[]}
            buttons={[
              {
                key: 'simulateServer',
                sort: 0,
                type: 'primary',
                icon: 'SafetyOutlined',
                text: t('portal.preview.simulateServer', '服务端视角校验'),
                loading: previewLoading,
                onClick: onRunServerPreview,
              },
            ]}
          />
        )}
      </div>

      {serverPreview && !serverPreview.portalEligible && (
        <Alert
          type="warning"
          showIcon
          style={{margin: '10px 16px 0'}}
          title={t('portal.preview.ineligibleTitle', '当前模拟角色/部门无法看到该门户')}
          description={ineligibleDescription}
        />
      )}

      {serverPreview && serverPreview.diagnostics.some(d => !d.visible) && (
        <Alert
          type="info"
          showIcon
          style={{margin: '10px 16px 0'}}
          title={`服务端视角已自动隐藏 ${serverPreview.diagnostics.filter(d => !d.visible).length} 个不满足可见条件的区块`}
          description={serverPreview.diagnostics
            .filter(d => !d.visible)
            .map(d => `${d.title}（${d.reasonMessage}）`)
            .join('；')}
        />
      )}

      <div className="sp-portal-canvas-scroll">
        <div
          className="sp-portal-grid"
          style={
            previewClient === 'MOBILE'
              ? {maxWidth: 420, margin: '0 auto', gridTemplateColumns: 'repeat(1, minmax(0, 1fr))'}
              : undefined
          }
        >
          {previewWidgets.map(widget => (
            <div
              key={widget.instanceId}
              className="sp-portal-grid-item"
              style={
                previewClient === 'MOBILE'
                  ? {gridColumn: 'span 1'}
                  : {
                      gridColumn: `span ${widget.layout.span}`,
                      minHeight: widget.layout.minHeight ?? undefined,
                    }
              }
            >
              <PortalWidgetHost
                instance={widget}
                definition={catalogMap.get(widget.widgetType)}
                context={previewContext}
              />
            </div>
          ))}
        </div>
      </div>
    </main>
  );
}
