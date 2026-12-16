import {Input, InputNumber, Select, Switch} from 'antd';
import type {PortalWidgetInstance} from './types';
import {parseAllowedHostsInput} from './widgetConfigUtils.ts';

interface SimpleWidgetConfigEditorProps {
  widget: PortalWidgetInstance;
  disabled?: boolean;
  updateConfig: (patch: Record<string, unknown>) => void;
}

export function ScheduleAgendaConfigEditor({
  widget,
  disabled,
  updateConfig,
}: SimpleWidgetConfigEditorProps) {
  return (
    <div className="sp-portal-prop-section">
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">展望天数（1 - 30）</span>
        <InputNumber
          size="small"
          style={{width: '100%'}}
          disabled={disabled}
          min={1}
          max={30}
          value={Number(widget.config?.daysAhead ?? 7)}
          onChange={v => updateConfig({daysAhead: typeof v === 'number' ? v : 7})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">聚合个人待办</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={widget.config?.showTodos !== false}
          onChange={showTodos => updateConfig({showTodos})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">聚合个人事项</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={widget.config?.showItems !== false}
          onChange={showItems => updateConfig({showItems})}
        />
      </div>
    </div>
  );
}

export function TeamDirectoryConfigEditor({
  widget,
  disabled,
  updateConfig,
}: SimpleWidgetConfigEditorProps) {
  return (
    <div className="sp-portal-prop-section">
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">默认展示范围</span>
        <Select
          size="small"
          disabled={disabled}
          value={String(widget.config?.mode ?? 'TEAM')}
          options={[
            {value: 'TEAM', label: '团队成员'},
            {value: 'FAVORITES', label: '常用收藏联系人'},
            {value: 'ALL', label: '全组织通讯录'},
          ]}
          onChange={mode => updateConfig({mode})}
        />
      </div>
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">展示人数上限（1 - 30）</span>
        <InputNumber
          size="small"
          style={{width: '100%'}}
          disabled={disabled}
          min={1}
          max={30}
          value={Number(widget.config?.limit ?? 10)}
          onChange={v => updateConfig({limit: typeof v === 'number' ? v : 10})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">显示快速检索框</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={widget.config?.showSearch !== false}
          onChange={showSearch => updateConfig({showSearch})}
        />
      </div>
    </div>
  );
}

export function AdminHealthConfigEditor({
  widget,
  disabled,
  updateConfig,
}: SimpleWidgetConfigEditorProps) {
  return (
    <div className="sp-portal-prop-section">
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">展示调度任务健康</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={widget.config?.showScheduler !== false}
          onChange={showScheduler => updateConfig({showScheduler})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">展示异常审计日志</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={widget.config?.showErrors !== false}
          onChange={showErrors => updateConfig({showErrors})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">展示待办流程概览</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={widget.config?.showWorkflow !== false}
          onChange={showWorkflow => updateConfig({showWorkflow})}
        />
      </div>
    </div>
  );
}

export function TrustedEmbedConfigEditor({
  widget,
  disabled,
  updateConfig,
}: SimpleWidgetConfigEditorProps) {
  return (
    <div className="sp-portal-prop-section">
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">目标 HTTPS 地址</span>
        <Input
          size="small"
          disabled={disabled}
          placeholder="https://bi.company.com/dashboard"
          value={String(widget.config?.url ?? '')}
          onChange={e => updateConfig({url: e.target.value})}
        />
      </div>
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">受信任域名白名单（逗号分隔，必填）</span>
        <Input
          size="small"
          disabled={disabled}
          placeholder="bi.company.com, reports.company.com"
          value={
            Array.isArray(widget.config?.allowedHosts)
              ? (widget.config.allowedHosts as string[]).join(', ')
              : ''
          }
          onChange={e => updateConfig({allowedHosts: parseAllowedHostsInput(e.target.value)})}
        />
      </div>
      <div className="sp-portal-prop-field">
        <span className="sp-portal-prop-label">嵌入高度（180 - 1200 px）</span>
        <InputNumber
          size="small"
          style={{width: '100%'}}
          disabled={disabled}
          min={180}
          max={1200}
          value={Number(widget.config?.height ?? 360)}
          onChange={v => updateConfig({height: typeof v === 'number' ? v : 360})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">允许沙箱表单提交 (allow-forms)</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={Boolean(widget.config?.allowForms)}
          onChange={allowForms => updateConfig({allowForms})}
        />
      </div>
      <div className="sp-portal-prop-row">
        <span className="sp-portal-prop-label">允许沙箱新窗口打开 (allow-popups)</span>
        <Switch
          size="small"
          disabled={disabled}
          checked={widget.config?.allowPopups !== false}
          onChange={allowPopups => updateConfig({allowPopups})}
        />
      </div>
    </div>
  );
}
