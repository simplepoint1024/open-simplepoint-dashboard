import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Input, Segmented, Space} from 'antd';
import type {DesignerScope, PackDraft, UninstallPolicyMode} from '../types';
import {FieldRow} from './FieldRow';

export interface PackageMetaInspectorProps {
  scope: DesignerScope;
  draft: PackDraft;
  disabled?: boolean;
  onDraftChange: (patch: Partial<PackDraft>) => void;
}

export default function PackageMetaInspector({scope, draft, disabled, onDraftChange}: PackageMetaInspectorProps) {
  const {t} = useI18n();

  return (
    <Space orientation="vertical" size={12} style={{width: '100%'}}>
      <FieldRow
        label={t('plugins.designer.pack.pluginId', '扩展包标识 (pluginId)')}
        hint={
          scope === 'tenant'
            ? '建议使用 tenant.<租户名>.<包名>，禁止使用 com.simplepoint. 保留前缀'
            : '全局唯一反向域名标识，例如 com.acme.lowcode-pack'
        }
      >
        <Input
          disabled={disabled}
          value={draft.pluginId}
          placeholder={scope === 'tenant' ? 'tenant.ext.custom-pack' : 'com.acme.lowcode-pack'}
          onChange={(e) => onDraftChange({pluginId: e.target.value})}
        />
      </FieldRow>

      <div style={{display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10}}>
        <FieldRow label={t('plugins.designer.pack.version', '语义化版本')}>
          <Input
            disabled={disabled}
            value={draft.version}
            placeholder="1.0.0"
            onChange={(e) => onDraftChange({version: e.target.value})}
          />
        </FieldRow>

        <FieldRow label={t('plugins.designer.pack.minPlatformVersion', '最低平台版本')}>
          <Input
            disabled={disabled}
            value={draft.minPlatformVersion}
            placeholder="1.0.0"
            onChange={(e) => onDraftChange({minPlatformVersion: e.target.value})}
          />
        </FieldRow>
      </div>

      <FieldRow label={t('plugins.designer.pack.name', '扩展包名称 (zh-CN)')}>
        <Input
          disabled={disabled}
          value={draft.name}
          placeholder="例如：差旅费用扩展包"
          onChange={(e) => onDraftChange({name: e.target.value})}
        />
      </FieldRow>

      <FieldRow label={t('plugins.designer.pack.nameEn', '英文名称 (en-US)')}>
        <Input
          disabled={disabled}
          value={draft.nameEn}
          placeholder="e.g. Travel Expense Pack"
          onChange={(e) => onDraftChange({nameEn: e.target.value})}
        />
      </FieldRow>

      <FieldRow label={t('plugins.designer.pack.description', '业务说明 (zh-CN)')}>
        <Input.TextArea
          rows={2}
          disabled={disabled}
          value={draft.description}
          placeholder="一句话说明本扩展包的业务场景与包含能力"
          onChange={(e) => onDraftChange({description: e.target.value})}
        />
      </FieldRow>

      <FieldRow label={t('plugins.designer.pack.descriptionEn', '英文说明 (en-US)')}>
        <Input.TextArea
          rows={2}
          disabled={disabled}
          value={draft.descriptionEn}
          placeholder="Short English summary for multi-locale workspaces"
          onChange={(e) => onDraftChange({descriptionEn: e.target.value})}
        />
      </FieldRow>

      <div style={{display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 10}}>
        <FieldRow label={t('plugins.designer.pack.publisher', '发行方 / 作者')}>
          <Input
            disabled={disabled}
            value={draft.publisher}
            placeholder="Tenant Low-Code Studio"
            onChange={(e) => onDraftChange({publisher: e.target.value})}
          />
        </FieldRow>

        <FieldRow label={t('plugins.designer.pack.icon', '展示图标')}>
          <Input
            disabled={disabled}
            value={draft.icon}
            prefix={createIcon(draft.icon || 'CodeOutlined')}
            placeholder="CodeOutlined"
            onChange={(e) => onDraftChange({icon: e.target.value})}
          />
        </FieldRow>
      </div>

      <FieldRow label={t('plugins.designer.pack.uninstallMode', '默认卸载策略')}>
        <Segmented
          block
          disabled={disabled}
          value={draft.uninstallDefaultMode}
          onChange={(value) => onDraftChange({uninstallDefaultMode: value as UninstallPolicyMode})}
          options={[
            {label: '归档并只读降级', value: 'ARCHIVE_AND_DEGRADE'},
            {label: '严格阻断卸载', value: 'STRICT_BLOCK'},
          ]}
        />
      </FieldRow>
    </Space>
  );
}
