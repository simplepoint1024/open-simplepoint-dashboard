import {Space, Tag, Typography} from 'antd';
import {ClockCircleOutlined} from '@simplepoint/shared/types/icon';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import type {DesignerPropertyEditorProps} from '../../FormDesigner/extensions';

/** Designer canvas preview for field.schedule-rule@1. */
export default function ScheduleRulePreview({node}: Pick<DesignerPropertyEditorProps, 'node' | 'document'>) {
  const {t} = useI18n();
  const modes = (node.properties.allowedModes?.value || 'ONCE,CRON,INTERVAL')
    .split(',')
    .map(item => item.trim())
    .filter(Boolean);
  const tz = node.properties.defaultTimeZone?.value || 'Asia/Shanghai';
  return (
    <div style={{
      padding: '8px 12px', borderRadius: 6, border: '1px dashed rgba(0,0,0,0.18)',
      background: 'rgba(22,119,255,0.03)',
    }}>
      <Space wrap size={6}>
        <ClockCircleOutlined/>
        <Typography.Text type="secondary">
          {t('app.designer.component.scheduleRule', '定时调度规则')}
        </Typography.Text>
        {modes.map(mode => <Tag key={mode} color="blue">{mode}</Tag>)}
        <Tag>{tz}</Tag>
      </Space>
    </div>
  );
}
