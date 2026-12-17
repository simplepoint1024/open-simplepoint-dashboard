import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {ControlOutlined, SafetyCertificateOutlined, SettingOutlined} from '@simplepoint/shared/types/icon';
import {Badge, Divider, Empty, Input, Space, Tabs, theme} from 'antd';
import {useMemo} from 'react';
import AnalyticsDataSourceInspector from './inspectors/AnalyticsDataSourceInspector';
import {FieldRow} from './inspectors/FieldRow';
import FormComponentInspector from './inspectors/FormComponentInspector';
import ManifestValidationPane from './inspectors/ManifestValidationPane';
import PackageMetaInspector from './inspectors/PackageMetaInspector';
import PortalWidgetInspector from './inspectors/PortalWidgetInspector';
import ProviderChannelInspector from './inspectors/ProviderChannelInspector';
import './inspectors/inspector.css';
import type {DesignerExtensionItem, DesignerScope, LowCodeManifestPreviewResponse, PackDraft} from './types';

export type InspectorTabKey = 'pack' | 'extension' | 'manifest';

export interface PropertyInspectorProps {
  scope: DesignerScope;
  draft: PackDraft;
  selectedExtension: DesignerExtensionItem | null;
  activeTab: InspectorTabKey;
  previewResult: LowCodeManifestPreviewResponse | null;
  previewStale: boolean;
  disabled?: boolean;
  onTabChange: (tab: InspectorTabKey) => void;
  onDraftChange: (patch: Partial<PackDraft>) => void;
  onUpdateExtension: (updated: DesignerExtensionItem) => void;
}

/** Right 3-tab property inspector (Pack Metadata, Selected Extension Properties, Live Manifest & Validation). */
export default function PropertyInspector({
  scope,
  draft,
  selectedExtension,
  activeTab,
  previewResult,
  previewStale,
  disabled,
  onTabChange,
  onDraftChange,
  onUpdateExtension,
}: PropertyInspectorProps) {
  const {t} = useI18n();
  const {token} = theme.useToken();

  const errorCount = useMemo(
    () => (previewResult?.issues ?? []).filter((i) => i.severity === 'ERROR').length,
    [previewResult],
  );
  const warningCount = useMemo(
    () => (previewResult?.issues ?? []).filter((i) => i.severity === 'WARNING').length,
    [previewResult],
  );

  return (
    <div
      style={{
        height: '100%',
        minHeight: 0,
        display: 'flex',
        flexDirection: 'column',
        overflow: 'hidden',
        borderLeft: `1px solid ${token.colorBorderSecondary}`,
        background: token.colorBgContainer,
      }}
    >
      <Tabs
        className="sp-plugin-inspector-tabs"
        activeKey={activeTab}
        onChange={(key) => onTabChange(key as InspectorTabKey)}
        items={[
          {
            key: 'pack',
            icon: <SettingOutlined />,
            label: t('plugins.designer.tab.pack', '扩展包信息'),
            children: (
              <div className="sp-plugin-inspector-pane">
                <PackageMetaInspector scope={scope} draft={draft} disabled={disabled} onDraftChange={onDraftChange} />
              </div>
            ),
          },
          {
            key: 'extension',
            icon: <ControlOutlined />,
            label: t('plugins.designer.tab.extension', '选中扩展属性'),
            children: (
              <div className="sp-plugin-inspector-pane">
                {!selectedExtension ? (
                  <Empty
                    image={Empty.PRESENTED_IMAGE_SIMPLE}
                    description={t('plugins.designer.noSelectedExtension', '请先在中间画布选中一个扩展项')}
                  />
                ) : (
                  <Space orientation="vertical" size={12} style={{width: '100%'}}>
                    <FieldRow
                      label={t('plugins.designer.ext.key', '扩展点标识 (extensionKey)')}
                      hint="全局唯一，示例：field.travel_expense@1"
                    >
                      <Input
                        disabled={disabled}
                        value={selectedExtension.extensionKey}
                        onChange={(e) => onUpdateExtension({...selectedExtension, extensionKey: e.target.value})}
                      />
                    </FieldRow>

                    <div style={{display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8}}>
                      <FieldRow label={t('plugins.designer.ext.title', '扩展标题 (zh-CN)')}>
                        <Input
                          disabled={disabled}
                          value={selectedExtension.title}
                          onChange={(e) => onUpdateExtension({...selectedExtension, title: e.target.value})}
                        />
                      </FieldRow>

                      <FieldRow label={t('plugins.designer.ext.titleEn', '英文标题 (en-US)')}>
                        <Input
                          disabled={disabled}
                          value={selectedExtension.titleEn ?? ''}
                          onChange={(e) => onUpdateExtension({...selectedExtension, titleEn: e.target.value})}
                        />
                      </FieldRow>
                    </div>

                    <div style={{display: 'grid', gridTemplateColumns: '1fr 1fr', gap: 8}}>
                      <FieldRow label={t('plugins.designer.ext.version', '契约版本')}>
                        <Input
                          disabled={disabled}
                          value={selectedExtension.version}
                          onChange={(e) => onUpdateExtension({...selectedExtension, version: e.target.value})}
                        />
                      </FieldRow>

                      <FieldRow label={t('plugins.designer.ext.authority', '所需权限点（可选）')}>
                        <Input
                          disabled={disabled}
                          value={selectedExtension.requiredAuthority ?? ''}
                          placeholder="例如 app.form.view"
                          onChange={(e) =>
                            onUpdateExtension({
                              ...selectedExtension,
                              requiredAuthority: e.target.value,
                            })
                          }
                        />
                      </FieldRow>
                    </div>

                    <FieldRow label={t('plugins.designer.ext.description', '扩展能力说明')}>
                      <Input.TextArea
                        rows={2}
                        disabled={disabled}
                        value={selectedExtension.description ?? ''}
                        onChange={(e) => onUpdateExtension({...selectedExtension, description: e.target.value})}
                      />
                    </FieldRow>

                    <Divider style={{margin: '4px 0'}} />

                    {selectedExtension.extensionType === 'FORM_COMPONENT' ? (
                      <FormComponentInspector
                        config={selectedExtension.config}
                        disabled={disabled}
                        onChange={(config) => onUpdateExtension({...selectedExtension, config})}
                      />
                    ) : selectedExtension.extensionType === 'PORTAL_WIDGET' ? (
                      <PortalWidgetInspector
                        config={selectedExtension.config}
                        disabled={disabled}
                        onChange={(config) => onUpdateExtension({...selectedExtension, config})}
                      />
                    ) : selectedExtension.extensionType === 'ANALYTICS_DATASOURCE' ? (
                      <AnalyticsDataSourceInspector
                        config={selectedExtension.config}
                        disabled={disabled}
                        onChange={(config) => onUpdateExtension({...selectedExtension, config})}
                      />
                    ) : (
                      <ProviderChannelInspector
                        config={selectedExtension.config}
                        disabled={disabled}
                        onChange={(config) => onUpdateExtension({...selectedExtension, config})}
                      />
                    )}
                  </Space>
                )}
              </div>
            ),
          },
          {
            key: 'manifest',
            icon: <SafetyCertificateOutlined />,
            label: (
              <Space size={6}>
                <span>{t('plugins.designer.tab.manifest', '清单与校验')}</span>
                {errorCount > 0 ? (
                  <Badge count={errorCount} size="small" />
                ) : warningCount > 0 ? (
                  <Badge count={warningCount} size="small" color={token.colorWarning} />
                ) : null}
              </Space>
            ),
            children: (
              <div data-testid="manifest-validation-pane" className="sp-plugin-inspector-pane">
                <ManifestValidationPane
                  draft={draft}
                  previewResult={previewResult}
                  previewStale={previewStale}
                  errorCount={errorCount}
                />
              </div>
            ),
          },
        ]}
      />
    </div>
  );
}
