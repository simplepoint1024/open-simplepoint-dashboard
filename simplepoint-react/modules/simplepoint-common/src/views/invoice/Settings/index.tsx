import SettingsLayout, {type SettingsSection} from '@simplepoint/components/SettingsLayout';
import {useI18n} from '@simplepoint/shared/hooks/useI18n';
import {useQueryScope} from '@simplepoint/shared/hooks/useQueryScope';
import {usePageRetention, usePageSelected} from '@simplepoint/shared/page/hooks';
import {SafetyCertificateOutlined, ScheduleOutlined} from '@simplepoint/shared/types/icon';
import {theme, Typography} from 'antd';
import {useEffect, useMemo, useState} from 'react';
import {useInvoiceCapabilities} from '../components/useInvoiceCapabilities';
import ComplianceSection from './ComplianceSection';
import PatrolSection from './PatrolSection';

type InvoiceSettingsKey = 'compliance' | 'patrol';

const I18N_NAMESPACES = ['invoice', 'table', 'common'];

function InvoiceSettingsSession() {
  const {t, locale, ensure} = useI18n();
  const {token} = theme.useToken();
  const pageSelected = usePageSelected();

  useEffect(() => {
    void ensure(I18N_NAMESPACES);
  }, [ensure, locale]);

  const {capabilities} = useInvoiceCapabilities(pageSelected);
  const [section, setSection] = useState<InvoiceSettingsKey>('compliance');
  const [busy, setBusy] = useState(false);

  usePageRetention(!busy, busy);

  const sections = useMemo<readonly SettingsSection<InvoiceSettingsKey>[]>(
    () => [
      {
        key: 'compliance',
        label: t('invoice.settings.section.compliance', '合规风控与预算口径'),
        icon: <SafetyCertificateOutlined />,
        disabled: busy,
      },
      {
        key: 'patrol',
        label: t('invoice.patrol.tabTitle', '定时红冲巡检'),
        icon: <ScheduleOutlined />,
        disabled: busy,
      },
    ],
    [busy, t],
  );

  return (
    <SettingsLayout
      label={t('invoice.settings.navLabel', '合规与巡检策略')}
      activeKey={section}
      sections={sections}
      onChange={(next) => {
        if (!busy) setSection(next);
      }}
      identity={
        <div style={{display: 'flex', flexDirection: 'column', gap: 6, paddingBottom: 12}}>
          <SafetyCertificateOutlined style={{fontSize: 28, color: token.colorPrimary}} />
          <Typography.Text strong style={{fontSize: 15}}>
            {t('invoice.settings.title', '合规与巡检设置')}
          </Typography.Text>
          <Typography.Text type="secondary" style={{fontSize: 12}}>
            {t('invoice.settings.identityDesc', '管理租户发票合规规则、预算扣减口径与定时红冲复验巡检')}
          </Typography.Text>
        </div>
      }
    >
      {section === 'compliance' ? (
        <ComplianceSection canManageSettings={capabilities.canManageSettings} onBusyChange={setBusy} />
      ) : (
        <PatrolSection
          canManageSettings={capabilities.canManageSettings}
          canManageRisks={capabilities.canManageRisks}
          onBusyChange={setBusy}
        />
      )}
    </SettingsLayout>
  );
}

export default function InvoiceSettingsPage() {
  const scope = useQueryScope();
  return <InvoiceSettingsSession key={JSON.stringify(scope)} />;
}
