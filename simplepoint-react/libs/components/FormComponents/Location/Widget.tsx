import type {WidgetProps} from '@rjsf/utils';
import {Space, Tag, Typography} from 'antd';
import {AimOutlined} from '@simplepoint/shared/types/icon';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {parseLocationValue} from './model';

/** Structured geolocation display widget for field.location@1 on Web runtime forms. */
export default function LocationWidget({value}: WidgetProps) {
  const {t} = useI18n();
  const parsed = parseLocationValue(value);

  if (!parsed) {
    return (
      <div style={{
        padding: '8px 12px', borderRadius: 6, border: '1px solid rgba(0,0,0,0.12)',
        background: 'rgba(0,0,0,0.02)',
      }}>
        <Space size={6}>
          <AimOutlined/>
          <Typography.Text type="secondary">
            {t('app.runtime.location.empty', '请在移动端采集精确地理位置')}
          </Typography.Text>
        </Space>
      </div>
    );
  }

  return (
    <div style={{
      padding: '8px 12px', borderRadius: 6, border: '1px solid rgba(0,0,0,0.12)',
      background: 'rgba(22,119,255,0.03)',
    }}>
      <Space direction="vertical" size={4} style={{width: '100%'}}>
        <Space wrap size={6}>
          <AimOutlined/>
          <Typography.Text strong>
            {parsed.poiName || parsed.address || `${parsed.latitude.toFixed(6)}, ${parsed.longitude.toFixed(6)}`}
          </Typography.Text>
          <Tag color="blue">{parsed.coordinateSystem}</Tag>
          <Tag>{`±${Math.round(parsed.accuracyMeters)}m`}</Tag>
          {parsed.isMockDetected && (
            <Tag color="error">{t('app.runtime.location.mockDetected', '检测到模拟定位')}</Tag>
          )}
        </Space>
        {(parsed.address || parsed.poiName) && (
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            {`${parsed.latitude.toFixed(6)}, ${parsed.longitude.toFixed(6)}`}
            {parsed.address && parsed.poiName ? ` · ${parsed.address}` : ''}
          </Typography.Text>
        )}
      </Space>
    </div>
  );
}
