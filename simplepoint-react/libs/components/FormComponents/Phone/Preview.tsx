import {Space, Tag, Typography} from 'antd';
import {PhoneOutlined} from '@simplepoint/shared/types/icon';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {getRegionalProfile} from '@simplepoint/shared/format/regional';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';

/** Designer canvas preview for field.phone@1. */
export default function PhonePreview({node}: Pick<DesignerPropertyEditorProps, 'node' | 'document'>) {
  const {t, locale} = useI18n();
  const defaultRegion = node.properties.defaultRegion?.value || 'AUTO';
  const profile = getRegionalProfile(locale, defaultRegion);
  const requireMobile = node.properties.requireMobile?.value === 'true';

  return (
    <div style={{
      padding: '8px 12px', borderRadius: 6, border: '1px dashed rgba(0,0,0,0.18)',
      background: 'rgba(22,119,255,0.03)',
    }}>
      <Space wrap size={6}>
        <PhoneOutlined/>
        <Typography.Text type="secondary">
          {`${profile.dialCode} ${profile.example}`}
        </Typography.Text>
        <Tag color="blue">
          {defaultRegion === 'AUTO'
            ? t('app.designer.phone.autoRegionTag', '跟随地区自动切换')
            : `${profile.region} (${profile.dialCode})`}
        </Tag>
        {requireMobile && (
          <Tag color="green">{t('app.designer.phone.requireMobileTag', '仅限手机号')}</Tag>
        )}
      </Space>
    </div>
  );
}
