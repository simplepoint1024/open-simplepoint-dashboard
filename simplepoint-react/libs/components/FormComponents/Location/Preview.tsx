import {Space, Tag, Typography} from 'antd';
import {AimOutlined} from '@simplepoint/shared/types/icon';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';

/** Designer canvas preview for field.location@1. */
export default function LocationPreview({node}: Pick<DesignerPropertyEditorProps, 'node' | 'document'>) {
  const {t} = useI18n();
  const accuracy = node.properties.requireAccuracyMeters?.value || '100';
  const rejectMock = node.properties.rejectMockLocation?.value !== 'false';
  const allowManual = node.properties.allowManualAdjust?.value === 'true';

  return (
    <div style={{
      padding: '8px 12px', borderRadius: 6, border: '1px dashed rgba(0,0,0,0.18)',
      background: 'rgba(22,119,255,0.03)',
    }}>
      <Space wrap size={6}>
        <AimOutlined/>
        <Typography.Text type="secondary">
          {t('app.designer.component.location', '地理位置采集')}
        </Typography.Text>
        <Tag color="blue">{`<= ${accuracy}m`}</Tag>
        {rejectMock && <Tag color="green">{t('app.designer.location.rejectMockTag', '拦截模拟定位')}</Tag>}
        {allowManual && <Tag>{t('app.designer.location.allowManualTag', '允许微调')}</Tag>}
      </Space>
    </div>
  );
}
