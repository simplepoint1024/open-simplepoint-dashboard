import {resolvePortalText, type PortalTemplateView} from '@simplepoint/components/Portal';
import {createIcon} from '@simplepoint/shared/types/icon';
import {Modal, Space, Tag, Typography} from 'antd';

export interface PortalTemplatePickerModalProps {
  open: boolean;
  loading: boolean;
  templates: readonly PortalTemplateView[];
  locale: string;
  t: (key: string, fallback?: string) => string;
  onSelect: (template?: PortalTemplateView) => void;
  onCancel: () => void;
}

export function PortalTemplatePickerModal({
  open,
  loading,
  templates,
  locale,
  t,
  onSelect,
  onCancel,
}: PortalTemplatePickerModalProps) {
  return (
    <Modal
      open={open}
      title={t('portal.template.pickerTitle', '选择门户模板')}
      width={780}
      footer={null}
      onCancel={onCancel}
    >
      <Typography.Paragraph type="secondary" style={{marginBottom: 14, fontSize: 13}}>
        {t(
          'portal.template.pickerHint',
          '选择一个企业标准门户模板快速起步，或从空白画布自由编排。模板包含推荐区块与默认配置，进入设计器后均可调整。',
        )}
      </Typography.Paragraph>
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'repeat(auto-fill, minmax(220px, 1fr))',
          gap: 12,
        }}
      >
        <div
          role="button"
          tabIndex={0}
          className="sp-portal-template-card"
          onClick={() => onSelect()}
          onKeyDown={e => {
            if (e.key === 'Enter' || e.key === ' ') {
              e.preventDefault();
              onSelect();
            }
          }}
        >
          <div style={{display: 'flex', alignItems: 'center', gap: 8, marginBottom: 6}}>
            {createIcon('PlusSquareOutlined')}
            <Typography.Text strong>
              {t('portal.template.blank', '空白起步门户')}
            </Typography.Text>
          </div>
          <Typography.Paragraph type="secondary" style={{fontSize: 12, marginBottom: 8}} ellipsis={{rows: 2}}>
            {t('portal.template.blankDesc', '包含欢迎横幅、待办概览与快捷打卡的基础起步模板，适合完全自定义编排。')}
          </Typography.Paragraph>
          <Tag>{t('portal.template.widgetCount', '区块数')} 3</Tag>
        </div>
        {!loading &&
          templates.map(tpl => {
            const name = resolvePortalText(tpl.nameLocalization, tpl.name, locale);
            const desc = resolvePortalText(tpl.descriptionLocalization, tpl.description ?? '', locale);
            const scenario = resolvePortalText(
              tpl.scenarioTagLocalization,
              tpl.scenarioTag ?? '',
              locale,
            );
            return (
              <div
                key={tpl.templateId}
                role="button"
                tabIndex={0}
                className="sp-portal-template-card"
                onClick={() => onSelect(tpl)}
                onKeyDown={e => {
                  if (e.key === 'Enter' || e.key === ' ') {
                    e.preventDefault();
                    onSelect(tpl);
                  }
                }}
              >
                <div style={{display: 'flex', alignItems: 'center', gap: 8, marginBottom: 6}}>
                  {createIcon(tpl.icon || 'AppstoreOutlined')}
                  <Typography.Text strong ellipsis>
                    {name}
                  </Typography.Text>
                </div>
                <Typography.Paragraph type="secondary" style={{fontSize: 12, marginBottom: 8}} ellipsis={{rows: 2}}>
                  {desc || '—'}
                </Typography.Paragraph>
                <Space size={4} wrap>
                  {scenario && <Tag color="geekblue">{scenario}</Tag>}
                  <Tag color="blue">{t('portal.field.priority', '优先级')} {tpl.suggestedPriority}</Tag>
                  <Tag>{t('portal.template.widgetCount', '区块数')} {tpl.document?.widgets?.length ?? 0}</Tag>
                </Space>
              </div>
            );
          })}
      </div>
    </Modal>
  );
}
